/*
 * Portions Copyright (C) 2012 The Android Open Source Project, from
 * keystore/java/android/security/keystore/AndroidKeyStoreSpi.java at android-security-10.0.0_r75;
 * the rest is ATL's.
 */

package android.security.keystore;

import android.atl.ATLKeystore;
import android.atl.ATLLoadedApp;
import android.util.Slog;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyStore.Entry;
import java.security.KeyStore.LoadStoreParameter;
import java.security.KeyStore.PrivateKeyEntry;
import java.security.KeyStore.ProtectionParameter;
import java.security.KeyStore.SecretKeyEntry;
import java.security.KeyStore.TrustedCertificateEntry;
import java.security.KeyStoreException;
import java.security.KeyStoreSpi;
import java.security.NoSuchAlgorithmException;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import javax.crypto.SecretKey;

/**
 * The app's secret keys in the system slot's keystore, a blob per alias: the algorithm's UTF-8
 * length as a big-endian int, the algorithm, the key bytes. No private keys or certificates.
 */
public class AndroidKeyStoreSpi extends KeyStoreSpi {
	public static final String NAME = "AndroidKeyStore";
	private static final String TAG = NAME;

	private String pkg; // set by load, as AOSP's uid

	static void store(String pkg, String alias, String algorithm, byte[] material) throws KeyStoreException {
		byte[] name = algorithm.getBytes(StandardCharsets.UTF_8);
		ByteBuffer blob = ByteBuffer.allocate(4 + name.length + material.length);
		blob.putInt(name.length);
		blob.put(name);
		blob.put(material);
		ATLKeystore.put(pkg, alias, blob.array());
	}

	static AndroidKeyStoreSecretKey load(String pkg, String alias) throws KeyStoreException {
		ATLKeystore.Entry entry = ATLKeystore.get(pkg, alias);
		if (entry == null)
			return null;
		try {
			ByteBuffer blob = ByteBuffer.wrap(entry.blob);
			byte[] name = new byte[blob.getInt()];
			blob.get(name);
			byte[] material = new byte[blob.remaining()];
			blob.get(material);
			return new AndroidKeyStoreSecretKey(pkg, alias, new String(name, StandardCharsets.UTF_8), material);
		} catch (BufferUnderflowException | NegativeArraySizeException e) {
			throw new KeyStoreException("Malformed entry: " + alias, e);
		}
	}

	/** The digest an HMAC key algorithm implies; null for any other algorithm. */
	static String impliedDigest(String keyAlgorithm) {
		switch (keyAlgorithm.toUpperCase(Locale.US)) {
			case "HMACSHA1": return KeyProperties.DIGEST_SHA1;
			case "HMACSHA224": return KeyProperties.DIGEST_SHA224;
			case "HMACSHA256": return KeyProperties.DIGEST_SHA256;
			case "HMACSHA384": return KeyProperties.DIGEST_SHA384;
			case "HMACSHA512": return KeyProperties.DIGEST_SHA512;
			default: return null;
		}
	}

	private String pkg() {
		if (pkg == null)
			throw new IllegalStateException("KeyStore not loaded");
		return pkg;
	}

	@Override
	public Key engineGetKey(String alias, char[] password) throws NoSuchAlgorithmException, UnrecoverableKeyException {
		try {
			return load(pkg(), alias);
		} catch (KeyStoreException e) {
			UnrecoverableKeyException unrecoverable = new UnrecoverableKeyException(e.getMessage());
			unrecoverable.initCause(e);
			throw unrecoverable;
		}
	}

	@Override
	public Certificate[] engineGetCertificateChain(String alias) {
		if (alias == null)
			throw new NullPointerException("alias == null");
		return null;
	}

	@Override
	public Certificate engineGetCertificate(String alias) {
		if (alias == null)
			throw new NullPointerException("alias == null");
		return null;
	}

	@Override
	public Date engineGetCreationDate(String alias) {
		if (alias == null)
			throw new NullPointerException("alias == null");
		try {
			ATLKeystore.Entry entry = ATLKeystore.get(pkg(), alias);
			return entry == null || entry.createdMs < 0 ? null : new Date(entry.createdMs);
		} catch (KeyStoreException e) {
			Slog.w(TAG, "no creation date for " + alias, e);
			return null;
		}
	}

	@Override
	public void engineSetKeyEntry(String alias, Key key, char[] password, Certificate[] chain) throws KeyStoreException {
		if ((password != null) && (password.length > 0))
			throw new KeyStoreException("entries cannot be protected with passwords");
		if (key instanceof SecretKey)
			setSecretKeyEntry(alias, (SecretKey)key, null);
		else
			throw new KeyStoreException("Only SecretKey is supported");
	}

