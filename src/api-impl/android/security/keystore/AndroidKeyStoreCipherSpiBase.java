/*
 * Portions Copyright (C) 2015 The Android Open Source Project, from
 * keystore/java/android/security/keystore/AndroidKeyStoreCipherSpiBase.java,
 * AndroidKeyStoreUnauthenticatedAESCipherSpi.java and AndroidKeyStoreAuthenticatedAESCipherSpi.java
 * at android-security-10.0.0_r75; the rest is ours, MIT.
 */

package android.security.keystore;

import java.nio.ByteBuffer;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.InvalidParameterException;
import java.security.Key;
import java.security.NoSuchAlgorithmException;
import java.security.ProviderException;
import java.security.SecureRandom;
import java.security.spec.AlgorithmParameterSpec;
import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.CipherSpi;
import javax.crypto.IllegalBlockSizeException;
import javax.crypto.NoSuchPaddingException;
import javax.crypto.ShortBufferException;
import javax.crypto.spec.SecretKeySpec;

/**
 * A keystore AES key's cipher: Bouncy Castle's for the same transformation, given the key's
 * bytes, after the parameter checks keymaster makes on Android.
 *
 * @hide
 */
abstract class AndroidKeyStoreCipherSpiBase extends CipherSpi {
	static final int BLOCK_SIZE_BYTES = 16;

	private final String transformation;
	private Cipher bc;

	AndroidKeyStoreCipherSpiBase(String transformation) {
		this.transformation = transformation;
	}

	/* What Bouncy Castle gets for an init without parameters: null leaves the IV to it. */
	abstract AlgorithmParameterSpec parameters(boolean encrypting, SecureRandom random) throws InvalidKeyException;

	abstract AlgorithmParameterSpec parameters(boolean encrypting, AlgorithmParameterSpec params, SecureRandom random)
	    throws InvalidAlgorithmParameterException;

	abstract AlgorithmParameterSpec parameters(boolean encrypting, AlgorithmParameters params, SecureRandom random)
	    throws InvalidAlgorithmParameterException;

	@Override
	protected final void engineInit(int opmode, Key key, SecureRandom random) throws InvalidKeyException {
		AndroidKeyStoreSecretKey keystoreKey = checked(opmode, key);
		try {
			start(opmode, keystoreKey, parameters(encrypting(opmode), random), random);
		} catch (InvalidAlgorithmParameterException e) {
			throw new InvalidKeyException(e);
		}
	}

	@Override
	protected final void engineInit(int opmode, Key key, AlgorithmParameters params, SecureRandom random)
	    throws InvalidKeyException, InvalidAlgorithmParameterException {
		AndroidKeyStoreSecretKey keystoreKey = checked(opmode, key);
		start(opmode, keystoreKey, parameters(encrypting(opmode), params, random), random);
	}

	@Override
	protected final void engineInit(int opmode, Key key, AlgorithmParameterSpec params, SecureRandom random)
	    throws InvalidKeyException, InvalidAlgorithmParameterException {
		AndroidKeyStoreSecretKey keystoreKey = checked(opmode, key);
		start(opmode, keystoreKey, parameters(encrypting(opmode), params, random), random);
	}

	private static boolean encrypting(int opmode) {
		return opmode == Cipher.ENCRYPT_MODE || opmode == Cipher.WRAP_MODE;
	}

	/* Copyright (C) 2015 The Android Open Source Project: init's opmode check, initKey's key checks */
	private AndroidKeyStoreSecretKey checked(int opmode, Key key) throws InvalidKeyException {
		bc = null;
		switch (opmode) {
			case Cipher.ENCRYPT_MODE:
			case Cipher.WRAP_MODE:
			case Cipher.DECRYPT_MODE:
			case Cipher.UNWRAP_MODE:
				break;
			default:
				throw new InvalidParameterException("Unsupported opmode: " + opmode);
		}
		if (!(key instanceof AndroidKeyStoreSecretKey)) {
			throw new InvalidKeyException(
			    "Unsupported key: " + ((key != null) ? key.getClass().getName() : "null"));
		}
		if (!"AES".equalsIgnoreCase(key.getAlgorithm())) {
			throw new InvalidKeyException(
			    "Unsupported key algorithm: " + key.getAlgorithm() + ". Only AES supported");
		}
		return (AndroidKeyStoreSecretKey)key;
	}

