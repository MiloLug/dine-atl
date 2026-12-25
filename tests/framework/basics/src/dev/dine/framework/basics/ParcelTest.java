// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.content.ContentValues;
import android.content.SyncResult;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.Size;
import android.util.SparseArray;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import junit.framework.TestCase;

/** Parcel's stored layout, its reads past the end, and what travels through it. */
public class ParcelTest extends TestCase {
	private static byte[] bytes(int... values) {
		byte[] b = new byte[values.length];
		for (int i = 0; i < values.length; i++)
			b[i] = (byte)values[i];
		return b;
	}

	private static Bundle bundleOf(String key, Object value) {
		Parcel p = Parcel.obtain();
		Map<String, Object> m = new HashMap<>();
		m.put(key, value);
		p.writeMap(m);
		p.setDataPosition(0);
		try {
			return p.readBundle(null);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		} finally {
			p.recycle();
		}
	}

	// PackageCodec's stored rows hold these bytes (notes/GPL-purge/rewrite/C6.md), so they must not change
	public void testTheStoredLayout() throws Exception {
		Parcel p = Parcel.obtain();
		p.writeInt(0x01020304);
		p.writeString(null);
		p.writeString("A\u0000\u00e9\u20ac");
		p.writeString("\ud83d\ude00");
		p.writeStringArray(new String[] {"x", null});
		p.writeIntArray(null);
		p.writeByteArray(new byte[] {1, 2});
		p.writeBundle(null);
		p.writeBundle(bundleOf("i", 7));
		p.writeBundle(bundleOf("f", 1.5f));
		p.writeBundle(bundleOf("b", true));
		p.writeBundle(bundleOf("s", "v"));
		p.writeBundle(bundleOf("n", null));
		byte[] expected = bytes(
			0x01, 0x02, 0x03, 0x04,
			0xff, 0xff,
			0x00, 0x08, 0x41, 0xc0, 0x80, 0xc3, 0xa9, 0xe2, 0x82, 0xac,
			0x00, 0x06, 0xed, 0xa0, 0xbd, 0xed, 0xb8, 0x80,
			0x00, 0x00, 0x00, 0x02, 0x00, 0x01, 0x78, 0xff, 0xff,
			0xff, 0xff, 0xff, 0xff,
			0x00, 0x00, 0x00, 0x02, 0x01, 0x02,
			0xff, 0xff, 0xff, 0xff,
			0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x69, 0x00, 0x00, 0x00, 0x03, 0x00, 0x00, 0x00, 0x07,
			0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x66, 0x00, 0x00, 0x00, 0x05, 0x3f, 0xc0, 0x00, 0x00,
			0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x62, 0x00, 0x00, 0x00, 0x07, 0x01,
			0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x73, 0x00, 0x00, 0x00, 0x08, 0x00, 0x01, 0x76,
			0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x6e, 0x00, 0x00, 0x00, 0x00);
		byte[] written = p.marshall();
		p.recycle();
		assertEquals(Arrays.toString(expected), Arrays.toString(written));

		Parcel q = Parcel.obtain();
		q.unmarshall(written, 0, written.length);
		assertEquals(0x01020304, q.readInt());
		assertNull(q.readString());
		assertEquals("A\u0000\u00e9\u20ac", q.readString());
		assertEquals("\ud83d\ude00", q.readString());
		assertEquals(Arrays.asList("x", null), Arrays.asList(q.createStringArray()));
		assertNull(q.createIntArray());
		assertTrue(Arrays.equals(new byte[] {1, 2}, q.createByteArray()));
		assertNull(q.readBundle(null));
		assertEquals(Integer.valueOf(7), q.readBundle(null).get("i"));
		assertEquals(Float.valueOf(1.5f), q.readBundle(null).get("f"));
		assertEquals(Boolean.TRUE, q.readBundle(null).get("b"));
		assertEquals("v", q.readBundle(null).get("s"));
		Bundle nulls = q.readBundle(null);
		assertTrue(nulls.containsKey("n"));
		assertNull(nulls.get("n"));
		assertEquals(0, q.dataAvail());
		q.recycle();
	}

	public void testUnmarshallLeavesThePositionAtTheStart() {
		Parcel p = Parcel.obtain();
		p.unmarshall(bytes(0xff, 0, 0, 0, 1, 0, 0, 0, 9, 0xff), 1, 8);
		assertEquals(0, p.dataPosition());
		assertEquals(8, p.dataAvail());
		assertEquals(1, p.readInt());
		assertEquals(9, p.readInt());
		assertEquals(0, p.dataAvail());
		p.recycle();
	}

