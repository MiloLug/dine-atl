// SPDX-License-Identifier: MIT
package android.atl;

import android.os.Parcel;

/**
 * A Parcel read from a GVariant tuple; past its end, or at a value of another type, reads give 0 and
 * null. intents.c makes it, valid for the call it is made for.
 */
public class GVariantIterParcel extends Parcel {
	private final long iter;

	/** iter: a GVariantIter the caller owns. */
	public GVariantIterParcel(long iter) {
		this.iter = iter;
	}

	protected static native int native_readInt(long iter);
	protected static native String native_readString(long iter);
	protected static native byte native_readByte(long iter);

	@Override
	public void writeInt(int value) {
		throw new UnsupportedOperationException("a GVariantIter can't be written");
	}

	@Override
	public void writeString(String value) {
		throw new UnsupportedOperationException("a GVariantIter can't be written");
	}

	@Override
	public void writeByte(byte value) {
		throw new UnsupportedOperationException("a GVariantIter can't be written");
	}

	@Override
	public int readInt() {
		return native_readInt(iter);
	}

	@Override
	public String readString() {
		return native_readString(iter);
	}

	@Override
	public byte readByte() {
		return native_readByte(iter);
	}
}
