// SPDX-License-Identifier: MIT
package android.atl;

import java.security.KeyStoreException;

/** The keystore's storage, the system slot's: opaque blobs per package and alias. Any thread. */
public final class ATLKeystore {
	private ATLKeystore() {}

	public static final class Entry {
		public final byte[] blob;
		/** ms since the epoch; -1 when the host doesn't know it */
		public final long createdMs;

		Entry(byte[] blob, long createdMs) {
			this.blob = blob;
			this.createdMs = createdMs;
		}
	}

	/** Stores blob under alias in place of what alias held, created now. */
	public static native void put(String pkg, String alias, byte[] blob) throws KeyStoreException;
	/** null when alias holds nothing */
	public static native Entry get(String pkg, String alias) throws KeyStoreException;
	public static native void delete(String pkg, String alias) throws KeyStoreException;
	public static native String[] aliases(String pkg) throws KeyStoreException;
	public static native void clear(String pkg) throws KeyStoreException;
}