	public void testReadsPastTheEndAnswerZeroOrNull() {
		Parcel p = Parcel.obtain();
		p.writeInt(5);
		p.setDataPosition(0);
		assertEquals(5, p.readInt());
		assertEquals(0, p.readInt());
		assertEquals(0L, p.readLong());
		assertEquals(0f, p.readFloat());
		assertEquals(0, p.readByte());
		assertFalse(p.readBoolean());
		assertNull(p.readString());
		assertNull(p.readStrongBinder());
		assertNull(p.readParcelable(null));
		p.recycle();
	}

	public void testReadExceptionWithNothingWrittenReturns() {
		Parcel p = Parcel.obtain();
		p.readException();
		p.writeNoException();
		p.setDataPosition(0);
		p.readException();
		p.setDataPosition(0);
		p.writeException(new IllegalStateException("remote"));
		p.setDataPosition(0);
		try {
			p.readException();
			fail();
		} catch (IllegalStateException e) {
			assertEquals("remote", e.getMessage());
		}
		p.recycle();
	}

	public void testAUriRoundTrips() {
		Uri[] uris = {
			Uri.parse("content://a.b/c%20d/e?q=1&r=%2F#frag"),
			Uri.fromParts("tel", "+1 555", null),
			new Uri.Builder().scheme("https").authority("dine.example").appendPath("x y").appendQueryParameter("k", "v").build(),
			Uri.EMPTY,
		};
		Parcel p = Parcel.obtain();
		for (Uri uri : uris) {
			p.writeParcelable(uri, 0);
			Uri.writeToParcel(p, uri);
		}
		Uri.writeToParcel(p, null);
		p.setDataPosition(0);
		for (Uri uri : uris) {
			Uri viaNullLoader = p.readParcelable(null);
			assertEquals(uri, viaNullLoader);
			assertEquals(uri.getPathSegments(), viaNullLoader.getPathSegments());
			assertEquals(uri, Uri.CREATOR.createFromParcel(p));
		}
		assertNull(Uri.CREATOR.createFromParcel(p));
		p.recycle();
	}

	public void testABinderComesBackAsItself() {
		Binder binder = new Binder();
		Parcel p = Parcel.obtain();
		p.writeStrongBinder(binder);
		p.writeStrongBinder(null);
		p.writeValue(binder);
		p.setDataPosition(0);
		assertSame(binder, p.readStrongBinder());
		assertNull(p.readStrongBinder());
		assertSame(binder, p.readValue(null));
		try {
			p.marshall();
			fail("a binder can't be marshalled");
		} catch (RuntimeException e) {
		}
		p.recycle();
	}

	public void testValuesComeBackInTheirClasses() {
		List<Object> list = new ArrayList<>(Arrays.asList("a", 1, null));
		Map<String, Object> map = new HashMap<>();
		map.put("k", 2L);
		Bundle bundle = new Bundle();
		bundle.putString("s", "v");
		bundle.putLongArray("l", new long[] {3});
		SparseArray<Object> sparse = new SparseArray<>();
		sparse.put(4, "four");
		Object[] values = {
			null, "s", 1, 2L, 3f, 4d, true, (short)5, (byte)6, new int[] {7}, new long[] {8}, new byte[] {9},
			new String[] {"t", null}, new boolean[] {true, false}, new double[] {1.25}, list, map, bundle, sparse,
			new Size(3, 4), new java.util.Date(12345), new StringBuilder("chars"),
		};
		Parcel p = Parcel.obtain();
		for (Object v : values)
			p.writeValue(v);
		p.setDataPosition(0);
		for (Object v : values) {
			Object got = p.readValue(null);
			if (v instanceof StringBuilder)
				assertEquals(v.toString(), got);
			else if (v instanceof Bundle)
				assertEquals(((Bundle)v).getString("s"), ((Bundle)got).getString("s"));
			else if (v instanceof SparseArray)
				assertEquals("four", ((SparseArray)got).get(4));
			else if (v instanceof Size)
				assertEquals("3x4", ((Size)got).getWidth() + "x" + ((Size)got).getHeight());
			else if (v != null && v.getClass().isArray())
				assertTrue(v.getClass().getSimpleName(), Arrays.deepEquals(new Object[] {v}, new Object[] {got}));
			else
				assertEquals(v, got);
			if (v != null && !(v instanceof StringBuilder))
				assertEquals(v.getClass(), got.getClass());
		}
		assertEquals(0, p.dataAvail());
		p.recycle();
	}

