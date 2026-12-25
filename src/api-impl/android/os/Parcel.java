/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/os/Parcel.java at android-security-10.0.0_r75,
 * Apache License 2.0; see licensing/AOSP.md.
 */
package android.os;

import android.atl.ATLLoadedApp;
import android.system.ErrnoException;
import android.system.Os;
import android.util.ArrayMap;
import android.util.Log;
import android.util.Size;
import android.util.SizeF;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.Serializable;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/*
 * Bytes are big-endian and unaligned: the layout of PackageCodec's stored rows. Composites use only
 * the six overridable primitives, forward only, so the GVariant parcels can carry a Parcelable.
 */
public class Parcel {
	private static final String TAG = "Parcel";

	/** The stored layout's 2-byte length: FFFF is null, so a string has at most FFFE bytes. */
	private static final int MAX_STRING_BYTES = 0xFFFE;

	// Stored rows hold 0, 3, 5, 7 and 8; the others are AOSP's VAL_* plus 10.
	private static final int VAL_NULL = 0;
	private static final int VAL_INTEGER = 3;
	private static final int VAL_FLOAT = 5;
	private static final int VAL_BOOLEAN = 7;
	private static final int VAL_STRING = 8;
	private static final int VAL_MAP = 12;
	private static final int VAL_BUNDLE = 13;
	private static final int VAL_PARCELABLE = 14;
	private static final int VAL_SHORT = 15;
	private static final int VAL_LONG = 16;
	private static final int VAL_DOUBLE = 18;
	private static final int VAL_CHARSEQUENCE = 20;
	private static final int VAL_LIST = 21;
	private static final int VAL_SPARSEARRAY = 22;
	private static final int VAL_BYTEARRAY = 23;
	private static final int VAL_STRINGARRAY = 24;
	private static final int VAL_IBINDER = 25;
	private static final int VAL_PARCELABLEARRAY = 26;
	private static final int VAL_OBJECTARRAY = 27;
	private static final int VAL_INTARRAY = 28;
	private static final int VAL_LONGARRAY = 29;
	private static final int VAL_BYTE = 30;
	private static final int VAL_SERIALIZABLE = 31;
	private static final int VAL_SPARSEBOOLEANARRAY = 32;
	private static final int VAL_BOOLEANARRAY = 33;
	private static final int VAL_CHARSEQUENCEARRAY = 34;
	private static final int VAL_PERSISTABLEBUNDLE = 35;
	private static final int VAL_SIZE = 36;
	private static final int VAL_SIZEF = 37;
	private static final int VAL_DOUBLEARRAY = 38;

	/* Copyright (C) 2006 The Android Open Source Project: the exception codes */
	private static final int EX_SECURITY = -1;
	private static final int EX_BAD_PARCELABLE = -2;
	private static final int EX_ILLEGAL_ARGUMENT = -3;
	private static final int EX_NULL_POINTER = -4;
	private static final int EX_ILLEGAL_STATE = -5;
	private static final int EX_UNSUPPORTED_OPERATION = -7;
	private static final int EX_HAS_REPLY_HEADER = -128;

	private static final byte[] NO_BYTES = new byte[0];
	private static final int POOL_SIZE = 6;
	private static final Parcel[] sPool = new Parcel[POOL_SIZE];

	private byte[] mData = NO_BYTES;
	private int mDataSize;
	private int mDataPos;
	/** IBinder or an owned dup'd FileDescriptor, each with the position of its index in the stream. */
	private ArrayList<Object> mObjects;
	private int[] mObjectPositions;

	public final static Parcelable.Creator<String> STRING_CREATOR = new Parcelable.Creator<String>() {
		public String createFromParcel(Parcel source) {
			return source.readString();
		}

		public String[] newArray(int size) {
			return new String[size];
		}
	};

	/** The GVariant parcels' constructor; others use {@link #obtain}. */
	protected Parcel() {}

	public static Parcel obtain() {
		synchronized (sPool) {
			for (int i = 0; i < POOL_SIZE; i++) {
				Parcel p = sPool[i];
				if (p != null) {
					sPool[i] = null;
					return p;
				}
			}
		}
		return new Parcel();
	}

	public final void recycle() {
		freeData();
		if (getClass() != Parcel.class)
			return;
		synchronized (sPool) {
			for (int i = 0; i < POOL_SIZE; i++) {
				if (sPool[i] == null) {
					sPool[i] = this;
					return;
				}
			}
		}
	}

	private void freeData() {
		releaseObjects();
		mData = NO_BYTES;
		mDataSize = 0;
		mDataPos = 0;
	}

	// a Parcel dropped without recycle() still closes its file descriptors, as AOSP's
	@Override
	protected void finalize() throws Throwable {
		try {
			releaseObjects();
		} finally {
			super.finalize();
		}
	}

	private void releaseObjects() {
		if (mObjects == null)
			return;
		for (Object o : mObjects) {
			if (o instanceof FileDescriptor) {
				try {
					Os.close((FileDescriptor)o);
				} catch (ErrnoException e) {
					Log.w(TAG, "closing a parcelled file descriptor", e);
				}
			}
		}
		mObjects = null;
		mObjectPositions = null;
	}

	public final int dataSize() {
		return mDataSize;
	}

	public final int dataAvail() {
		return Math.max(0, mDataSize - mDataPos);
	}

	public final int dataPosition() {
		return mDataPos;
	}

	public final int dataCapacity() {
		return mData.length;
	}

	public final void setDataSize(int size) {
		if (size < 0)
			throw new IllegalArgumentException("size " + size);
		if (size > mData.length)
			mData = Arrays.copyOf(mData, size);
		else if (size < mDataSize)
			Arrays.fill(mData, size, mDataSize, (byte)0);
		mDataSize = size;
		if (mDataPos > size)
			mDataPos = size;
	}

