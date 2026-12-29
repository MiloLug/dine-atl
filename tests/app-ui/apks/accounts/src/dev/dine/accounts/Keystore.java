// SPDX-License-Identifier: MIT
package dev.dine.accounts;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.security.KeyStore;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/* AES keys in AndroidKeyStore, the host's own store. */
class Keystore {
	static final String STORE = "AndroidKeyStore";
	static KeyStore load() throws Exception {
		KeyStore store = KeyStore.getInstance(STORE);
		store.load(null);
		return store;
	}

	static SecretKey generateAes(String alias) throws Exception {
		KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
		generator.init(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
		                   .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
		                   .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
		                   .setKeySize(256)
		                   .build());
		return generator.generateKey();
	}
}
