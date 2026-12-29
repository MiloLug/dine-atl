// SPDX-License-Identifier: MIT
package dev.dine.accounts;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/* The keystore section: keys the system slot keeps for this app, used through the JCA as apps do.
 * It deletes its keys first, as the host's store outlives a run, and leaves the by-hand key alone. */
class Keystore {
	static final String STORE = "AndroidKeyStore";
	private static final String AES = "dine-aes";
	private static final String HMAC = "dine-hmac";
	private static final byte[] PLAIN = "dine secret".getBytes(StandardCharsets.UTF_8);

	private final Runnable next;

	Keystore(Runnable next) {
		this.next = next;
	}

	private static void log(String line) {
		MainActivity.log("keystore " + line);
	}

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

	void run() {
		try {
			steps();
		} catch (Exception e) {
			log("failed " + e);
		}
		next.run();
	}

	private void steps() throws Exception {
		KeyStore store = load();
		store.deleteEntry(AES);
		store.deleteEntry(HMAC);
		log("cleared contains " + store.containsAlias(AES) + " " + store.containsAlias(HMAC));

		SecretKey key = generateAes(AES);
		log("aes-key " + key.getAlgorithm() + " encoded " + key.getEncoded());
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.ENCRYPT_MODE, key);
		byte[] iv = cipher.getIV();
		byte[] sealed = cipher.doFinal(PLAIN);
		log("aes-encrypt " + cipher.getProvider().getName() + " iv " + iv.length);
		Cipher open = Cipher.getInstance("AES/GCM/NoPadding");
		open.init(Cipher.DECRYPT_MODE, (SecretKey)store.getKey(AES, null), new GCMParameterSpec(128, iv));
		log("aes-decrypt " + new String(open.doFinal(sealed), StandardCharsets.UTF_8));

		KeyGenerator hmacGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, STORE);
		hmacGenerator.init(new KeyGenParameterSpec.Builder(HMAC, KeyProperties.PURPOSE_SIGN).build());
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(hmacGenerator.generateKey());
		byte[] tag = mac.doFinal(PLAIN);
		Mac again = Mac.getInstance("HmacSHA256");
		again.init((SecretKey)store.getKey(HMAC, null));
		log("hmac " + mac.getProvider().getName() + " tag " + tag.length + " same " + Arrays.equals(tag, again.doFinal(PLAIN)));

		List<String> aliases = Collections.list(store.aliases());
		log("aliases " + aliases.contains(AES) + " " + aliases.contains(HMAC) + " size " + (store.size() == aliases.size()));
		log("contains " + store.containsAlias(AES) + " " + store.containsAlias("dine-none"));
		Date created = store.getCreationDate(AES);
		log("created recent " + (created != null && Math.abs(created.getTime() - System.currentTimeMillis()) < 60_000));
		int size = store.size();
		store.deleteEntry(HMAC);
		log("deleted contains " + store.containsAlias(HMAC) + " key " + store.getKey(HMAC, null) + " size " + (size - store.size()));

		Cipher plain = Cipher.getInstance("AES/GCM/NoPadding");
		plain.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(new byte[16], "AES"));
		log("plain-key " + plain.getProvider().getName());
	}
}
