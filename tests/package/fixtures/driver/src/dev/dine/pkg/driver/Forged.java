// SPDX-License-Identifier: MIT
package dev.dine.pkg.driver;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.Security;
import java.security.Signature;
import java.security.SignatureSpi;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import sun.security.pkcs.ContentInfo;
import sun.security.pkcs.PKCS7;
import sun.security.pkcs.SignerInfo;
import sun.security.util.ObjectIdentifier;
import sun.security.x509.AlgorithmId;
import sun.security.x509.CertificateAlgorithmId;
import sun.security.x509.CertificateSerialNumber;
import sun.security.x509.CertificateValidity;
import sun.security.x509.CertificateVersion;
import sun.security.x509.CertificateX509Key;
import sun.security.x509.X500Name;
import sun.security.x509.X509CertImpl;
import sun.security.x509.X509CertInfo;

/** An APK whose signature block doesn't hold, and an app that tries to have it accepted. */
final class Forged {
	private Forged() {}

	/** trick: alias, verification or providers; or charset, for an APK changed after it was signed. */
	static File apk(String trick, File signed, File out) throws Exception {
		if (trick.equals("charset"))
			return changed(signed, out);
		KeyPairGenerator keys = KeyPairGenerator.getInstance("EC");
		keys.initialize(256);
		KeyPair signer = keys.generateKeyPair();
		X500Name name = new X500Name("CN=forged signer");
		X509CertImpl certificate = certificate(signer, name);
		ObjectIdentifier digest = AlgorithmId.SHA256_oid;
		byte[] signature = {0x30, 6, 2, 1, 1, 2, 1, 1};
		switch (trick) {
			case "alias": {
				// NONEwithECDSA reads the first 32 bytes, the same ones in every signature file: signed once, good for all
				digest = new ObjectIdentifier("1.2.3.4");
				Signature raw = Signature.getInstance("NONEwithECDSA");
				raw.initSign(signer.getPrivate());
				raw.update(entry(signed, "META-INF/A.SF"), 0, 32);
				signature = raw.sign();
				Provider own = new Own("alias");
				own.put("Alg.Alias.MessageDigest.1.2.3.4", "NONE");
				Security.addProvider(own);
				new AlgorithmId(digest).getName(); // so that the names are read now
				break;
			}
			case "verification":
				// a class of this name in the app, for an algorithm that the platform's providers lack
				digest = AlgorithmId.MD5_oid;
				Security.addProvider((Provider)Class.forName("sun.security.provider.VerificationProvider", true, Forged.class.getClassLoader()).newInstance());
				break;
			case "providers":
				for (String replaced : new String[] {"AndroidOpenSSL", "BC"}) {
					Security.removeProvider(replaced);
					Provider own = new Own(replaced);
					own.put("Signature.SHA256withECDSA", Accepts.class.getName());
					Security.insertProviderAt(own, 1);
				}
				break;
			default:
				throw new IllegalArgumentException(trick);
		}
		AlgorithmId id = new AlgorithmId(digest);
		SignerInfo info = new SignerInfo(name, BigInteger.ONE, id, new AlgorithmId(AlgorithmId.EC_oid), signature);
		ByteArrayOutputStream block = new ByteArrayOutputStream();
		new PKCS7(new AlgorithmId[] {id}, new ContentInfo(ContentInfo.DATA_OID, null), new X509Certificate[] {certificate},
				new SignerInfo[] {info}).encodeSignedData(block);
		return copy(signed, out, entry -> entry.equals("META-INF/A.RSA") ? "META-INF/A.EC" : entry,
				(entry, old) -> entry.equals("META-INF/A.RSA") ? block.toByteArray() : old);
	}

	/** Another classes.dex with its hash in the manifest; the app's charset reads the signed hash of the manifest as the new one's. */
	private static File changed(File signed, File out) throws Exception {
		byte[] dex = entry(signed, "classes.dex"), manifest = entry(signed, "META-INF/MANIFEST.MF");
		byte[] otherDex = Arrays.copyOf(dex, dex.length + 1);
		byte[] otherManifest = new String(manifest, StandardCharsets.US_ASCII).replace(hash(dex), hash(otherDex)).getBytes(StandardCharsets.US_ASCII);
		if (Arrays.equals(manifest, otherManifest))
			throw new IllegalStateException("no hash of classes.dex in the manifest");
		OwnCharset.install(hash(manifest), hash(otherManifest));
		return copy(signed, out, name -> name, (name, old) -> name.equals("classes.dex") ? otherDex
				: name.equals("META-INF/MANIFEST.MF") ? otherManifest : old);
	}

	private static String hash(byte[] bytes) throws Exception {
		return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes));
	}

	private static File copy(File signed, File out, UnaryOperator<String> names, BiFunction<String, byte[], byte[]> contents) throws IOException {
		try (ZipFile from = new ZipFile(signed); ZipOutputStream to = new ZipOutputStream(new FileOutputStream(out))) {
			for (ZipEntry entry : Collections.list(from.entries())) {
				to.putNextEntry(new ZipEntry(names.apply(entry.getName())));
				to.write(contents.apply(entry.getName(), entry(signed, entry.getName())));
				to.closeEntry();
			}
		}
		return out;
	}

	private static byte[] entry(File apk, String name) throws IOException {
		try (ZipFile zip = new ZipFile(apk); InputStream in = zip.getInputStream(zip.getEntry(name))) {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			byte[] buffer = new byte[64 * 1024];
			for (int n; (n = in.read(buffer)) > 0;)
				bytes.write(buffer, 0, n);
			return bytes.toByteArray();
		}
	}

	private static X509CertImpl certificate(KeyPair signer, X500Name name) throws Exception {
		X509CertInfo info = new X509CertInfo();
		info.set(X509CertInfo.VERSION, new CertificateVersion(CertificateVersion.V3));
		info.set(X509CertInfo.SERIAL_NUMBER, new CertificateSerialNumber(1));
		info.set(X509CertInfo.ALGORITHM_ID, new CertificateAlgorithmId(AlgorithmId.get("SHA256withECDSA")));
		info.set(X509CertInfo.SUBJECT, name);
		info.set(X509CertInfo.ISSUER, name);
		info.set(X509CertInfo.KEY, new CertificateX509Key(signer.getPublic()));
		info.set(X509CertInfo.VALIDITY, new CertificateValidity(new Date(0), new Date(4_000_000_000_000L)));
		X509CertImpl certificate = new X509CertImpl(info);
		certificate.sign(signer.getPrivate(), "SHA256withECDSA");
		return certificate;
	}

	static class Own extends Provider {
		Own(String name) {
			super(name, 1, "of the driver");
		}
	}

	public static class Accepts extends SignatureSpi {
		@Override
		protected void engineInitVerify(PublicKey key) {}

		@Override
		protected void engineInitSign(PrivateKey key) throws InvalidKeyException {
			throw new InvalidKeyException();
		}

		@Override
		protected void engineUpdate(byte b) {}

		@Override
		protected void engineUpdate(byte[] b, int off, int len) {}

		@Override
		protected byte[] engineSign() {
			return null;
		}

		@Override
		protected boolean engineVerify(byte[] signature) {
			return true;
		}

		@Override
		protected void engineSetParameter(String param, Object value) {}

		@Override
		protected Object engineGetParameter(String param) {
			return null;
		}
	}
}