	public final void setDataPosition(int pos) {
		if (pos < 0)
			throw new IllegalArgumentException("position " + pos);
		mDataPos = pos;
	}

	public final void setDataCapacity(int size) {
		if (size > mData.length)
			mData = Arrays.copyOf(mData, size);
	}

	/** The written bytes; a Parcel holding binders or file descriptors can't be marshalled. */
	public final byte[] marshall() {
		if (mObjects != null && !mObjects.isEmpty())
			throw new RuntimeException("Tried to marshall a Parcel that contained Binder objects.");
		return Arrays.copyOf(mData, mDataSize);
	}

	/** Leaves the position at 0, unlike AOSP's (at the end): PackageCodec reads right after it. */
	public final void unmarshall(byte[] data, int offset, int length) {
		checkRange(data.length, offset, length);
		releaseObjects();
		mData = Arrays.copyOfRange(data, offset, offset + length);
		mDataSize = length;
		mDataPos = 0;
	}

	public final void appendFrom(Parcel parcel, int offset, int length) {
		if (offset < 0 || length < 0 || offset > parcel.mDataSize - length)
			throw new IllegalArgumentException("offset " + offset + " length " + length + " of " + parcel.mDataSize);
		int start = mDataPos;
		ensureCapacity(length);
		System.arraycopy(parcel.mData, offset, mData, start, length);
		advance(length);
		if (parcel.mObjects == null)
			return;
		for (int i = 0; i < parcel.mObjects.size(); i++) {
			int at = parcel.mObjectPositions[i];
			if (at < offset || at > offset + length - 4)
				continue;
			Object o = parcel.mObjects.get(i);
			if (o instanceof FileDescriptor)
				o = dupOrThrow((FileDescriptor)o);
			int newAt = start + (at - offset);
			putIntAt(newAt, addObject(o, newAt));
		}
	}

	public final boolean hasFileDescriptors() {
		if (mObjects != null) {
			for (Object o : mObjects) {
				if (o instanceof FileDescriptor)
					return true;
			}
		}
		return false;
	}

	public final void writeInterfaceToken(String interfaceName) {
		writeString(interfaceName);
	}

	public final void enforceInterface(String interfaceName) {
		String token = readString();
		if (interfaceName == null ? token != null : !interfaceName.equals(token))
			throw new SecurityException("Binder invocation to an incorrect interface");
	}

	// The six primitives: the only ones the GVariant parcels override.

	public void writeByte(byte val) {
		ensureCapacity(1);
		mData[mDataPos] = val;
		advance(1);
	}

	public void writeInt(int val) {
		ensureCapacity(4);
		putIntAt(mDataPos, val);
		advance(4);
	}

	/** Modified UTF-8 after a 2-byte length; null is FFFF. Over 65534 bytes throws (:=general-todo::ATL-314=:). */
	public void writeString(String val) {
		if (val == null) {
			ensureCapacity(2);
			mData[mDataPos] = (byte)0xff;
			mData[mDataPos + 1] = (byte)0xff;
			advance(2);
			return;
		}
		int len = val.length();
		int n = 0;
		for (int i = 0; i < len; i++) {
			char c = val.charAt(i);
			n += (c != 0 && c < 0x80) ? 1 : (c < 0x800) ? 2 : 3;
		}
		if (n > MAX_STRING_BYTES)
			throw new IllegalArgumentException("a string of " + n + " encoded bytes doesn't fit a Parcel; the most is " + MAX_STRING_BYTES);
		ensureCapacity(2 + n);
		byte[] d = mData;
		int p = mDataPos;
		d[p++] = (byte)(n >> 8);
		d[p++] = (byte)n;
		for (int i = 0; i < len; i++) {
			char c = val.charAt(i);
			if (c != 0 && c < 0x80) {
				d[p++] = (byte)c;
			} else if (c < 0x800) {
				d[p++] = (byte)(0xc0 | (c >> 6));
				d[p++] = (byte)(0x80 | (c & 0x3f));
			} else {
				d[p++] = (byte)(0xe0 | (c >> 12));
				d[p++] = (byte)(0x80 | ((c >> 6) & 0x3f));
				d[p++] = (byte)(0x80 | (c & 0x3f));
			}
		}
		advance(2 + n);
	}

	/** Past the end: 0, as AOSP. */
	public byte readByte() {
		if (mDataPos >= mDataSize)
			return 0;
		return mData[mDataPos++];
	}

	/** Past the end: 0, as AOSP. */
	public int readInt() {
		if (mDataPos > mDataSize - 4)
			return 0;
		int p = mDataPos;
		mDataPos += 4;
		return (mData[p] << 24) | ((mData[p + 1] & 0xff) << 16) | ((mData[p + 2] & 0xff) << 8) | (mData[p + 3] & 0xff);
	}

	/** Past the end: null, as AOSP. */
	public String readString() {
		if (mDataPos > mDataSize - 2)
			return null;
		int p = mDataPos;
		int n = ((mData[p] & 0xff) << 8) | (mData[p + 1] & 0xff);
		if (n == 0xffff) {
			mDataPos += 2;
			return null;
		}
		p += 2;
		if (p > mDataSize - n) {
			mDataPos = mDataSize;
			return null;
		}
		int end = p + n;
		mDataPos = end;
		byte[] d = mData;
		char[] out = new char[n];
		int c = 0;
		while (p < end) {
			int b = d[p++] & 0xff;
			if (b < 0x80) {
				out[c++] = (char)b;
			} else if ((b & 0xe0) == 0xc0 && p < end) {
				out[c++] = (char)(((b & 0x1f) << 6) | (d[p++] & 0x3f));
			} else if ((b & 0xf0) == 0xe0 && p < end - 1) {
				out[c++] = (char)(((b & 0x0f) << 12) | ((d[p] & 0x3f) << 6) | (d[p + 1] & 0x3f));
				p += 2;
			} else {
				out[c++] = '\ufffd';
			}
		}
		return new String(out, 0, c);
	}