	private void start(int opmode, AndroidKeyStoreSecretKey key, AlgorithmParameterSpec params, SecureRandom random)
	    throws InvalidKeyException, InvalidAlgorithmParameterException {
		Cipher cipher;
		try {
			cipher = Cipher.getInstance(transformation, "BC");
		} catch (GeneralSecurityException e) {
			throw new ProviderException("No Bouncy Castle cipher for " + transformation, e);
		}
		SecretKeySpec material = new SecretKeySpec(key.getMaterial(), "AES");
		if (params == null)
			cipher.init(opmode, material, random);
		else
			cipher.init(opmode, material, params, random);
		bc = cipher;
	}

	static byte[] randomBytes(SecureRandom random, int length) {
		byte[] bytes = new byte[length];
		(random != null ? random : new SecureRandom()).nextBytes(bytes);
		return bytes;
	}

	@Override
	protected final byte[] engineUpdate(byte[] input, int inputOffset, int inputLen) {
		return bc.update(input, inputOffset, inputLen);
	}

	@Override
	protected final int engineUpdate(byte[] input, int inputOffset, int inputLen, byte[] output, int outputOffset)
	    throws ShortBufferException {
		return bc.update(input, inputOffset, inputLen, output, outputOffset);
	}

	@Override
	protected final int engineUpdate(ByteBuffer input, ByteBuffer output) throws ShortBufferException {
		return bc.update(input, output);
	}

	@Override
	protected final void engineUpdateAAD(byte[] input, int inputOffset, int inputLen) {
		bc.updateAAD(input, inputOffset, inputLen);
	}

	@Override
	protected final void engineUpdateAAD(ByteBuffer src) {
		bc.updateAAD(src);
	}

	@Override
	protected final byte[] engineDoFinal(byte[] input, int inputOffset, int inputLen)
	    throws IllegalBlockSizeException, BadPaddingException {
		return bc.doFinal(input, inputOffset, inputLen);
	}

	@Override
	protected final int engineDoFinal(byte[] input, int inputOffset, int inputLen, byte[] output, int outputOffset)
	    throws ShortBufferException, IllegalBlockSizeException, BadPaddingException {
		return bc.doFinal(input, inputOffset, inputLen, output, outputOffset);
	}

	@Override
	protected final int engineDoFinal(ByteBuffer input, ByteBuffer output)
	    throws ShortBufferException, IllegalBlockSizeException, BadPaddingException {
		return bc.doFinal(input, output);
	}

	@Override
	protected final byte[] engineWrap(Key key) throws IllegalBlockSizeException, InvalidKeyException {
		return bc.wrap(key);
	}

	@Override
	protected final Key engineUnwrap(byte[] wrappedKey, String wrappedKeyAlgorithm, int wrappedKeyType)
	    throws InvalidKeyException, NoSuchAlgorithmException {
		return bc.unwrap(wrappedKey, wrappedKeyAlgorithm, wrappedKeyType);
	}

	@Override
	protected final int engineGetBlockSize() {
		return BLOCK_SIZE_BYTES;
	}

	@Override
	protected final int engineGetOutputSize(int inputLen) {
		return bc.getOutputSize(inputLen);
	}

	@Override
	protected final byte[] engineGetIV() {
		return bc != null ? bc.getIV() : null;
	}

	@Override
	protected final AlgorithmParameters engineGetParameters() {
		return bc != null ? bc.getParameters() : null;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	@Override
	protected final void engineSetMode(String mode) throws NoSuchAlgorithmException {
		// This should never be invoked because all algorithms registered with the AndroidKeyStore
		// provide explicitly specify block mode.
		throw new UnsupportedOperationException();
	}

	@Override
	protected final void engineSetPadding(String arg0) throws NoSuchPaddingException {
		// This should never be invoked because all algorithms registered with the AndroidKeyStore
		// provide explicitly specify padding mode.
		throw new UnsupportedOperationException();
	}

	@Override
	protected final int engineGetKeySize(Key key) throws InvalidKeyException {
		throw new UnsupportedOperationException();
	}
}
