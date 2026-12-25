/*
 * Portions Copyright (C) 2015 The Android Open Source Project, from
 * keystore/java/android/security/keystore/AndroidKeyStoreHmacSpi.java at
 * android-security-10.0.0_r75; the rest is ours, MIT.
 */

package android.security.keystore;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.Key;
import java.security.ProviderException;
import java.security.spec.AlgorithmParameterSpec;
import javax.crypto.Mac;
import javax.crypto.MacSpi;
import javax.crypto.spec.SecretKeySpec;

/**
 * {@link MacSpi} which provides HMAC implementations backed by Android KeyStore: Bouncy Castle's
 * HMAC over the key's bytes.
 *
 * @hide
 */
public abstract class AndroidKeyStoreHmacSpi extends MacSpi {

	public static class HmacSHA1 extends AndroidKeyStoreHmacSpi {
		public HmacSHA1() {
			super("HmacSHA1", 160);
		}
	}

	public static class HmacSHA224 extends AndroidKeyStoreHmacSpi {
		public HmacSHA224() {
			super("HmacSHA224", 224);
		}
	}

	public static class HmacSHA256 extends AndroidKeyStoreHmacSpi {
		public HmacSHA256() {
			super("HmacSHA256", 256);
		}
	}

	public static class HmacSHA384 extends AndroidKeyStoreHmacSpi {
		public HmacSHA384() {
			super("HmacSHA384", 384);
		}
	}

	public static class HmacSHA512 extends AndroidKeyStoreHmacSpi {
		public HmacSHA512() {
			super("HmacSHA512", 512);
		}
	}

	private final String algorithm;
	private final int macSizeBits;
	private Mac bc;

	protected AndroidKeyStoreHmacSpi(String algorithm, int macSizeBits) {
		this.algorithm = algorithm;
		this.macSizeBits = macSizeBits;
	}

	@Override
	protected int engineGetMacLength() {
		return (macSizeBits + 7) / 8;
	}

	@Override
	protected void engineInit(Key key, AlgorithmParameterSpec params) throws InvalidKeyException,
	                                                                         InvalidAlgorithmParameterException {
		bc = null;
		/* Copyright (C) 2015 The Android Open Source Project: init's checks */
		if (key == null) {
			throw new InvalidKeyException("key == null");
		} else if (!(key instanceof AndroidKeyStoreSecretKey)) {
			throw new InvalidKeyException(
			    "Only Android KeyStore secret keys supported. Key: " + key);
		}
		// keymaster's begin refuses another algorithm's or digest's key, which AOSP throws as this
		if (!algorithm.equalsIgnoreCase(key.getAlgorithm())) {
			throw new InvalidKeyException("Keystore operation failed");
		}
		if (params != null) {
			throw new InvalidAlgorithmParameterException(
			    "Unsupported algorithm parameters: " + params);
		}

		Mac mac;
		try {
			mac = Mac.getInstance(algorithm, "BC");
		} catch (GeneralSecurityException e) {
			throw new ProviderException("No Bouncy Castle MAC for " + algorithm, e);
		}
		mac.init(new SecretKeySpec(((AndroidKeyStoreSecretKey)key).getMaterial(), algorithm));
		bc = mac;
	}

	@Override
	protected void engineReset() {
		if (bc != null)
			bc.reset();
	}

	@Override
	protected void engineUpdate(byte input) {
		bc.update(input);
	}

	@Override
	protected void engineUpdate(byte[] input, int offset, int len) {
		bc.update(input, offset, len);
	}

	@Override
	protected void engineUpdate(ByteBuffer input) {
		bc.update(input);
	}

	@Override
	protected byte[] engineDoFinal() {
		return bc.doFinal();
	}
}