	public final void writeLong(long val) {
		writeInt((int)(val >> 32));
		writeInt((int)val);
	}

	public final void writeFloat(float val) {
		writeInt(Float.floatToIntBits(val));
	}

	public final void writeDouble(double val) {
		writeLong(Double.doubleToLongBits(val));
	}

	public final void writeBoolean(boolean val) {
		writeInt(val ? 1 : 0);
	}

	public final long readLong() {
		long hi = readInt();
		return (hi << 32) | (readInt() & 0xffffffffL);
	}

	public final float readFloat() {
		return Float.intBitsToFloat(readInt());
	}

	public final double readDouble() {
		return Double.longBitsToDouble(readLong());
	}

	public final boolean readBoolean() {
		return readInt() != 0;
	}

	public final void writeStrongBinder(IBinder val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(addObject(val, mDataPos));
	}

	public final void writeStrongInterface(IInterface val) {
		writeStrongBinder(val == null ? null : val.asBinder());
	}

	public final IBinder readStrongBinder() {
		Object o = objectAt(readInt());
		return o instanceof IBinder ? (IBinder)o : null;
	}

	/** Writes a dup of the descriptor, which this Parcel owns until it is recycled. */
	public final void writeFileDescriptor(FileDescriptor val) {
		int at = mDataPos;
		writeInt(addObject(dupOrThrow(val), at));
	}

	/** A new dup each read, as AOSP's; null when there is none or the dup fails. */
	public final ParcelFileDescriptor readFileDescriptor() {
		Object o = objectAt(readInt());
		if (!(o instanceof FileDescriptor))
			return null;
		try {
			return new ParcelFileDescriptor(Os.dup((FileDescriptor)o));
		} catch (ErrnoException e) {
			Log.w(TAG, "readFileDescriptor", e);
			return null;
		}
	}

	public final void writeByteArray(byte[] b) {
		writeByteArray(b, 0, (b != null) ? b.length : 0);
	}

	public final void writeByteArray(byte[] b, int offset, int len) {
		if (b == null) {
			writeInt(-1);
			return;
		}
		checkRange(b.length, offset, len);
		writeInt(len);
		if (getClass() == Parcel.class) {
			ensureCapacity(len);
			System.arraycopy(b, offset, mData, mDataPos, len);
			advance(len);
		} else {
			for (int i = 0; i < len; i++)
				writeByte(b[offset + i]);
		}
	}

	public final byte[] createByteArray() {
		int n = readInt();
		if (n < 0 || !fits(n, 1))
			return null;
		byte[] b = new byte[n];
		readBytes(b);
		return b;
	}

	public final void readByteArray(byte[] val) {
		int n = readInt();
		if (val == null ? n > 0 : n != val.length)
			throw new RuntimeException("bad array lengths");
		if (val != null)
			readBytes(val);
	}

	private void readBytes(byte[] b) {
		if (getClass() == Parcel.class) {
			int n = Math.min(b.length, dataAvail());
			System.arraycopy(mData, mDataPos, b, 0, n);
			mDataPos += n;
		} else {
			for (int i = 0; i < b.length; i++)
				b[i] = readByte();
		}
	}

