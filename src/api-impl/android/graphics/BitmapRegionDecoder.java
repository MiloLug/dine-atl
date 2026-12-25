/* SPDX-License-Identifier: MIT */
package android.graphics;

import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;

/** No image can be decoded by regions (general-todo ATL-416): newInstance answers null, as for a format AOSP can't. */
public final class BitmapRegionDecoder {
	private BitmapRegionDecoder() {
	}

	public static BitmapRegionDecoder newInstance(byte[] data, int offset, int length, boolean isShareable) throws IOException {
		if ((offset | length) < 0 || data.length < offset + length)
			throw new ArrayIndexOutOfBoundsException();
		return null;
	}

	public static BitmapRegionDecoder newInstance(FileDescriptor fd, boolean isShareable) throws IOException {
		return null;
	}

	public static BitmapRegionDecoder newInstance(InputStream is, boolean isShareable) throws IOException {
		return null;
	}

	public static BitmapRegionDecoder newInstance(String pathName, boolean isShareable) throws IOException {
		return null;
	}

	public Bitmap decodeRegion(Rect rect, BitmapFactory.Options options) {
		throw new UnsupportedOperationException();
	}

	public int getWidth() {
		throw new UnsupportedOperationException();
	}

	public int getHeight() {
		throw new UnsupportedOperationException();
	}

	public void recycle() {
	}

	public final boolean isRecycled() {
		return true;
	}
}
