package dev.dine.framework.system;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.security.keystore.KeyProtection;
import android.security.keystore.StrongBoxUnavailableException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.Security;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

// AOSP 10's AndroidKeyStore: keystore keys reach the workaround provider's ciphers and MACs, every
// other key Bouncy Castle's; the keys live in the system slot's keystore.
public class KeyStoreTest extends android.test.InstrumentationTestCase {
	private static final String STORE = "AndroidKeyStore";
	private static final String WORKAROUND = "AndroidKeyStoreBCWorkaround";
	private static final String AES = "fw-aes";
	private static final String HMAC = "fw-hmac";
	private static final String IMPORTED = "fw-imported";
	private static final byte[] AES_BYTES = new byte[32];
	private static final byte[] PLAIN = "dine keystore, two AES blocks...".getBytes();

	private KeyStore store;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		store = KeyStore.getInstance(STORE);
		store.load(null);
	}

	@Override
	protected void tearDown() throws Exception {
		for (String alias : new String[] {AES, HMAC, IMPORTED})
			store.deleteEntry(alias);
		super.tearDown();
	}

	private static Key keystoreKey(String algorithm, byte[] material) throws Exception {
		Constructor<?> constructor = Class.forName("android.security.keystore.AndroidKeyStoreSecretKey")
		                                 .getDeclaredConstructor(String.class, String.class, String.class, byte[].class);
		constructor.setAccessible(true);
		return (Key)constructor.newInstance("dev.dine.framework.system", "probe", algorithm, material);
	}

	private static byte[] material(Key key) throws Exception {
		Method method = Class.forName("android.security.keystore.AndroidKeyStoreKey").getDeclaredMethod("getMaterial");
		method.setAccessible(true);
		return (byte[])method.invoke(key);
	}

	private static int index(String name) {
		Provider[] providers = Security.getProviders();
		for (int i = 0; i < providers.length; i++) {
			if (providers[i].getName().equals(name))
				return i;
		}
		return -1;
	}

	private static SecretKey generate(String algorithm, KeyGenParameterSpec spec) throws Exception {
		KeyGenerator generator = KeyGenerator.getInstance(algorithm, STORE);
		generator.init(spec);
		return generator.generateKey();
	}

	private static KeyGenParameterSpec.Builder spec(String alias) {
		return new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT);
	}

	private static SecretKey aes(int bits) throws Exception {
		return generate(KeyProperties.KEY_ALGORITHM_AES, spec(AES).setKeySize(bits).build());
	}

	private static void assertFails(Class<? extends Exception> type, String message, Runnable0 action) {
		try {
			action.run();
			fail("no " + type.getSimpleName());
		} catch (Exception e) {
			assertTrue(e.toString(), type.isInstance(e));
			if (message != null)
				assertEquals(message, e.getMessage());
		}
	}

	private interface Runnable0 {
		void run() throws Exception;
	}

	public void testServicesTakeOnlyKeystoreKeys() throws Exception {
		Provider workaround = Security.getProvider(WORKAROUND);
		assertNotNull(workaround);
		Provider.Service gcm = workaround.getService("Cipher", "AES/GCM/NoPadding");
		assertTrue(gcm.supportsParameter(keystoreKey("AES", AES_BYTES)));
		assertFalse(gcm.supportsParameter(new SecretKeySpec(AES_BYTES, "AES")));
		Provider.Service hmac = workaround.getService("Mac", "HmacSHA256");
		assertTrue(hmac.supportsParameter(keystoreKey("HmacSHA256", AES_BYTES)));
		assertFalse(hmac.supportsParameter(new SecretKeySpec(AES_BYTES, "HmacSHA256")));
	}

	public void testWorkaroundComesJustBeforeBouncyCastle() {
		int bc = index("BC");
		assertTrue(bc > 0);
		assertEquals(bc - 1, index(WORKAROUND));
		assertTrue(index(STORE) > bc);
	}

	public void testCipherPicksTheProviderByKey() throws Exception {
		Key key = keystoreKey("AES", AES_BYTES);
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.ENCRYPT_MODE, key);
		assertEquals(WORKAROUND, cipher.getProvider().getName());
		byte[] iv = cipher.getIV();
		assertEquals(12, iv.length);
		byte[] sealed = cipher.doFinal(PLAIN);

		Cipher plain = Cipher.getInstance("AES/GCM/NoPadding");
		plain.init(Cipher.DECRYPT_MODE, new SecretKeySpec(AES_BYTES, "AES"), new GCMParameterSpec(128, iv));
		assertEquals("BC", plain.getProvider().getName());
		assertTrue(Arrays.equals(PLAIN, plain.doFinal(sealed)));

		Cipher open = Cipher.getInstance("AES/GCM/NoPadding");
		open.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
		assertTrue(Arrays.equals(PLAIN, open.doFinal(sealed)));
	}

	public void testMacPicksTheProviderByKey() throws Exception {
		Mac keystore = Mac.getInstance("HmacSHA256");
		keystore.init(keystoreKey("HmacSHA256", AES_BYTES));
		assertEquals(WORKAROUND, keystore.getProvider().getName());
		Mac plain = Mac.getInstance("HmacSHA256");
		plain.init(new SecretKeySpec(AES_BYTES, "HmacSHA256"));
		assertEquals("BC", plain.getProvider().getName());
		assertTrue(Arrays.equals(plain.doFinal(PLAIN), keystore.doFinal(PLAIN)));
	}

	// keymaster's begin refuses another algorithm's or digest's key
	public void testMacTakesOnlyItsOwnKeys() throws Exception {
		assertFails(InvalidKeyException.class, "Keystore operation failed",
		            () -> Mac.getInstance("HmacSHA256").init(keystoreKey("AES", AES_BYTES)));
		assertFails(InvalidKeyException.class, "Keystore operation failed",
		            () -> Mac.getInstance("HmacSHA512").init(keystoreKey("HmacSHA256", AES_BYTES)));
	}

	public void testGeneratedKeyKeepsItsBytes() throws Exception {
		assertEquals(STORE, KeyGenerator.getInstance("AES", STORE).getProvider().getName());
		assertEquals(STORE, store.getProvider().getName());
		SecretKey key = aes(256);
		assertEquals("android.security.keystore.AndroidKeyStoreSecretKey", key.getClass().getName());
		assertEquals("AES", key.getAlgorithm());
		assertNull(key.getEncoded());
		assertNull(key.getFormat());
		assertEquals(32, material(key).length);
	}

	public void testEveryTransformationRoundTrips() throws Exception {
		SecretKey key = aes(128);
		String[] transformations = {"AES/ECB/NoPadding", "AES/ECB/PKCS7Padding", "AES/CBC/NoPadding", "AES/CBC/PKCS7Padding",
		                            "AES/CTR/NoPadding", "AES/GCM/NoPadding"};
		int[] ivs = {0, 0, 16, 16, 16, 12};
		for (int i = 0; i < transformations.length; i++) {
			Cipher cipher = Cipher.getInstance(transformations[i]);
			cipher.init(Cipher.ENCRYPT_MODE, key);
			assertEquals(transformations[i], WORKAROUND, cipher.getProvider().getName());
			assertEquals(transformations[i], ivs[i], cipher.getIV() == null ? 0 : cipher.getIV().length);
			byte[] sealed = cipher.doFinal(PLAIN);
			Cipher open = Cipher.getInstance(transformations[i]);
			// not getParameters(): no provider here has AES or GCM AlgorithmParameters
			if (ivs[i] == 0)
				open.init(Cipher.DECRYPT_MODE, key);
			else if (ivs[i] == 12)
				open.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, cipher.getIV()));
			else
				open.init(Cipher.DECRYPT_MODE, key, new IvParameterSpec(cipher.getIV()));
			assertTrue(transformations[i], Arrays.equals(PLAIN, open.doFinal(sealed)));
		}
	}

	public void testGcmTakesAesKeymastersParameters() throws Exception {
		SecretKey key = aes(128);
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		assertFails(InvalidAlgorithmParameterException.class, "Unsupported IV length: 16 bytes. Only 12 bytes long IV supported",
		            () -> cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, new byte[16])));
		assertFails(InvalidAlgorithmParameterException.class, "Unsupported tag length: 64 bits. Supported lengths: 96, 104, 112, 120, 128",
		            () -> cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(64, new byte[12])));

		cipher.init(Cipher.ENCRYPT_MODE, key);
		cipher.updateAAD("header".getBytes());
		byte[] sealed = cipher.doFinal(PLAIN);
		GCMParameterSpec params = new GCMParameterSpec(128, cipher.getIV());
		Cipher open = Cipher.getInstance("AES/GCM/NoPadding");
		open.init(Cipher.DECRYPT_MODE, key, params);
		open.updateAAD("header".getBytes());
		assertTrue(Arrays.equals(PLAIN, open.doFinal(sealed)));
		open.init(Cipher.DECRYPT_MODE, key, params);
		open.updateAAD("other!".getBytes());
		assertFails(AEADBadTagException.class, null, () -> open.doFinal(sealed));
		sealed[0] ^= 1;
		open.init(Cipher.DECRYPT_MODE, key, params);
		open.updateAAD("header".getBytes());
		assertFails(AEADBadTagException.class, null, () -> open.doFinal(sealed));
	}

	// AOSP's table: the keystore offers PKCS7Padding only; BC's PKCS5Padding takes the key and finds no bytes
	public void testPkcs5PaddingTakesNoKeystoreKey() throws Exception {
		SecretKey key = aes(128);
		assertFails(NullPointerException.class, null,
		            () -> Cipher.getInstance("AES/CBC/PKCS5Padding").init(Cipher.ENCRYPT_MODE, key));
	}

	public void testKeySizes() throws Exception {
		assertEquals(16, material(generate("AES", spec(AES).build())).length);
		for (int bits : new int[] {128, 192, 256})
			assertEquals(bits / 8, material(aes(bits)).length);
		assertFails(InvalidAlgorithmParameterException.class, "Unsupported key size: 64. Supported: 128, 192, 256.", () -> aes(64));
		assertFails(InvalidAlgorithmParameterException.class, "Key size must be a multiple of 8: 100", () -> aes(100));

		KeyGenParameterSpec sign = new KeyGenParameterSpec.Builder(HMAC, KeyProperties.PURPOSE_SIGN).build();
		assertEquals(20, material(generate("HmacSHA1", sign)).length);
		assertEquals(32, material(generate("HmacSHA256", sign)).length);
		assertEquals(64, material(generate("HmacSHA512", sign)).length);
		assertFails(InvalidAlgorithmParameterException.class, "HMAC key size must be at least 64 bits.",
		            () -> generate("HmacSHA256", new KeyGenParameterSpec.Builder(HMAC, KeyProperties.PURPOSE_SIGN).setKeySize(56).build()));
	}

	public void testGeneratorNeedsItsSpec() throws Exception {
		KeyGenerator generator = KeyGenerator.getInstance("AES", STORE);
		String message = "Cannot initialize without a android.security.keystore.KeyGenParameterSpec parameter";
		assertFails(UnsupportedOperationException.class, message, () -> generator.init(256));
		assertFails(UnsupportedOperationException.class, message, () -> generator.init(new SecureRandom()));
		assertFails(InvalidAlgorithmParameterException.class, message, () -> generator.init(new GCMParameterSpec(128, new byte[12])));
		assertFails(IllegalStateException.class, "Not initialized", generator::generateKey);
	}

	public void testNoStrongBox() throws Exception {
		assertFails(StrongBoxUnavailableException.class, null,
		            () -> generate("AES", spec(AES).setIsStrongBoxBacked(true).build()));
		assertFalse(store.containsAlias(AES));
	}

	public void testKeyStoreEntries() throws Exception {
		SecretKey key = aes(128);
		KeyGenParameterSpec sign = new KeyGenParameterSpec.Builder(HMAC, KeyProperties.PURPOSE_SIGN).build();
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(generate("HmacSHA256", sign));
		byte[] tag = mac.doFinal(PLAIN);

		assertTrue(store.containsAlias(AES));
		assertTrue(store.isKeyEntry(AES));
		assertFalse(store.isCertificateEntry(AES));
		assertTrue(Collections.list(store.aliases()).containsAll(Arrays.asList(AES, HMAC)));
		assertEquals(Collections.list(store.aliases()).size(), store.size());
		assertEquals(key, store.getKey(AES, null));
		assertTrue(store.getEntry(AES, null) instanceof KeyStore.SecretKeyEntry);
		Mac again = Mac.getInstance("HmacSHA256");
		again.init((Key)store.getKey(HMAC, null));
		assertTrue(Arrays.equals(tag, again.doFinal(PLAIN)));
		Date created = store.getCreationDate(AES);
		assertTrue(String.valueOf(created), created != null && Math.abs(created.getTime() - System.currentTimeMillis()) < 60_000);
		assertNull(store.getCertificate(AES));

		store.deleteEntry(AES);
		assertFalse(store.containsAlias(AES));
		assertNull(store.getKey(AES, null));
		assertNull(store.getCreationDate(AES));
		assertNull(store.getEntry(AES, null));
		store.deleteEntry(AES);
		assertTrue(store.containsAlias(HMAC));

		assertFails(UnsupportedOperationException.class, "Can not serialize AndroidKeyStore to OutputStream",
		            () -> store.store(new ByteArrayOutputStream(), null));
		assertFails(IllegalArgumentException.class, "InputStream not supported",
		            () -> KeyStore.getInstance(STORE).load(new ByteArrayInputStream(new byte[0]), null));
	}

	public void testNullAliasThrows() throws Exception {
		aes(128);   // the none backend reads a null alias only while it holds an entry
		assertFails(NullPointerException.class, "alias == null", () -> store.getKey(null, null));
		assertFails(NullPointerException.class, "alias == null", () -> store.deleteEntry(null));
	}

	public void testImportNeedsKeyProtection() throws Exception {
		byte[] bytes = new byte[16];
		new SecureRandom().nextBytes(bytes);
		SecretKeySpec plainKey = new SecretKeySpec(bytes, "AES");
		String message = "Protection parameters must be specified when importing a symmetric key";
		assertFails(KeyStoreException.class, message, () -> store.setEntry(IMPORTED, new KeyStore.SecretKeyEntry(plainKey), null));
		assertFails(KeyStoreException.class, message, () -> store.setKeyEntry(IMPORTED, plainKey, null, null));
		assertFalse(store.containsAlias(IMPORTED));
		assertFails(KeyStoreException.class, null,
		            () -> store.setEntry(IMPORTED, new KeyStore.SecretKeyEntry(new SecretKeySpec(bytes, "Blowfish")),
		                                 new KeyProtection.Builder(KeyProperties.PURPOSE_ENCRYPT).build()));

		store.setEntry(IMPORTED, new KeyStore.SecretKeyEntry(plainKey),
		               new KeyProtection.Builder(KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
		                   .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
		                   .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
		                   .build());
		Cipher bc = Cipher.getInstance("AES/GCM/NoPadding");
		byte[] iv = new byte[12];
		new SecureRandom().nextBytes(iv);
		bc.init(Cipher.ENCRYPT_MODE, plainKey, new GCMParameterSpec(128, iv));
		assertEquals("BC", bc.getProvider().getName());
		byte[] sealed = bc.doFinal(PLAIN);
		Cipher open = Cipher.getInstance("AES/GCM/NoPadding");
		open.init(Cipher.DECRYPT_MODE, store.getKey(IMPORTED, null), new GCMParameterSpec(128, iv));
		assertEquals(WORKAROUND, open.getProvider().getName());
		assertTrue(Arrays.equals(PLAIN, open.doFinal(sealed)));
	}
}