	public final void writeBooleanArray(boolean[] val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.length);
		for (boolean v : val)
			writeInt(v ? 1 : 0);
	}

	public final boolean[] createBooleanArray() {
		int n = readInt();
		if (n < 0 || !fits(n, 4))
			return null;
		boolean[] val = new boolean[n];
		for (int i = 0; i < n; i++)
			val[i] = readInt() != 0;
		return val;
	}

	public final void readBooleanArray(boolean[] val) {
		checkLength(val.length);
		for (int i = 0; i < val.length; i++)
			val[i] = readInt() != 0;
	}

	public final void writeCharArray(char[] val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.length);
		for (char v : val)
			writeInt(v);
	}

	public final char[] createCharArray() {
		int n = readInt();
		if (n < 0 || !fits(n, 4))
			return null;
		char[] val = new char[n];
		for (int i = 0; i < n; i++)
			val[i] = (char)readInt();
		return val;
	}

	public final void readCharArray(char[] val) {
		checkLength(val.length);
		for (int i = 0; i < val.length; i++)
			val[i] = (char)readInt();
	}

	public final void writeIntArray(int[] val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.length);
		for (int v : val)
			writeInt(v);
	}

	public final int[] createIntArray() {
		int n = readInt();
		if (n < 0 || !fits(n, 4))
			return null;
		int[] val = new int[n];
		for (int i = 0; i < n; i++)
			val[i] = readInt();
		return val;
	}

	public final void readIntArray(int[] val) {
		checkLength(val.length);
		for (int i = 0; i < val.length; i++)
			val[i] = readInt();
	}

	public final void writeLongArray(long[] val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.length);
		for (long v : val)
			writeLong(v);
	}

	public final long[] createLongArray() {
		int n = readInt();
		if (n < 0 || !fits(n, 8))
			return null;
		long[] val = new long[n];
		for (int i = 0; i < n; i++)
			val[i] = readLong();
		return val;
	}

	public final void readLongArray(long[] val) {
		checkLength(val.length);
		for (int i = 0; i < val.length; i++)
			val[i] = readLong();
	}

	public final void writeFloatArray(float[] val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.length);
		for (float v : val)
			writeFloat(v);
	}

	public final float[] createFloatArray() {
		int n = readInt();
		if (n < 0 || !fits(n, 4))
			return null;
		float[] val = new float[n];
		for (int i = 0; i < n; i++)
			val[i] = readFloat();
		return val;
	}

	public final void readFloatArray(float[] val) {
		checkLength(val.length);
		for (int i = 0; i < val.length; i++)
			val[i] = readFloat();
	}

	public final void writeDoubleArray(double[] val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.length);
		for (double v : val)
			writeDouble(v);
	}

	public final double[] createDoubleArray() {
		int n = readInt();
		if (n < 0 || !fits(n, 8))
			return null;
		double[] val = new double[n];
		for (int i = 0; i < n; i++)
			val[i] = readDouble();
		return val;
	}

	public final void readDoubleArray(double[] val) {
		checkLength(val.length);
		for (int i = 0; i < val.length; i++)
			val[i] = readDouble();
	}

	public final void writeStringArray(String[] val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.length);
		for (String v : val)
			writeString(v);
	}

	public final String[] createStringArray() {
		int n = readInt();
		if (n < 0 || !fits(n, 2))
			return null;
		String[] val = new String[n];
		for (int i = 0; i < n; i++)
			val[i] = readString();
		return val;
	}

	public final String[] readStringArray() {
		return createStringArray();
	}

	public final void readStringArray(String[] val) {
		checkLength(val.length);
		for (int i = 0; i < val.length; i++)
			val[i] = readString();
	}

	public final void writeBinderArray(IBinder[] val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.length);
		for (IBinder v : val)
			writeStrongBinder(v);
	}

	public final IBinder[] createBinderArray() {
		int n = readInt();
		if (n < 0 || !fits(n, 4))
			return null;
		IBinder[] val = new IBinder[n];
		for (int i = 0; i < n; i++)
			val[i] = readStrongBinder();
		return val;
	}

	public final void readBinderArray(IBinder[] val) {
		checkLength(val.length);
		for (int i = 0; i < val.length; i++)
			val[i] = readStrongBinder();
	}

	private void writeCharSequenceArray(CharSequence[] val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.length);
		for (CharSequence v : val)
			writeString(v == null ? null : v.toString());
	}

	private CharSequence[] readCharSequenceArray() {
		int n = readInt();
		if (n < 0 || !fits(n, 2))
			return null;
		CharSequence[] val = new CharSequence[n];
		for (int i = 0; i < n; i++)
			val[i] = readString();
		return val;
	}

	public final void writeStringList(List<String> val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.size());
		for (String v : val)
			writeString(v);
	}

	public final ArrayList<String> createStringArrayList() {
		int n = readInt();
		if (n < 0 || !fits(n, 2))
			return null;
		ArrayList<String> l = new ArrayList<>(n);
		for (int i = 0; i < n; i++)
			l.add(readString());
		return l;
	}

	/** Empties {@code list}, then adds what was written. */
	public final void readStringList(List<String> list) {
		list.clear();
		int n = readInt();
		for (int i = 0; i < n; i++)
			list.add(readString());
	}

	public final void writeBinderList(List<IBinder> val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.size());
		for (IBinder v : val)
			writeStrongBinder(v);
	}

	public final ArrayList<IBinder> createBinderArrayList() {
		int n = readInt();
		if (n < 0 || !fits(n, 4))
			return null;
		ArrayList<IBinder> l = new ArrayList<>(n);
		for (int i = 0; i < n; i++)
			l.add(readStrongBinder());
		return l;
	}

	public final void readBinderList(List<IBinder> list) {
		list.clear();
		int n = readInt();
		for (int i = 0; i < n; i++)
			list.add(readStrongBinder());
	}

	public final <T extends Parcelable> void writeTypedList(List<T> val) {
		writeTypedList(val, 0);
	}

	public <T extends Parcelable> void writeTypedList(List<T> val, int parcelableFlags) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.size());
		for (T item : val)
			writeTypedObject(item, parcelableFlags);
	}

	public final <T> ArrayList<T> createTypedArrayList(Parcelable.Creator<T> c) {
		int n = readInt();
		if (n < 0 || !fits(n, 4))
			return null;
		ArrayList<T> l = new ArrayList<>(n);
		for (int i = 0; i < n; i++)
			l.add(readTypedObject(c));
		return l;
	}

	public final <T> void readTypedList(List<T> list, Parcelable.Creator<T> c) {
		list.clear();
		int n = readInt();
		for (int i = 0; i < n; i++)
			list.add(readTypedObject(c));
	}

	public final <T extends Parcelable> void writeTypedObject(T val, int parcelableFlags) {
		if (val == null) {
			writeInt(0);
		} else {
			writeInt(1);
			val.writeToParcel(this, parcelableFlags);
		}
	}

	public final <T> T readTypedObject(Parcelable.Creator<T> c) {
		return readInt() != 0 ? c.createFromParcel(this) : null;
	}

	public final <T extends Parcelable> void writeTypedArray(T[] val, int parcelableFlags) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.length);
		for (T item : val)
			writeTypedObject(item, parcelableFlags);
	}

	public final <T> T[] createTypedArray(Parcelable.Creator<T> c) {
		int n = readInt();
		if (n < 0 || !fits(n, 4))
			return null;
		T[] l = c.newArray(n);
		for (int i = 0; i < n; i++)
			l[i] = readTypedObject(c);
		return l;
	}

	public final <T> void readTypedArray(T[] val, Parcelable.Creator<T> c) {
		checkLength(val.length);
		for (int i = 0; i < val.length; i++)
			val[i] = readTypedObject(c);
	}

	/** @deprecated use {@link #createTypedArray} */
	@Deprecated
	public final <T> T[] readTypedArray(Parcelable.Creator<T> c) {
		return createTypedArray(c);
	}

	public final <T extends Parcelable> void writeParcelableList(List<T> val, int flags) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.size());
		for (T item : val)
			writeParcelable(item, flags);
	}

	@SuppressWarnings("unchecked")
	public final <T extends Parcelable> List<T> readParcelableList(List<T> list, ClassLoader cl) {
		list.clear();
		int n = readInt();
		for (int i = 0; i < n; i++)
			list.add((T)readParcelable(cl));
		return list;
	}

	public final <T extends Parcelable> void writeParcelableArray(T[] value, int parcelableFlags) {
		if (value == null) {
			writeInt(-1);
			return;
		}
		writeInt(value.length);
		for (T item : value)
			writeParcelable(item, parcelableFlags);
	}

	public final Parcelable[] readParcelableArray(ClassLoader loader) {
		int n = readInt();
		if (n < 0 || !fits(n, 2))
			return null;
		Parcelable[] p = new Parcelable[n];
		for (int i = 0; i < n; i++)
			p[i] = readParcelable(loader);
		return p;
	}

	/** The class name through writeString, then the object's own writeToParcel. */
	public final void writeParcelable(Parcelable p, int parcelableFlags) {
		if (p == null) {
			writeString(null);
			return;
		}
		writeString(p.getClass().getName());
		p.writeToParcel(this, parcelableFlags);
	}

	/**
	 * A null loader means the calling thread's app's, else Parcel's own. A missing class or CREATOR
	 * throws {@link BadParcelableException}, as AOSP.
	 */
	@SuppressWarnings("unchecked")
	public final <T extends Parcelable> T readParcelable(ClassLoader loader) {
		String name = readString();
		if (name == null)
			return null;
		if (loader == null)
			loader = defaultLoader();
		Parcelable.Creator<?> creator = creatorOf(name, loader);
		if (creator instanceof Parcelable.ClassLoaderCreator)
			return (T)createWithLoader(creator, loader);
		return (T)creator.createFromParcel(this);
	}

	/* Copyright (C) 2006 The Android Open Source Project: the checks and messages of readParcelableCreator */
	private static Parcelable.Creator<?> creatorOf(String name, ClassLoader loader) {
		try {
			Class<?> cls = Class.forName(name, false, loader);
			if (!Parcelable.class.isAssignableFrom(cls))
				throw new BadParcelableException("Parcelable protocol requires subclassing from Parcelable on class " + name);
			Field f = cls.getField("CREATOR");
			if ((f.getModifiers() & Modifier.STATIC) == 0)
				throw new BadParcelableException("Parcelable protocol requires the CREATOR object to be static on class " + name);
			if (!Parcelable.Creator.class.isAssignableFrom(f.getType()))
				throw new BadParcelableException("Parcelable protocol requires a Parcelable.Creator object called CREATOR on class " + name);
			Parcelable.Creator<?> creator = (Parcelable.Creator<?>)f.get(null);
			if (creator == null)
				throw new BadParcelableException("Parcelable protocol requires a non-null Parcelable.Creator object called CREATOR on class " + name);
			return creator;
		} catch (IllegalAccessException e) {
			Log.e(TAG, "Illegal access when unmarshalling: " + name, e);
			throw new BadParcelableException("IllegalAccessException when unmarshalling: " + name);
		} catch (ClassNotFoundException e) {
			Log.e(TAG, "Class not found when unmarshalling: " + name, e);
			throw new BadParcelableException("ClassNotFoundException when unmarshalling: " + name);
		} catch (NoSuchFieldException e) {
			throw new BadParcelableException("Parcelable protocol requires a Parcelable.Creator object called CREATOR on class " + name);
		}
	}

	/** Our ClassLoaderCreator declares no method, so its two-argument create is found by name. */
	private Object createWithLoader(Parcelable.Creator<?> creator, ClassLoader loader) {
		try {
			Method m = creator.getClass().getMethod("createFromParcel", Parcel.class, ClassLoader.class);
			m.setAccessible(true);
			return m.invoke(creator, this, loader);
		} catch (NoSuchMethodException | IllegalAccessException e) {
			return creator.createFromParcel(this);
		} catch (InvocationTargetException e) {
			Throwable cause = e.getCause();
			if (cause instanceof RuntimeException)
				throw (RuntimeException)cause;
			if (cause instanceof Error)
				throw (Error)cause;
			throw new BadParcelableException((Exception)cause);
		}
	}

	private static ClassLoader defaultLoader() {
		ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
		return (app != null && app.class_loader != null) ? app.class_loader : Parcel.class.getClassLoader();
	}

	public final void writeBundle(Bundle val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		val.writeToParcel(this, 0);
	}

	public final Bundle readBundle() throws ReflectiveOperationException {
		return readBundleInternal(null);
	}

	/** Reads the count itself: no peek or seek, so the GVariant parcels can carry one. */
	public final Bundle readBundle(ClassLoader loader) throws ReflectiveOperationException {
		return readBundleInternal(loader);
	}

	private Bundle readBundleInternal(ClassLoader loader) {
		int n = readInt();
		if (n < 0)
			return null;
		Bundle b = (loader != null) ? new Bundle(loader) : new Bundle();
		readMapInternal(b.mMap, n, loader);
		return b;
	}

	public final void writePersistableBundle(PersistableBundle val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeMap(val.mMap);
	}

	public final PersistableBundle readPersistableBundle() {
		return readPersistableBundle(null);
	}

	public final PersistableBundle readPersistableBundle(ClassLoader loader) {
		int n = readInt();
		if (n < 0)
			return null;
		PersistableBundle b = new PersistableBundle();
		readMapInternal(b.mMap, n, loader);
		return b;
	}

	public final void writeSize(Size val) {
		writeInt(val.getWidth());
		writeInt(val.getHeight());
	}

	public final Size readSize() {
		int width = readInt();
		return new Size(width, readInt());
	}

	public final void writeSizeF(SizeF val) {
		writeFloat(val.getWidth());
		writeFloat(val.getHeight());
	}

	public final SizeF readSizeF() {
		float width = readFloat();
		return new SizeF(width, readFloat());
	}

	/** Our Bundle parcels through this: a count, then each key as writeString and its value. */
	public final void writeMap(Map val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		Set<Map.Entry<Object, Object>> entries = val.entrySet();
		int size = entries.size();
		writeInt(size);
		for (Map.Entry<Object, Object> e : entries) {
			Object key = e.getKey();
			if (key != null && !(key instanceof String))
				throw new IllegalArgumentException("Parcel: a map key must be a String, not " + key.getClass().getName());
			writeString((String)key);
			writeValue(e.getValue());
			size--;
		}
		if (size != 0)
			throw new BadParcelableException("Map size does not match number of entries!");
	}

	public final void readMap(Map outVal, ClassLoader loader) throws ReflectiveOperationException {
		readMapInternal(outVal, readInt(), loader);
	}

	public final HashMap readHashMap(ClassLoader loader) {
		int n = readInt();
		if (n < 0 || !fits(n, 2))
			return null;
		HashMap m = new HashMap(n);
		readMapInternal(m, n, loader);
		return m;
	}

	@SuppressWarnings("unchecked")
	private void readMapInternal(Map outVal, int n, ClassLoader loader) {
		for (int i = 0; i < n; i++) {
			String key = readString();
			outVal.put(key, readValue(loader));
		}
	}

	/** @hide ContentValues' form: the layout of {@link #writeMap}. */
	public void writeArrayMap(ArrayMap<String, Object> val) {
		writeMap(val);
	}

	/** @hide */
	public void readArrayMap(ArrayMap outVal, ClassLoader loader) {
		int n = readInt();
		if (n >= 0)
			readMapInternal(outVal, n, loader);
	}

	public final void writeList(List val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.size());
		for (Object v : val)
			writeValue(v);
	}

	public final void readList(List outVal, ClassLoader loader) {
		readListInternal(outVal, readInt(), loader);
	}

	@SuppressWarnings("unchecked")
	private void readListInternal(List outVal, int n, ClassLoader loader) {
		for (int i = 0; i < n; i++)
			outVal.add(readValue(loader));
	}

	public final ArrayList readArrayList(ClassLoader loader) {
		int n = readInt();
		if (n < 0 || !fits(n, 4))
			return null;
		ArrayList l = new ArrayList(n);
		readListInternal(l, n, loader);
		return l;
	}

	public final void writeArray(Object[] val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		writeInt(val.length);
		for (Object v : val)
			writeValue(v);
	}

	public final Object[] readArray(ClassLoader loader) {
		int n = readInt();
		if (n < 0 || !fits(n, 4))
			return null;
		Object[] l = new Object[n];
		for (int i = 0; i < n; i++)
			l[i] = readValue(loader);
		return l;
	}

	public final <T> void writeSparseArray(SparseArray<T> val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		int n = val.size();
		writeInt(n);
		for (int i = 0; i < n; i++) {
			writeInt(val.keyAt(i));
			writeValue(val.valueAt(i));
		}
	}

	@SuppressWarnings("unchecked")
	public final <T> SparseArray<T> readSparseArray(ClassLoader loader) {
		int n = readInt();
		if (n < 0 || !fits(n, 8))
			return null;
		SparseArray<T> sa = new SparseArray<>(n);
		for (int i = 0; i < n; i++) {
			int key = readInt();
			sa.append(key, (T)readValue(loader));
		}
		return sa;
	}

	public final void writeSparseBooleanArray(SparseBooleanArray val) {
		if (val == null) {
			writeInt(-1);
			return;
		}
		int n = val.size();
		writeInt(n);
		for (int i = 0; i < n; i++) {
			writeInt(val.keyAt(i));
			writeByte((byte)(val.valueAt(i) ? 1 : 0));
		}
	}

	public final SparseBooleanArray readSparseBooleanArray() {
		int n = readInt();
		if (n < 0 || !fits(n, 5))
			return null;
		SparseBooleanArray sa = new SparseBooleanArray(n);
		for (int i = 0; i < n; i++) {
			int key = readInt();
			sa.append(key, readByte() == 1);
		}
		return sa;
	}

	/* Copyright (C) 2006 The Android Open Source Project: writeValue's order of checks */
	public final void writeValue(Object v) {
		if (v == null) {
			writeInt(VAL_NULL);
		} else if (v instanceof String) {
			writeInt(VAL_STRING);
			writeString((String)v);
		} else if (v instanceof Integer) {
			writeInt(VAL_INTEGER);
			writeInt((Integer)v);
		} else if (v instanceof Map) {
			writeInt(VAL_MAP);
			writeMap((Map)v);
		} else if (v instanceof Bundle) {
			writeInt(VAL_BUNDLE);
			writeBundle((Bundle)v);
		} else if (v instanceof PersistableBundle) {
			writeInt(VAL_PERSISTABLEBUNDLE);
			writePersistableBundle((PersistableBundle)v);
		} else if (v instanceof Parcelable) {
			writeInt(VAL_PARCELABLE);
			writeParcelable((Parcelable)v, 0);
		} else if (v instanceof Short) {
			writeInt(VAL_SHORT);
			writeInt(((Short)v).intValue());
		} else if (v instanceof Long) {
			writeInt(VAL_LONG);
			writeLong((Long)v);
		} else if (v instanceof Float) {
			writeInt(VAL_FLOAT);
			writeFloat((Float)v);
		} else if (v instanceof Double) {
			writeInt(VAL_DOUBLE);
			writeDouble((Double)v);
		} else if (v instanceof Boolean) {
			writeInt(VAL_BOOLEAN);
			writeByte((byte)((Boolean)v ? 1 : 0));
		} else if (v instanceof CharSequence) {
			// No span parceling here: a CharSequence travels as its String.
			writeInt(VAL_STRING);
			writeString(v.toString());
		} else if (v instanceof List) {
			writeInt(VAL_LIST);
			writeList((List)v);
		} else if (v instanceof SparseArray) {
			writeInt(VAL_SPARSEARRAY);
			writeSparseArray((SparseArray)v);
		} else if (v instanceof boolean[]) {
			writeInt(VAL_BOOLEANARRAY);
			writeBooleanArray((boolean[])v);
		} else if (v instanceof byte[]) {
			writeInt(VAL_BYTEARRAY);
			writeByteArray((byte[])v);
		} else if (v instanceof String[]) {
			writeInt(VAL_STRINGARRAY);
			writeStringArray((String[])v);
		} else if (v instanceof CharSequence[]) {
			writeInt(VAL_CHARSEQUENCEARRAY);
			writeCharSequenceArray((CharSequence[])v);
		} else if (v instanceof IBinder) {
			writeInt(VAL_IBINDER);
			writeStrongBinder((IBinder)v);
		} else if (v instanceof Parcelable[]) {
			writeInt(VAL_PARCELABLEARRAY);
			writeParcelableArray((Parcelable[])v, 0);
		} else if (v instanceof int[]) {
			writeInt(VAL_INTARRAY);
			writeIntArray((int[])v);
		} else if (v instanceof long[]) {
			writeInt(VAL_LONGARRAY);
			writeLongArray((long[])v);
		} else if (v instanceof Byte) {
			writeInt(VAL_BYTE);
			writeInt((Byte)v);
		} else if (v instanceof Size) {
			writeInt(VAL_SIZE);
			writeSize((Size)v);
		} else if (v instanceof SizeF) {
			writeInt(VAL_SIZEF);
			writeSizeF((SizeF)v);
		} else if (v instanceof double[]) {
			writeInt(VAL_DOUBLEARRAY);
			writeDoubleArray((double[])v);
		} else {
			Class<?> clazz = v.getClass();
			if (clazz.isArray() && clazz.getComponentType() == Object.class) {
				writeInt(VAL_OBJECTARRAY);
				writeArray((Object[])v);
			} else if (v instanceof Serializable) {
				writeInt(VAL_SERIALIZABLE);
				writeSerializable((Serializable)v);
			} else {
				throw new RuntimeException("Parcel: unable to marshal value " + v);
			}
		}
	}

	public final Object readValue(ClassLoader loader) {
		int type = readInt();
		switch (type) {
			case VAL_NULL:
				return null;
			case VAL_STRING:
			case VAL_CHARSEQUENCE:
				return readString();
			case VAL_INTEGER:
				return readInt();
			case VAL_MAP:
				return readHashMap(loader);
			case VAL_PARCELABLE:
				return readParcelable(loader);
			case VAL_SHORT:
				return (short)readInt();
			case VAL_LONG:
				return readLong();
			case VAL_FLOAT:
				return readFloat();
			case VAL_DOUBLE:
				return readDouble();
			case VAL_BOOLEAN:
				return readByte() != 0;
			case VAL_LIST:
				return readArrayList(loader);
			case VAL_BOOLEANARRAY:
				return createBooleanArray();
			case VAL_BYTEARRAY:
				return createByteArray();
			case VAL_STRINGARRAY:
				return createStringArray();
			case VAL_CHARSEQUENCEARRAY:
				return readCharSequenceArray();
			case VAL_IBINDER:
				return readStrongBinder();
			case VAL_OBJECTARRAY:
				return readArray(loader);
			case VAL_INTARRAY:
				return createIntArray();
			case VAL_LONGARRAY:
				return createLongArray();
			case VAL_BYTE:
				return (byte)readInt();
			case VAL_SERIALIZABLE:
				return readSerializable(loader);
			case VAL_PARCELABLEARRAY:
				return readParcelableArray(loader);
			case VAL_SPARSEARRAY:
				return readSparseArray(loader);
			case VAL_SPARSEBOOLEANARRAY:
				return readSparseBooleanArray();
			case VAL_BUNDLE:
				return readBundleInternal(loader);
			case VAL_PERSISTABLEBUNDLE:
				return readPersistableBundle(loader);
			case VAL_SIZE:
				return readSize();
			case VAL_SIZEF:
				return readSizeF();
			case VAL_DOUBLEARRAY:
				return createDoubleArray();
			default:
				throw new RuntimeException("Parcel " + this + ": Unmarshalling unknown type code " + type);
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project: writeSerializable and readSerializable */
	public final void writeSerializable(Serializable s) {
		if (s == null) {
			writeString(null);
			return;
		}
		String name = s.getClass().getName();
		writeString(name);
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		try {
			ObjectOutputStream oos = new ObjectOutputStream(baos);
			oos.writeObject(s);
			oos.close();
			writeByteArray(baos.toByteArray());
		} catch (IOException ioe) {
			throw new RuntimeException("Parcelable encountered IOException writing serializable object (name = " + name + ")", ioe);
		}
	}

	public final Serializable readSerializable() {
		return readSerializable(null);
	}

	private Serializable readSerializable(ClassLoader loader) {
		String name = readString();
		if (name == null)
			return null;
		byte[] serializedData = createByteArray();
		final ClassLoader resolveLoader = (loader != null) ? loader : defaultLoader();
		try {
			ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(serializedData)) {
				@Override
				protected Class<?> resolveClass(ObjectStreamClass osClass) throws IOException, ClassNotFoundException {
					try {
						return Class.forName(osClass.getName(), false, resolveLoader);
					} catch (ClassNotFoundException e) {
						return super.resolveClass(osClass);
					}
				}
			};
			return (Serializable)ois.readObject();
		} catch (IOException ioe) {
			throw new RuntimeException("Parcelable encountered IOException reading a Serializable object (name = " + name + ")", ioe);
		} catch (ClassNotFoundException cnfe) {
			throw new RuntimeException("Parcelable encountered ClassNotFoundException reading a Serializable object (name = " + name + ")", cnfe);
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project: the exception reply protocol */
	public final void writeException(Exception e) {
		int code = 0;
		if (e instanceof SecurityException)
			code = EX_SECURITY;
		else if (e instanceof BadParcelableException)
			code = EX_BAD_PARCELABLE;
		else if (e instanceof IllegalArgumentException)
			code = EX_ILLEGAL_ARGUMENT;
		else if (e instanceof NullPointerException)
			code = EX_NULL_POINTER;
		else if (e instanceof IllegalStateException)
			code = EX_ILLEGAL_STATE;
		else if (e instanceof UnsupportedOperationException)
			code = EX_UNSUPPORTED_OPERATION;
		writeInt(code);
		if (code == 0) {
			if (e instanceof RuntimeException)
				throw (RuntimeException)e;
			throw new RuntimeException(e);
		}
		writeString(e.getMessage());
		writeInt(0); // no remote stack trace
	}

	public final void writeNoException() {
		writeInt(0);
	}

	/** Nothing written reads as no exception. */
	public final void readException() {
		int code = readExceptionCode();
		if (code != 0)
			readException(code, readString());
	}

	public final int readExceptionCode() {
		int code = readInt();
		if (code == EX_HAS_REPLY_HEADER) {
			int headerSize = readInt();
			if (headerSize == 0)
				Log.e(TAG, "Unexpected zero-sized Parcel reply header.");
			for (int i = 0; i < headerSize; i++)
				readByte();
			return 0;
		}
		return code;
	}

	public final void readException(int code, String msg) {
		if (readInt() > 0)
			readString(); // the remote stack trace
		switch (code) {
			case EX_SECURITY:
				throw new SecurityException(msg);
			case EX_BAD_PARCELABLE:
				throw new BadParcelableException(msg);
			case EX_ILLEGAL_ARGUMENT:
				throw new IllegalArgumentException(msg);
			case EX_NULL_POINTER:
				throw new NullPointerException(msg);
			case EX_ILLEGAL_STATE:
				throw new IllegalStateException(msg);
			case EX_UNSUPPORTED_OPERATION:
				throw new UnsupportedOperationException(msg);
			default:
				throw new RuntimeException("Unknown exception code: " + code + " msg " + msg);
		}
	}


	private void ensureCapacity(int extra) {
		int need = mDataPos + extra;
		if (need < 0)
			throw new OutOfMemoryError("Parcel of more than 2 GiB");
		if (need > mData.length)
			mData = Arrays.copyOf(mData, Math.max(need, mData.length + (mData.length >> 1) + 16));
	}

	private void advance(int n) {
		mDataPos += n;
		if (mDataPos > mDataSize)
			mDataSize = mDataPos;
	}

	private void putIntAt(int p, int val) {
		mData[p] = (byte)(val >> 24);
		mData[p + 1] = (byte)(val >> 16);
		mData[p + 2] = (byte)(val >> 8);
		mData[p + 3] = (byte)val;
	}

	/** A count of n elements of at least minBytes each fits what is left; the GVariant parcels hold their own bytes. */
	private boolean fits(int n, int minBytes) {
		return getClass() != Parcel.class || n <= dataAvail() / minBytes;
	}

	private static void checkRange(int arrayLength, int offset, int count) {
		if ((offset | count) < 0 || offset > arrayLength - count)
			throw new ArrayIndexOutOfBoundsException("length=" + arrayLength + "; offset=" + offset + "; count=" + count);
	}

	private void checkLength(int expected) {
		if (readInt() != expected)
			throw new RuntimeException("bad array lengths");
	}

	private int addObject(Object o, int at) {
		if (mObjects == null) {
			mObjects = new ArrayList<>();
			mObjectPositions = new int[4];
		}
		int index = mObjects.size();
		if (index == mObjectPositions.length)
			mObjectPositions = Arrays.copyOf(mObjectPositions, index * 2);
		mObjects.add(o);
		mObjectPositions[index] = at;
		return index;
	}

	private Object objectAt(int index) {
		if (mObjects == null || index < 0 || index >= mObjects.size())
			return null;
		return mObjects.get(index);
	}

	private static FileDescriptor dupOrThrow(FileDescriptor fd) {
		try {
			return Os.dup(fd);
		} catch (ErrnoException e) {
			throw new RuntimeException("Parcel: dup of a file descriptor failed", e);
		}
	}
}
