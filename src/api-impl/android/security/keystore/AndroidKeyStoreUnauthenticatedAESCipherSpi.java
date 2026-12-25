/*
 * Portions Copyright (C) 2015 The Android Open Source Project, from
 * keystore/java/android/security/keystore/AndroidKeyStoreUnauthenticatedAESCipherSpi.java at
 * android-security-10.0.0_r75; the rest is ours, MIT.
 */

package android.security.keystore;

import java.security.AlgorithmParameters;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.SecureRandom;
import java.security.spec.AlgorithmParameterSpec;
import java.security.spec.InvalidParameterSpecException;
import javax.crypto.spec.IvParameterSpec;

/**
 * Base class for Android Keystore unauthenticated AES {@link javax.crypto.CipherSpi}
 * implementations.
 *
 * @hide
 */
abstract class AndroidKeyStoreUnauthenticatedAESCipherSpi extends AndroidKeyStoreCipherSpiBase {

	abstract static class ECB extends AndroidKeyStoreUnauthenticatedAESCipherSpi {
		protected ECB(String padding) {
			super("ECB", padding, false);
		}

		public static class NoPadding extends ECB {
			public NoPadding() {
				super("NoPadding");
			}
		}

		public static class PKCS7Padding extends ECB {
			public PKCS7Padding() {
				super("PKCS7Padding");
			}
		}
	}

	abstract static class CBC extends AndroidKeyStoreUnauthenticatedAESCipherSpi {
		protected CBC(String padding) {
			super("CBC", padding, true);
		}

		public static class NoPadding extends CBC {
			public NoPadding() {
				super("NoPadding");
			}
		}

		public static class PKCS7Padding extends CBC {
			public PKCS7Padding() {
				super("PKCS7Padding");
			}
		}
	}

	abstract static class CTR extends AndroidKeyStoreUnauthenticatedAESCipherSpi {
		protected CTR(String padding) {
			super("CTR", padding, true);
		}

		public static class NoPadding extends CTR {
			public NoPadding() {
				super("NoPadding");
			}
		}
	}

	private final boolean ivRequired;

	AndroidKeyStoreUnauthenticatedAESCipherSpi(String mode, String padding, boolean ivRequired) {
		super("AES/" + mode + "/" + padding);
		this.ivRequired = ivRequired;
	}

	/* Copyright (C) 2015 The Android Open Source Project: the three initAlgorithmSpecificParameters;
	 * keymaster's 16 random IV bytes come from Bouncy Castle here */
	@Override
	AlgorithmParameterSpec parameters(boolean encrypting, SecureRandom random) throws InvalidKeyException {
		if (!ivRequired) {
			return null;
		}

		// IV is used
		if (!encrypting) {
			throw new InvalidKeyException("IV required when decrypting"
			                              + ". Use IvParameterSpec or AlgorithmParameters to provide it.");
		}
		return null;
	}

	@Override
	AlgorithmParameterSpec parameters(boolean encrypting, AlgorithmParameterSpec params, SecureRandom random)
	    throws InvalidAlgorithmParameterException {
		if (!ivRequired) {
			if (params != null) {
				throw new InvalidAlgorithmParameterException("Unsupported parameters: " + params);
			}
			return null;
		}

		// IV is used
		if (params == null) {
			if (!encrypting) {
				// IV must be provided by the caller
				throw new InvalidAlgorithmParameterException(
				    "IvParameterSpec must be provided when decrypting");
			}
			return null;
		}
		if (!(params instanceof IvParameterSpec)) {
			throw new InvalidAlgorithmParameterException("Only IvParameterSpec supported");
		}
		if (((IvParameterSpec)params).getIV() == null) {
			throw new InvalidAlgorithmParameterException("Null IV in IvParameterSpec");
		}
		return params;
	}

	@Override
	AlgorithmParameterSpec parameters(boolean encrypting, AlgorithmParameters params, SecureRandom random)
	    throws InvalidAlgorithmParameterException {
		if (!ivRequired) {
			if (params != null) {
				throw new InvalidAlgorithmParameterException("Unsupported parameters: " + params);
			}
			return null;
		}

		// IV is used
		if (params == null) {
			if (!encrypting) {
				// IV must be provided by the caller
				throw new InvalidAlgorithmParameterException("IV required when decrypting"
				                                             + ". Use IvParameterSpec or AlgorithmParameters to provide it.");
			}
			return null;
		}

		if (!"AES".equalsIgnoreCase(params.getAlgorithm())) {
			throw new InvalidAlgorithmParameterException(
			    "Unsupported AlgorithmParameters algorithm: " + params.getAlgorithm()
			    + ". Supported: AES");
		}

		IvParameterSpec ivSpec;
		try {
			ivSpec = params.getParameterSpec(IvParameterSpec.class);
		} catch (InvalidParameterSpecException e) {
			if (!encrypting) {
				// IV must be provided by the caller
				throw new InvalidAlgorithmParameterException("IV required when decrypting"
				                                             + ", but not found in parameters: " + params,
				                                             e);
			}
			return null;
		}
		if (ivSpec.getIV() == null) {
			throw new InvalidAlgorithmParameterException("Null IV in AlgorithmParameters");
		}
		return ivSpec;
	}
}