	/* Copyright (C) 2012 The Android Open Source Project: setSecretKeyEntry's checks */
	private void setSecretKeyEntry(String entryAlias, SecretKey key, ProtectionParameter param) throws KeyStoreException {
		if ((param != null) && (!(param instanceof KeyProtection))) {
			throw new KeyStoreException("Unsupported protection parameter class: " + param.getClass().getName()
			                            + ". Supported: " + KeyProtection.class.getName());
		}
		KeyProtection params = (KeyProtection)param;

		if (key instanceof AndroidKeyStoreSecretKey) {
			// a keystore key can't be copied to another entry, and its own entry holds it already
			String keyEntryAlias = ((AndroidKeyStoreSecretKey)key).getAlias();
			if (!entryAlias.equals(keyEntryAlias)) {
				throw new KeyStoreException("Can only replace KeyStore-backed keys with same"
				                            + " alias: " + entryAlias + " != " + keyEntryAlias);
			}
			if (params != null) {
				throw new KeyStoreException("Modifying KeyStore-backed key using protection"
				                            + " parameters not supported");
			}
			return;
		}

		if (params == null)
			throw new KeyStoreException("Protection parameters must be specified when importing a symmetric key");

		String keyExportFormat = key.getFormat();
		if (keyExportFormat == null)
			throw new KeyStoreException("Only secret keys that export their key material are supported");
		else if (!"RAW".equals(keyExportFormat))
			throw new KeyStoreException("Unsupported secret key material export format: " + keyExportFormat);
		byte[] keyMaterial = key.getEncoded();
		if (keyMaterial == null)
			throw new KeyStoreException("Key did not export its key material despite supporting RAW format export");

		String algorithm = key.getAlgorithm();
		if (!KeyProperties.KEY_ALGORITHM_AES.equalsIgnoreCase(algorithm) && impliedDigest(algorithm) == null) {
			throw new KeyStoreException(new IllegalArgumentException("Unsupported secret key algorithm: " + algorithm));
		}
		store(pkg(), entryAlias, algorithm, keyMaterial);
	}

	@Override
	public void engineSetKeyEntry(String alias, byte[] userKey, Certificate[] chain) throws KeyStoreException {
		throw new KeyStoreException("Operation not supported because key encoding is unknown");
	}

	@Override
	public void engineSetCertificateEntry(String alias, Certificate cert) throws KeyStoreException {
		throw new KeyStoreException("Certificate entries are not supported");
	}

	@Override
	public void engineDeleteEntry(String alias) throws KeyStoreException {
		try {
			ATLKeystore.delete(pkg(), alias);
		} catch (KeyStoreException e) {
			throw new KeyStoreException("Failed to delete entry: " + alias, e);
		}
	}

	private Set<String> aliases() {
		try {
			return new HashSet<>(Arrays.asList(ATLKeystore.aliases(pkg())));
		} catch (KeyStoreException e) {
			Slog.w(TAG, "no aliases", e);
			return new HashSet<>();
		}
	}

	@Override
	public Enumeration<String> engineAliases() {
		return Collections.enumeration(aliases());
	}

	@Override
	public boolean engineContainsAlias(String alias) {
		if (alias == null)
			throw new NullPointerException("alias == null");
		try {
			return ATLKeystore.get(pkg(), alias) != null;
		} catch (KeyStoreException e) {
			Slog.w(TAG, "can't tell whether " + alias + " exists", e);
			return false;
		}
	}

	@Override
	public int engineSize() {
		return aliases().size();
	}

	@Override
	public boolean engineIsKeyEntry(String alias) {
		return engineContainsAlias(alias);
	}

	@Override
	public boolean engineIsCertificateEntry(String alias) {
		return false;
	}

	@Override
	public String engineGetCertificateAlias(Certificate cert) {
		return null;
	}

	@Override
	public void engineStore(OutputStream stream, char[] password) throws IOException, NoSuchAlgorithmException, CertificateException {
		throw new UnsupportedOperationException("Can not serialize AndroidKeyStore to OutputStream");
	}

	@Override
	public void engineLoad(InputStream stream, char[] password) throws IOException, NoSuchAlgorithmException, CertificateException {
		if (stream != null)
			throw new IllegalArgumentException("InputStream not supported");
		if (password != null)
			throw new IllegalArgumentException("password not supported");
		pkg = ATLLoadedApp.ofCurrentThreadOrThrow().pkg.packageName;
	}

	@Override
	public void engineLoad(LoadStoreParameter param) throws IOException, NoSuchAlgorithmException, CertificateException {
		if (param != null)
			throw new IllegalArgumentException("Unsupported param type: " + param.getClass());
		engineLoad(null, null);
	}

	@Override
	public void engineSetEntry(String alias, Entry entry, ProtectionParameter param) throws KeyStoreException {
		if (entry == null)
			throw new KeyStoreException("entry == null");
		if (entry instanceof TrustedCertificateEntry) {
			engineSetCertificateEntry(alias, ((TrustedCertificateEntry)entry).getTrustedCertificate());
		} else if (entry instanceof PrivateKeyEntry) {
			throw new KeyStoreException("Only SecretKey is supported");
		} else if (entry instanceof SecretKeyEntry) {
			setSecretKeyEntry(alias, ((SecretKeyEntry)entry).getSecretKey(), param);
		} else {
			throw new KeyStoreException("Entry must be a PrivateKeyEntry, SecretKeyEntry or TrustedCertificateEntry"
			                            + "; was " + entry);
		}
	}
}
