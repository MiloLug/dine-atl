// SPDX-License-Identifier: MIT
package android.atl;

import android.os.Parcel;

/** A Parcel written into a GVariant tuple. intents.c makes it, valid for the call it is made for. */
public class GVariantBuilderParcel extends Parcel {
	private final long builder;

	/** builder: a GVariantBuilder the caller owns. */
	public GVariantBuilderParcel(long builder) {
		this.builder = builder;
	}

	protected static native void native_writeInt(long builder, int value);
	protected static native void native_writeString(long builder, String value);
	protected static native void native_writeByte(long builder, byte value);

	@Override
	public void writeInt(int value) {
		native_writeInt(builder, value);
	}

	@Override
	public void writeString(String value) {
		native_writeString(builder, value);
	}

	@Override
	public void writeByte(byte value) {
		native_writeByte(builder, value);
	}

	@Override
	public int readInt() {
		throw new UnsupportedOperationException("a GVariantBuilder can't be read");
	}

	@Override
	public String readString() {
		throw new UnsupportedOperationException("a GVariantBuilder can't be read");
	}

	@Override
	public byte readByte() {
		throw new UnsupportedOperationException("a GVariantBuilder can't be read");
	}
}
