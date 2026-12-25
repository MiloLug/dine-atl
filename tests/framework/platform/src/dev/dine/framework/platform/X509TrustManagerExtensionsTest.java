// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.net.http.X509TrustManagerExtensions;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import junit.framework.TestCase;

public class X509TrustManagerExtensionsTest extends TestCase {
	private static X509Certificate certificate(String base64) throws Exception {
		return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(
				new ByteArrayInputStream(android.util.Base64.decode(base64, 0)));
	}

	private static X509Certificate[] chain(String... certificates) throws Exception {
		X509Certificate[] chain = new X509Certificate[certificates.length];
		for (int i = 0; i < chain.length; i++)
			chain[i] = certificate(certificates[i]);
		return chain;
	}

	private static X509TrustManager trusting(String... roots) throws Exception {
		KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
		store.load(null, null);
		for (String root : roots)
			store.setCertificateEntry("root" + store.size(), certificate(root));
		TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		factory.init(store);
		return (X509TrustManager) factory.getTrustManagers()[0];
	}

	public static class PlainTrustManager implements X509TrustManager {
		@Override public void checkClientTrusted(X509Certificate[] chain, String authType) {}
		@Override public void checkServerTrusted(X509Certificate[] chain, String authType) {}
		@Override public X509Certificate[] getAcceptedIssuers() {
			return new X509Certificate[0];
		}
	}

	public static class HostTrustManager extends PlainTrustManager {
		Object answer;
		Exception failure;
		Error error;
		String askedHost, askedType;

		public Object checkServerTrusted(X509Certificate[] chain, String authType, String host) throws Exception {
			askedType = authType;
			askedHost = host;
			if (failure != null)
				throw failure;
			if (error != null)
				throw error;
			return answer;
		}
	}

	public static class OcspTrustManager extends HostTrustManager {
		public Object checkServerTrusted(X509Certificate[] chain, byte[] ocsp, byte[] sct, String authType, String host)
				throws Exception {
			return checkServerTrusted(chain, authType, host);
		}

		public boolean isSameTrustConfiguration(String one, String other) {
			return one.equals(other);
		}
	}

	private static class HiddenTrustManager extends PlainTrustManager {
		public List<X509Certificate> checkServerTrusted(X509Certificate[] chain, String authType, String host) {
			return Arrays.asList(chain);
		}
	}

	public void testAGoodChainComesBackUpToItsRoot() throws Exception {
		X509TrustManagerExtensions extensions = new X509TrustManagerExtensions(trusting(Certs.ROOT));
		X509Certificate[] sent = chain(Certs.SERVER, Certs.INTERMEDIATE);
		List<X509Certificate> verified = Arrays.asList(chain(Certs.SERVER, Certs.INTERMEDIATE, Certs.ROOT));
		assertEquals(verified, extensions.checkServerTrusted(sent, "RSA", "host.test"));
		assertEquals(verified, extensions.checkServerTrusted(sent, null, null, "RSA", "host.test"));
	}

	public void testBadChainsAreRejected() throws Exception {
		String[][] bad = {{Certs.SERVER}, {Certs.EXPIRED, Certs.INTERMEDIATE}, {Certs.SELF_SIGNED},
				{Certs.BY_OTHER, Certs.OTHER_ROOT}, {Certs.BY_IMPOSTOR, Certs.IMPOSTOR_ROOT},
				{Certs.BY_LEAF, Certs.SERVER, Certs.INTERMEDIATE}};
		for (int i = 0; i < bad.length; i++) {
			X509TrustManagerExtensions extensions = new X509TrustManagerExtensions(trusting(Certs.ROOT));
			try {
				extensions.checkServerTrusted(chain(bad[i]), "RSA", "host.test");
				fail("chain " + i);
			} catch (CertificateException expected) {
			}
		}
	}

	public void testAPlainTrustManagerIsRefused() {
		try {
			new X509TrustManagerExtensions(new PlainTrustManager());
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testAnAppsTrustManagerIsAskedWithTheHost() throws Exception {
		HostTrustManager manager = new HostTrustManager();
		X509Certificate[] sent = chain(Certs.SERVER);
		manager.answer = Arrays.asList(sent);
		X509TrustManagerExtensions extensions = new X509TrustManagerExtensions(manager);
		assertSame(manager.answer, extensions.checkServerTrusted(sent, "EC", "host.test"));
		assertEquals("host.test", manager.askedHost);
		assertEquals("EC", manager.askedType);
		try {
			extensions.checkServerTrusted(sent, null, null, "EC", "host.test");
			fail("no method with OCSP data");
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testNoVerifiedChainIsARejection() throws Exception {
		OcspTrustManager manager = new OcspTrustManager();
		X509TrustManagerExtensions extensions = new X509TrustManagerExtensions(manager);
		X509Certificate[] sent = chain(Certs.SERVER);
		for (Object answer : new Object[] {null, Collections.emptyList(), "trusted", sent}) {
			manager.answer = answer;
			try {
				extensions.checkServerTrusted(sent, "EC", "host.test");
				fail("" + answer);
			} catch (CertificateException expected) {
			}
			try {
				extensions.checkServerTrusted(sent, null, null, "EC", "host.test");
				fail("with OCSP data: " + answer);
			} catch (CertificateException expected) {
			}
		}
	}

	public void testExceptionsOfTheTrustManager() throws Exception {
		HostTrustManager manager = new HostTrustManager();
		X509TrustManagerExtensions extensions = new X509TrustManagerExtensions(manager);
		X509Certificate[] sent = chain(Certs.SERVER);
		for (Exception failure : new Exception[] {new CertificateException(), new IllegalStateException()}) {
			manager.failure = failure;
			try {
				extensions.checkServerTrusted(sent, "EC", "host.test");
				fail();
			} catch (CertificateException | IllegalStateException e) {
				assertSame(failure, e);
			}
		}
		manager.failure = new IOException();
		try {
			extensions.checkServerTrusted(sent, "EC", "host.test");
			fail();
		} catch (CertificateException e) {
			assertSame(manager.failure, e.getCause());
		}
		manager.failure = null;
		manager.error = new UnsatisfiedLinkError();
		try {
			extensions.checkServerTrusted(sent, "EC", "host.test");
			fail();
		} catch (CertificateException e) {
			assertSame(manager.error, e.getCause());
		}
	}

	// ART's reflection looks at the method's access only, as Android's does
	public void testATrustManagerThatIsNotPublicIsAsked() throws Exception {
		X509TrustManagerExtensions extensions = new X509TrustManagerExtensions(new HiddenTrustManager());
		X509Certificate[] sent = chain(Certs.SERVER);
		assertEquals(Arrays.asList(sent), extensions.checkServerTrusted(sent, "EC", "host.test"));
	}

	public void testTrustConfiguration() throws Exception {
		X509TrustManagerExtensions platform = new X509TrustManagerExtensions(trusting(Certs.ROOT));
		assertTrue(platform.isSameTrustConfiguration("a.test", "b.test"));
		assertFalse(platform.isUserAddedCertificate(certificate(Certs.ROOT)));
		X509TrustManagerExtensions own = new X509TrustManagerExtensions(new OcspTrustManager());
		assertTrue(own.isSameTrustConfiguration("a.test", "a.test"));
		assertFalse(own.isSameTrustConfiguration("a.test", "b.test"));
	}
}
