/*
 * Portions Copyright (C) 2015 The Android Open Source Project, from
 * keystore/java/android/security/keystore/AndroidKeyStoreKeyGeneratorSpi.java at
 * android-security-10.0.0_r75; the rest is ours, MIT.
 */

package android.security.keystore;

import android.atl.ATLLoadedApp;
import java.security.InvalidAlgorithmParameterException;
import java.security.KeyStoreException;
import java.security.ProviderException;
import java.security.SecureRandom;
import java.security.spec.AlgorithmParameterSpec;
import javax.crypto.KeyGeneratorSpi;
import javax.crypto.SecretKey;

/**
 * Generates a secret key into the keystore under the spec's alias. Of the spec, only the alias,
 * the key size and StrongBox count.
 */
public abstract class AndroidKeyStoreKeyGeneratorSpi extends KeyGeneratorSpi {
	// the app's SecureRandom isn't used: keymaster only mixes it into its own
	private static final SecureRandom RANDOM = new SecureRandom();

	/* Copyright (C) 2015 The Android Open Source Project: the algorithms, their default sizes and checks */
	public static class AES extends AndroidKeyStoreKeyGeneratorSpi {
		public AES() {
			super(KeyProperties.KEY_ALGORITHM_AES, 128);
		}

		@Override
		protected void engineInit(AlgorithmParameterSpec params, SecureRandom random)
		    throws InvalidAlgorithmParameterException {
			super.engineInit(params, random);
			if ((mKeySizeBits != 128) && (mKeySizeBits != 192) && (mKeySizeBits != 256)) {
				throw new InvalidAlgorithmParameterException(
				    "Unsupported key size: " + mKeySizeBits + ". Supported: 128, 192, 256.");
			}
		}
	}

	protected static abstract class HmacBase extends AndroidKeyStoreKeyGeneratorSpi {
		protected HmacBase(String algorithm, int digestBits) {
			super(algorithm, digestBits);
		}

		@Override
		protected void engineInit(AlgorithmParameterSpec params, SecureRandom random)
		    throws InvalidAlgorithmParameterException {
			super.engineInit(params, random);
			if (mKeySizeBits < 64)
				throw new InvalidAlgorithmParameterException("HMAC key size must be at least 64 bits.");
			if (mKeySizeBits > 512 && mSpec.isStrongBoxBacked())
				throw new InvalidAlgorithmParameterException("StrongBox HMAC key size must be smaller than 512 bits.");
		}
	}

	public static class HmacSHA1 extends HmacBase {
		public HmacSHA1() {
			super(KeyProperties.KEY_ALGORITHM_HMAC_SHA1, 160);
		}
	}

	public static class HmacSHA224 extends HmacBase {
		public HmacSHA224() {
			super(KeyProperties.KEY_ALGORITHM_HMAC_SHA224, 224);
		}
	}

	public static class HmacSHA256 extends HmacBase {
		public HmacSHA256() {
			super(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, 256);
		}
	}

	public static class HmacSHA384 extends HmacBase {
		public HmacSHA384() {
			super(KeyProperties.KEY_ALGORITHM_HMAC_SHA384, 384);
		}
	}

	public static class HmacSHA512 extends HmacBase {
		public HmacSHA512() {
			super(KeyProperties.KEY_ALGORITHM_HMAC_SHA512, 512);
		}
	}

	private final String mAlgorithm;
	private final int mDefaultKeySizeBits;

	protected KeyGenParameterSpec mSpec;
	protected int mKeySizeBits;

	protected AndroidKeyStoreKeyGeneratorSpi(String algorithm, int defaultKeySizeBits) {
		mAlgorithm = algorithm;
		mDefaultKeySizeBits = defaultKeySizeBits;
	}

	/* Copyright (C) 2015 The Android Open Source Project: init's checks */
	@Override
	protected void engineInit(SecureRandom random) {
		throw new UnsupportedOperationException("Cannot initialize without a "
		                                        + KeyGenParameterSpec.class.getName() + " parameter");
	}

	@Override
	protected void engineInit(int keySize, SecureRandom random) {
		throw new UnsupportedOperationException("Cannot initialize without a "
		                                        + KeyGenParameterSpec.class.getName() + " parameter");
	}

	@Override
	protected void engineInit(AlgorithmParameterSpec params, SecureRandom random)
	    throws InvalidAlgorithmParameterException {
		mSpec = null;
		mKeySizeBits = -1;
		if ((params == null) || (!(params instanceof KeyGenParameterSpec))) {
			throw new InvalidAlgorithmParameterException("Cannot initialize without a "
			                                             + KeyGenParameterSpec.class.getName() + " parameter");
		}
		KeyGenParameterSpec spec = (KeyGenParameterSpec)params;
		if (spec.getKeystoreAlias() == null)
			throw new InvalidAlgorithmParameterException("KeyStore entry alias not provided");
		int keySizeBits = (spec.getKeySize() != -1) ? spec.getKeySize() : mDefaultKeySizeBits;
		if (keySizeBits <= 0)
			throw new InvalidAlgorithmParameterException("Key size must be positive: " + keySizeBits);
		else if ((keySizeBits % 8) != 0)
			throw new InvalidAlgorithmParameterException("Key size must be a multiple of 8: " + keySizeBits);
		if (spec.getSignaturePaddings().length > 0)
			throw new InvalidAlgorithmParameterException("Signature paddings not supported for symmetric key algorithms");
		mSpec = spec;
		mKeySizeBits = keySizeBits;
	}

	@Override
	protected SecretKey engineGenerateKey() {
		KeyGenParameterSpec spec = mSpec;
		if (spec == null)
			throw new IllegalStateException("Not initialized");
		if (spec.isStrongBoxBacked())
			throw new StrongBoxUnavailableException("Failed to generate key");
		String pkg = ATLLoadedApp.ofCurrentThreadOrThrow().pkg.packageName;
		byte[] material = new byte[mKeySizeBits / 8];
		RANDOM.nextBytes(material);
		try {
			AndroidKeyStoreSpi.store(pkg, spec.getKeystoreAlias(), mAlgorithm, material);
		} catch (KeyStoreException e) {
			throw new ProviderException("Keystore operation failed", e);
		}
		return new AndroidKeyStoreSecretKey(pkg, spec.getKeystoreAlias(), mAlgorithm, material);
	}
}