	public void testContentValuesAndSyncResultRoundTrip() {
		ContentValues values = new ContentValues();
		values.put("name", "n");
		values.put("count", 3);
		values.put("blob", new byte[] {1});
		values.putNull("none");
		SyncResult result = new SyncResult();
		result.stats.numInserts = 5;
		result.databaseError = true;
		Parcel p = Parcel.obtain();
		values.writeToParcel(p, 0);
		result.writeToParcel(p, 0);
		p.setDataPosition(0);
		ContentValues gotValues = ContentValues.CREATOR.createFromParcel(p);
		SyncResult gotResult = SyncResult.CREATOR.createFromParcel(p);
		p.recycle();
		assertEquals("n", gotValues.getAsString("name"));
		assertEquals(Integer.valueOf(3), gotValues.getAsInteger("count"));
		assertTrue(Arrays.equals(new byte[] {1}, gotValues.getAsByteArray("blob")));
		assertTrue(gotValues.containsKey("none"));
		assertEquals(4, gotValues.size());
		assertEquals(5, gotResult.stats.numInserts);
		assertTrue(gotResult.databaseError);
	}

	/** Holds what a Parcelable commonly writes, all of it going through the six primitives. */
	public static final class Box implements Parcelable {
		long l;
		double d;
		Bundle bundle;
		Uri uri;
		List<String> strings;
		byte[] raw;

		@Override
		public void writeToParcel(Parcel dest, int flags) {
			dest.writeLong(l);
			dest.writeDouble(d);
			dest.writeBundle(bundle);
			dest.writeParcelable(uri, flags);
			dest.writeStringList(strings);
			dest.writeByteArray(raw);
		}

		public static final Creator<Box> CREATOR = new Creator<Box>() {
			@Override
			public Box createFromParcel(Parcel in) {
				Box box = new Box();
				box.l = in.readLong();
				box.d = in.readDouble();
				try {
					box.bundle = in.readBundle(Box.class.getClassLoader());
				} catch (ReflectiveOperationException e) {
					throw new RuntimeException(e);
				}
				box.uri = in.readParcelable(Box.class.getClassLoader());
				box.strings = in.createStringArrayList();
				box.raw = in.createByteArray();
				return box;
			}

			@Override
			public Box[] newArray(int size) {
				return new Box[size];
			}
		};
	}

	/** gtk's D-Bus parcels in miniature: only the six primitives, kept outside Parcel's buffer, forward only. */
	private static final class TapeParcel extends Parcel {
		final Deque<Object> tape;

		TapeParcel(Deque<Object> tape) {
			this.tape = tape;
		}

		@Override
		public void writeByte(byte val) {
			tape.add(val);
		}

		@Override
		public void writeInt(int val) {
			tape.add(val);
		}

		@Override
		public void writeString(String val) {
			tape.add(val == null ? Tape.NULL : val);
		}

		@Override
		public byte readByte() {
			return (Byte)tape.remove();
		}

		@Override
		public int readInt() {
			return (Integer)tape.remove();
		}

		@Override
		public String readString() {
			Object s = tape.remove();
			return s == Tape.NULL ? null : (String)s;
		}
	}

	private enum Tape { NULL }

	public void testASubclassCarriesAParcelableThroughItsPrimitives() {
		Box box = new Box();
		box.l = 0x0102030405060708L;
		box.d = -2.5;
		box.bundle = new Bundle();
		box.bundle.putInt("i", 1);
		box.bundle.putString("s", null);
		box.bundle.putParcelable("u", Uri.parse("content://x/y"));
		box.uri = Uri.parse("https://dine.example/p?q");
		box.strings = Arrays.asList("a", null);
		box.raw = new byte[] {3, 4};
		Deque<Object> tape = new ArrayDeque<>();
		TapeParcel writer = new TapeParcel(tape);
		writer.writeParcelable(box, 0);
		assertEquals(0, writer.dataSize());
		TapeParcel reader = new TapeParcel(tape);
		Box got = reader.readParcelable(Box.class.getClassLoader());
		assertEquals(0, reader.dataSize());
		assertTrue("left on the tape: " + tape, tape.isEmpty());
		assertEquals(box.l, got.l);
		assertEquals(box.d, got.d);
		assertEquals(1, got.bundle.getInt("i"));
		assertTrue(got.bundle.containsKey("s"));
		assertEquals(Uri.parse("content://x/y"), got.bundle.getParcelable("u"));
		assertEquals(box.uri, got.uri);
		assertEquals(box.strings, got.strings);
		assertTrue(Arrays.equals(box.raw, got.raw));
	}
}
