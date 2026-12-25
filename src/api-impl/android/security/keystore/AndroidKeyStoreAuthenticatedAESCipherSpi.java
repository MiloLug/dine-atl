/*
 * Portions Copyright (C) 2015 The Android Open Source Project, from
 * keystore/java/android/security/keystore/AndroidKeyStoreAuthenticatedAESCipherSpi.java at
 * android-security-10.0.0_r75; the rest is ours, MIT.
 */

package android.security.keystore;

import java.security.AlgorithmParameters;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.SecureRandom;
import java.security.spec.AlgorithmParameterSpec;
import java.security.spec.InvalidParameterSpecException;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Base class for Android Keystore authenticated AES {@link javax.crypto.CipherSpi}
 * implementations.
 *
 * @hide
 */
abstract class AndroidKeyStoreAuthenticatedAESCipherSpi extends AndroidKeyStoreCipherSpiBase {

	abstract static class GCM extends AndroidKeyStoreAuthenticatedAESCipherSpi {
		static final int MIN_SUPPORTED_TAG_LENGTH_BITS = 96;
		private static final int MAX_SUPPORTED_TAG_LENGTH_BITS = 128;
		private static final int DEFAULT_TAG_LENGTH_BITS = 128;
		private static final int IV_LENGTH_BYTES = 12;

		GCM(String padding) {
			super("GCM", padding);
		}

		public static final class NoPadding extends GCM {
			public NoPadding() {
				super("NoPadding");
			}
		}

		/* keymaster's IV on Android: Bouncy Castle's own would be 16 bytes */
		private static GCMParameterSpec generated(SecureRandom random) {
			return new GCMParameterSpec(DEFAULT_TAG_LENGTH_BITS, randomBytes(random, IV_LENGTH_BYTES));
		}

		/* Copyright (C) 2015 The Android Open Source Project: GCM's three
		 * initAlgorithmSpecificParameters */
		@Override
		final AlgorithmParameterSpec parameters(boolean encrypting, SecureRandom random) throws InvalidKeyException {
			if (!encrypting) {
				throw new InvalidKeyException("IV required when decrypting"
				                              + ". Use IvParameterSpec or AlgorithmParameters to provide it.");
			}
			return generated(random);
		}

		@Override
		final AlgorithmParameterSpec parameters(boolean encrypting, AlgorithmParameterSpec params, SecureRandom random)
		    throws InvalidAlgorithmParameterException {
			// IV is used
			if (params == null) {
				if (!encrypting) {
					// IV must be provided by the caller
					throw new InvalidAlgorithmParameterException(
					    "GCMParameterSpec must be provided when decrypting");
				}
				return generated(random);
			}
			if (!(params instanceof GCMParameterSpec)) {
				throw new InvalidAlgorithmParameterException("Only GCMParameterSpec supported");
			}
			GCMParameterSpec spec = (GCMParameterSpec)params;
			byte[] iv = spec.getIV();
			if (iv == null) {
				throw new InvalidAlgorithmParameterException("Null IV in GCMParameterSpec");
			} else if (iv.length != IV_LENGTH_BYTES) {
				throw new InvalidAlgorithmParameterException("Unsupported IV length: "
				                                             + iv.length + " bytes. Only " + IV_LENGTH_BYTES
				                                             + " bytes long IV supported");
			}
			int tagLengthBits = spec.getTLen();
			if ((tagLengthBits < MIN_SUPPORTED_TAG_LENGTH_BITS)
			    || (tagLengthBits > MAX_SUPPORTED_TAG_LENGTH_BITS)
			    || ((tagLengthBits % 8) != 0)) {
				throw new InvalidAlgorithmParameterException(
				    "Unsupported tag length: " + tagLengthBits + " bits"
				    + ". Supported lengths: 96, 104, 112, 120, 128");
			}
			return spec;
		}

		@Override
		final AlgorithmParameterSpec parameters(boolean encrypting, AlgorithmParameters params, SecureRandom random)
		    throws InvalidAlgorithmParameterException {
			if (params == null) {
				if (!encrypting) {
					// IV must be provided by the caller
					throw new InvalidAlgorithmParameterException("IV required when decrypting"
					                                             + ". Use GCMParameterSpec or GCM AlgorithmParameters to provide it.");
				}
				return generated(random);
			}

			if (!"GCM".equalsIgnoreCase(params.getAlgorithm())) {
				throw new InvalidAlgorithmParameterException(
				    "Unsupported AlgorithmParameters algorithm: " + params.getAlgorithm()
				    + ". Supported: GCM");
			}

			GCMParameterSpec spec;
			try {
				spec = params.getParameterSpec(GCMParameterSpec.class);
			} catch (InvalidParameterSpecException e) {
				if (!encrypting) {
					// IV must be provided by the caller
					throw new InvalidAlgorithmParameterException("IV and tag length required when"
					                                                 + " decrypting, but not found in parameters: " + params,
					                                             e);
				}
				return generated(random);
			}
			return parameters(encrypting, spec, random);
		}
	}

	AndroidKeyStoreAuthenticatedAESCipherSpi(String mode, String padding) {
		super("AES/" + mode + "/" + padding);
	}
}
