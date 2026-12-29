// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Picture;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.Base64;
import android.util.DisplayMetrics;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.Arrays;

public class BitmapTest extends android.test.InstrumentationTestCase {
	private Resources resources() {
		return getInstrumentation().getTargetContext().getResources();
	}

	public void testDecodesAPngResource() {
		Bitmap bitmap = BitmapFactory.decodeResource(resources(), R.drawable.photo);
		assertNotNull(bitmap);
		assertEquals(64, bitmap.getWidth());
		assertEquals(64, bitmap.getHeight());
		assertEquals(Bitmap.Config.ARGB_8888, bitmap.getConfig());
	}

	public void testDecodesWebP() {
		byte[] webp = Base64.decode("UklGRiAAAABXRUJQVlA4TBMAAAAvAQAAEA8Q+z//D/yPChWI6H8AAA==", Base64.DEFAULT); // red, half transparent blue
		Bitmap bitmap = BitmapFactory.decodeByteArray(webp, 0, webp.length);
		assertNotNull(bitmap);
		assertEquals(2, bitmap.getWidth());
		assertEquals(1, bitmap.getHeight());
		assertEquals(0xffff0000, bitmap.getPixel(0, 0));
		assertEquals(0x800000ff, bitmap.getPixel(1, 0));
		assertNull(BitmapFactory.decodeByteArray(webp, 0, webp.length / 2));
	}

	public void testCopyKeepsTheSize() {
		Bitmap copy = Bitmap.createBitmap(BitmapFactory.decodeResource(resources(), R.drawable.photo));
		assertEquals(64, copy.getWidth());
		assertEquals(64, copy.getHeight());
	}

	// a resource decodes once: the drawables made from its constant state share the Bitmap
	public void testLoadsShareTheBitmap() {
		final BitmapDrawable[] loads = new BitmapDrawable[2];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				loads[0] = (BitmapDrawable)resources().getDrawable(R.drawable.photo);
				loads[1] = (BitmapDrawable)resources().getDrawable(R.drawable.photo);
			}
		});
		assertNotSame(loads[0], loads[1]);
		assertSame(loads[0].getBitmap(), loads[1].getBitmap());
		assertEquals(64, loads[1].getIntrinsicWidth());
	}

	public void testLoadsForTheDisplaysDensityShare() {
		int density = resources().getDisplayMetrics().densityDpi;
		for (int id : new int[] {R.drawable.photo, R.drawable.themed_shape}) {
			Resources.Theme theme = getInstrumentation().getTargetContext().getTheme();
			Drawable plain = resources().getDrawable(id, theme);
			Drawable first = resources().getDrawableForDensity(id, density, theme);
			Drawable second = resources().getDrawableForDensity(id, density, theme);
			assertNotSame(first, second);
			assertSame(plain.getConstantState(), first.getConstantState());
			assertSame(first.getConstantState(), second.getConstantState());
		}
	}

	private static Paint paint(int color) {
		Paint paint = new Paint();
		paint.setColor(color);
		return paint;
	}

	private static void drawRedSquare(Bitmap bitmap) {
		new Canvas(bitmap).drawRect(2, 2, 8, 8, paint(0xffff0000));
	}

	public void testCanvasDrawsIntoThePixels() {
		Bitmap bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
		drawRedSquare(bitmap);
		assertEquals(0xffff0000, bitmap.getPixel(5, 5));
		assertEquals(0, bitmap.getPixel(0, 0));
	}

	// a view's draw runs there: gsk renders with the display's renderer
	public void testCanvasDrawsIntoThePixelsOnTheMainThread() {
		final int[] got = new int[2];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				Bitmap bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
				drawRedSquare(bitmap);
				got[0] = bitmap.getPixel(5, 5);
				got[1] = bitmap.getPixel(9, 9);
			}
		});
		assertEquals(0xffff0000, got[0]);
		assertEquals(0, got[1]);
	}

	public void testDrawingAgainKeepsWhatWasDrawn() {
		Bitmap bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(bitmap);
		canvas.drawRect(0, 0, 5, 10, paint(0xff00ff00));
		assertEquals(0xff00ff00, bitmap.getPixel(1, 1));
		canvas.drawRect(5, 0, 10, 10, paint(0xff0000ff));
		assertEquals(0xff00ff00, bitmap.getPixel(1, 1));
		assertEquals(0xff0000ff, bitmap.getPixel(8, 8));
	}

	public void testEraseColorReadsBackUnpremultiplied() {
		Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		drawRedSquare(bitmap);
		bitmap.eraseColor(0x80ff0000);
		assertEquals(0x80ff0000, bitmap.getPixel(1, 1));
		bitmap.eraseColor(0);
		assertEquals(0, bitmap.getPixel(1, 1));
	}

	public void testSetAndGetPixels() {
		Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		int[] colors = {0xff00ff00, 0x00000000, 0xff0000ff, 0x7f123456};
		bitmap.setPixels(colors, 0, 2, 1, 1, 2, 2);
		int[] back = new int[4];
		bitmap.getPixels(back, 0, 2, 1, 1, 2, 2);
		assertEquals(Arrays.toString(colors), Arrays.toString(back));
		assertEquals(0, bitmap.getPixel(0, 0));
		assertEquals(0x7f123456, bitmap.getPixel(2, 2));
		// an offset and a wider stride
		int[] wide = new int[7];
		bitmap.getPixels(wide, 1, 3, 1, 1, 2, 2);
		assertEquals("[0, -16711936, 0, 0, -16776961, 2131899478, 0]", Arrays.toString(wide));
		bitmap.setPixel(3, 3, 0xffabcdef);
		assertEquals(0xffabcdef, bitmap.getPixel(3, 3));
		try {
			bitmap.getPixel(4, 0);
			fail();
		} catch (IllegalArgumentException e) {
		}
	}

	public void testCreateBitmapFromColors() {
		Bitmap bitmap = Bitmap.createBitmap(new int[] {0xffff0000, 0xff00ff00, 0xff0000ff, 0xffffffff}, 2, 2, Bitmap.Config.ARGB_8888);
		assertEquals(0xff00ff00, bitmap.getPixel(1, 0));
		assertEquals(0xff0000ff, bitmap.getPixel(0, 1));
		assertFalse(bitmap.isMutable());
	}

	public void testCreateBitmapFromASource() {
		Bitmap source = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(source);
		canvas.drawRect(0, 0, 2, 4, paint(0xffff0000));
		canvas.drawRect(2, 0, 4, 4, paint(0xff0000ff));
		Bitmap right = Bitmap.createBitmap(source, 2, 0, 2, 4);
		assertEquals(2, right.getWidth());
		assertEquals(0xff0000ff, right.getPixel(0, 0));
		Bitmap scaled = Bitmap.createScaledBitmap(source, 8, 8, false);
		assertEquals(0xffff0000, scaled.getPixel(1, 1));
		assertEquals(0xff0000ff, scaled.getPixel(6, 6));
		Bitmap copy = source.copy(Bitmap.Config.ARGB_8888, true);
		canvas.drawRect(0, 0, 4, 4, paint(0xff00ff00));
		assertEquals(0xffff0000, copy.getPixel(0, 0));
	}

	public void testCopyPixelsToBuffer() {
		Bitmap bitmap = Bitmap.createBitmap(2, 1, Bitmap.Config.ARGB_8888);
		bitmap.setPixels(new int[] {0xff102030, 0x80ff0000}, 0, 2, 0, 0, 2, 1);
		ByteBuffer bytes = ByteBuffer.allocate(bitmap.getByteCount());
		bitmap.copyPixelsToBuffer(bytes);
		assertEquals("[16, 32, 48, -1, -128, 0, 0, -128]", Arrays.toString(bytes.array()));
		Bitmap rgb = Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565);
		rgb.setPixel(0, 0, 0xffff0000);
		ShortBuffer shorts = ShortBuffer.allocate(1);
		rgb.copyPixelsToBuffer(shorts);
		assertEquals((short)0xf800, shorts.get(0));
	}

	public void testCompressedPngDecodesBack() throws Exception {
		Bitmap bitmap = Bitmap.createBitmap(3, 3, Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(0xff00ff00);
		bitmap.setPixel(1, 1, 0xffff0000);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
		byte[] png = out.toByteArray();
		Bitmap back = BitmapFactory.decodeByteArray(png, 0, png.length);
		assertEquals(3, back.getWidth());
		assertEquals(0xffff0000, back.getPixel(1, 1));
		assertEquals(0xff00ff00, back.getPixel(0, 2));
	}

	public void testPictureDrawsWhatItRecorded() {
		Picture picture = new Picture();
		picture.beginRecording(4, 4).drawRect(0, 0, 4, 4, paint(0xff0000ff));
		picture.endRecording();
		Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		picture.draw(new Canvas(bitmap));
		assertEquals(4, picture.getWidth());
		assertEquals(0xff0000ff, bitmap.getPixel(2, 2));
	}

	// a drawable made before the bitmap changed draws its new pixels, into a Canvas(Bitmap) too
	public void testDrawableSeesNewPixels() {
		Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		BitmapDrawable drawable = new BitmapDrawable(resources(), bitmap);
		new Canvas(bitmap).drawRect(0, 0, 4, 4, paint(0xffff0000));
		Bitmap target = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		drawable.setBounds(0, 0, 4, 4);
		drawable.draw(new Canvas(target));
		assertEquals(0xffff0000, target.getPixel(1, 1));
	}

	// images hold premultiplied words: a translucent pixel comes back from a PNG as it went in
	public void testTranslucentPixelSurvivesAPng() throws Exception {
		Bitmap bitmap = Bitmap.createBitmap(2, 1, Bitmap.Config.ARGB_8888);
		bitmap.setPixel(0, 0, 0x80406080);
		bitmap.setPixel(1, 0, 0xff102030);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
		byte[] png = out.toByteArray();
		Bitmap back = BitmapFactory.decodeByteArray(png, 0, png.length);
		int want = bitmap.getPixel(0, 0), got = back.getPixel(0, 0);
		for (int shift = 0; shift < 32; shift += 8)
			assertTrue(Integer.toHexString(got) + ", want " + Integer.toHexString(want),
			           Math.abs((want >> shift & 0xff) - (got >> shift & 0xff)) <= 2);
		assertEquals(0x80, got >>> 24);
		assertEquals(Integer.toHexString(0xff102030), Integer.toHexString(back.getPixel(1, 0)));
	}

	// a negative stride lays the rows out bottom up
	public void testPixelsWithANegativeStride() {
		Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
		int[] rows = {0xff000003, 0xff000004, 0xff000001, 0xff000002};
		bitmap.setPixels(rows, 2, -2, 0, 0, 2, 2);
		assertEquals(Integer.toHexString(0xff000001), Integer.toHexString(bitmap.getPixel(0, 0)));
		assertEquals(Integer.toHexString(0xff000004), Integer.toHexString(bitmap.getPixel(1, 1)));
		int[] back = new int[4];
		bitmap.getPixels(back, 2, -2, 0, 0, 2, 2);
		assertTrue(Arrays.toString(back), Arrays.equals(rows, back));
	}

	private static void assertSamePixels(Bitmap want, Bitmap got) {
		int[] a = new int[want.getWidth() * want.getHeight()], b = new int[a.length];
		want.getPixels(a, 0, want.getWidth(), 0, 0, want.getWidth(), want.getHeight());
		got.getPixels(b, 0, got.getWidth(), 0, 0, got.getWidth(), got.getHeight());
		assertEquals(Arrays.toString(a), Arrays.toString(b));
	}

	// mapsforge fills ALPHA_8 bitmaps this way
	public void testCopyPixelsFromBufferRoundTrips() {
		Bitmap argb = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
		argb.setPixels(new int[] {0xff102030, 0x80ff0000, 0xff00ff00, 0x40404040}, 0, 2, 0, 0, 2, 2);
		ByteBuffer bytes = ByteBuffer.allocate(argb.getByteCount());
		argb.copyPixelsToBuffer(bytes);
		bytes.rewind();
		Bitmap back = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
		back.copyPixelsFromBuffer(bytes);
		assertSamePixels(argb, back);

		Bitmap alpha = Bitmap.createBitmap(3, 1, Bitmap.Config.ALPHA_8);
		alpha.setPixels(new int[] {0x80000000, 0xff000000, 0x10000000}, 0, 3, 0, 0, 3, 1);
		ByteBuffer alphas = ByteBuffer.allocate(alpha.getByteCount());
		alpha.copyPixelsToBuffer(alphas);
		alphas.rewind();
		Bitmap alphaBack = Bitmap.createBitmap(3, 1, Bitmap.Config.ALPHA_8);
		alphaBack.copyPixelsFromBuffer(alphas);
		assertSamePixels(alpha, alphaBack);
		assertEquals(0x80, alphaBack.getPixel(0, 0) >>> 24);
	}

	// the position moves by the bitmap's bytes, in the buffer's elements
	public void testCopyPixelsFromBufferAdvancesThePosition() {
		Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
		ByteBuffer bytes = ByteBuffer.allocate(bitmap.getByteCount() + 4);
		bitmap.copyPixelsFromBuffer(bytes);
		assertEquals(bitmap.getByteCount(), bytes.position());
		IntBuffer ints = IntBuffer.allocate(5);
		bitmap.copyPixelsFromBuffer(ints);
		assertEquals(4, ints.position());
	}

	public void testCopyPixelsFromBufferNeedsTheWholeBitmap() {
		Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
		try {
			bitmap.copyPixelsFromBuffer(ByteBuffer.allocate(bitmap.getByteCount() - 1));
			fail();
		} catch (RuntimeException e) {
			assertEquals("Buffer not large enough for pixels", e.getMessage());
		}
	}

	public void testSameAsComparesThePixels() {
		Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		drawRedSquare(bitmap);
		Bitmap copy = bitmap.copy(Bitmap.Config.ARGB_8888, true);
		assertTrue(bitmap.sameAs(copy));
		copy.setPixel(0, 0, 0xff0000ff);
		assertFalse(bitmap.sameAs(copy));
	}

	public void testSameAsNull() {
		assertFalse(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).sameAs(null));
	}

	// both all zero words with alpha: only the config differs
	public void testSameAsComparesTheConfig() {
		Bitmap argb = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		Bitmap alpha = Bitmap.createBitmap(4, 4, Bitmap.Config.ALPHA_8);
		assertFalse(argb.sameAs(alpha));
	}

	public void testSameAsComparesTheSize() {
		Bitmap small = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
		Bitmap big = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		assertFalse(small.sameAs(big));
	}

	// AOSP's RGB_565 is opaque whatever its source or setHasAlpha says
	public void testSameAsAnOpaqueCopy() {
		Bitmap argb = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
		argb.eraseColor(0xff112233);
		Bitmap rgb = Bitmap.createBitmap(2, 2, Bitmap.Config.RGB_565);
		rgb.eraseColor(0xff112233);
		rgb.setHasAlpha(true);
		assertFalse(rgb.hasAlpha());
		Bitmap copy = argb.copy(Bitmap.Config.RGB_565, true);
		assertFalse(copy.hasAlpha());
		assertTrue(copy.sameAs(rgb));
	}

	public void testGenerationIdsDifferBetweenBitmaps() {
		Bitmap a = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		Bitmap b = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		assertTrue(a.getGenerationId() != b.getGenerationId());
		assertTrue(a.copy(Bitmap.Config.ARGB_8888, true).getGenerationId() != a.getGenerationId());
	}

	public void testSetPixelChangesTheGenerationId() {
		Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		int before = bitmap.getGenerationId();
		bitmap.setPixel(1, 1, 0xff00ff00);
		int after = bitmap.getGenerationId();
		assertTrue(after != before);
		bitmap.eraseColor(0xff0000ff);
		assertTrue(bitmap.getGenerationId() != after);
	}

	// the canvas draws in native code, which bumps the id too
	public void testCanvasDrawChangesTheGenerationId() {
		Bitmap bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
		int before = bitmap.getGenerationId();
		drawRedSquare(bitmap);
		assertTrue(bitmap.getGenerationId() != before);
	}

	public void testReadingKeepsTheGenerationId() {
		Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		drawRedSquare(bitmap);
		int id = bitmap.getGenerationId();
		bitmap.getPixel(1, 1);
		bitmap.getPixels(new int[16], 0, 4, 0, 0, 4, 4);
		bitmap.copy(Bitmap.Config.ARGB_8888, false);
		bitmap.copyPixelsToBuffer(ByteBuffer.allocate(bitmap.getByteCount()));
		assertEquals(id, bitmap.getGenerationId());
		bitmap.recycle();
		assertEquals(id, bitmap.getGenerationId());
	}

	public void testDensity() {
		Bitmap bitmap = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888);
		assertTrue(bitmap.getDensity() != Bitmap.DENSITY_NONE);
		assertEquals(DisplayMetrics.DENSITY_DEVICE, bitmap.getDensity());
		bitmap.setDensity(320);
		assertEquals(320, bitmap.getDensity());
		assertEquals(32, bitmap.getScaledWidth(160));
		assertEquals(16, bitmap.getScaledHeight(160));
	}

	private static byte[] png(int width, int height, int color) {
		Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(color);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
		return out.toByteArray();
	}

	public void testDecodedIsMutableOnlyOnRequest() {
		byte[] png = png(3, 2, 0xffff0000);
		assertFalse(BitmapFactory.decodeByteArray(png, 0, png.length).isMutable());
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inMutable = true;
		assertTrue(BitmapFactory.decodeByteArray(png, 0, png.length, options).isMutable());
	}

	public void testBoundsAlone() {
		byte[] png = png(3, 2, 0xffff0000);
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inJustDecodeBounds = true;
		assertNull(BitmapFactory.decodeByteArray(png, 0, png.length, options));
		assertEquals(3, options.outWidth);
		assertEquals(2, options.outHeight);
		assertNull(BitmapFactory.decodeByteArray(new byte[] {1, 2, 3}, 0, 3, options));
		assertEquals(-1, options.outWidth);
	}

	public void testInBitmapIsDecodedInto() {
		byte[] png = png(3, 2, 0xffff0000);
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inBitmap = Bitmap.createBitmap(3, 2, Bitmap.Config.ARGB_8888);
		options.inMutable = true;
		assertSame(options.inBitmap, BitmapFactory.decodeByteArray(png, 0, png.length, options));
		assertEquals(0xffff0000, options.inBitmap.getPixel(2, 1));
		options.inBitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
		try {
			BitmapFactory.decodeByteArray(png, 0, png.length, options);
			fail();
		} catch (IllegalArgumentException e) {
		}
	}

	public void testFileDescriptorKeepsItsPosition() throws Exception {
		byte[] png = png(3, 2, 0xffff0000);
		File file = File.createTempFile("bitmap", ".png", getInstrumentation().getTargetContext().getCacheDir());
		try {
			FileOutputStream out = new FileOutputStream(file);
			out.write(new byte[5]);
			out.write(png);
			out.close();
			FileInputStream in = new FileInputStream(file);
			assertEquals(5, in.skip(5));
			Bitmap bitmap = BitmapFactory.decodeFileDescriptor(in.getFD());
			assertEquals(3, bitmap.getWidth());
			assertEquals(5, in.getChannel().position());
			in.close();
		} finally {
			file.delete();
		}
	}

	private static Bitmap decode(byte[] data, int sample, Bitmap.Config config, Bitmap in) {
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inSampleSize = sample;
		options.inPreferredConfig = config;
		options.inBitmap = in;
		options.inMutable = true;
		return BitmapFactory.decodeByteArray(data, 0, data.length, options);
	}

	private static void assertDecodeFails(byte[] data, int sample, Bitmap.Config config, Bitmap in) {
		try {
			decode(data, sample, config, in);
			fail();
		} catch (IllegalArgumentException e) {
		}
	}

	// ATL-423
	public void testInSampleSizeShrinks() {
		byte[] png = png(9, 4, 0xffff0000);
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inSampleSize = 2;
		options.inJustDecodeBounds = true;
		assertNull(BitmapFactory.decodeByteArray(png, 0, png.length, options));
		assertEquals(4, options.outWidth);
		assertEquals(2, options.outHeight);
		Bitmap half = decode(png, 2, Bitmap.Config.ARGB_8888, null);
		assertEquals(4, half.getWidth());
		assertEquals(2, half.getHeight());
		assertEquals(0xffff0000, half.getPixel(3, 1));
		assertEquals(1, decode(png, 100, Bitmap.Config.ARGB_8888, null).getHeight());
	}

	// libjpeg scales by 2, 4 and 8 itself and rounds up
	public void testInSampleSizeOfAJpeg() {
		int[] widths = {9, 5, 3, 3, 1, 1}, heights = {5, 3, 1, 2, 1, 1};
		for (int sample = 1; sample <= 6; sample++) {
			BitmapFactory.Options options = new BitmapFactory.Options();
			options.inSampleSize = sample;
			BitmapFactory.decodeStream(resources().openRawResource(R.drawable.nine_by_five), null, options);
			assertEquals("width / " + sample, widths[sample - 1], options.outWidth);
			assertEquals("height / " + sample, heights[sample - 1], options.outHeight);
		}
	}

	public void testInBitmapNeedsOnlyTheSampledSize() {
		byte[] png = png(8, 8, 0xff00ff00);
		Bitmap in = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		assertSame(in, decode(png, 2, Bitmap.Config.ARGB_8888, in));
		assertEquals(4, in.getWidth());
		assertEquals(0xff00ff00, in.getPixel(3, 3));
		assertDecodeFails(png, 1, Bitmap.Config.ARGB_8888, in);
		assertDecodeFails(png, 2, Bitmap.Config.ARGB_8888, Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888));
	}

	public void testInBitmapNeedsOnlyThePreferredConfig() {
		byte[] png = png(8, 8, 0xff00ff00);
		assertDecodeFails(png, 1, Bitmap.Config.ARGB_8888, Bitmap.createBitmap(8, 8, Bitmap.Config.RGB_565));
		Bitmap in = Bitmap.createBitmap(8, 8, Bitmap.Config.RGB_565);
		assertSame(in, decode(png, 1, Bitmap.Config.RGB_565, in));
		assertEquals(0xff00ff00, in.getPixel(7, 7));
	}

	public void testInBitmapKeepsItsAllocation() {
		Bitmap in = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
		decode(png(3, 2, 0xffff0000), 1, Bitmap.Config.ARGB_8888, in);
		assertEquals(3 * 2 * 4, in.getByteCount());
		assertEquals(8 * 8 * 4, in.getAllocationByteCount());
		assertSame(in, decode(png(8, 8, 0xffff0000), 1, Bitmap.Config.ARGB_8888, in));
	}

	public void testAPngOfFourColors() {
		Bitmap photo = BitmapFactory.decodeResource(getInstrumentation().getTargetContext().getResources(), R.drawable.photo);
		int[] want = {0xffff0000, 0xff00a000, 0xff0000ff, 0xffffc800};
		for (int i = 0; i < 4; i++)
			assertEquals("quarter " + i, Integer.toHexString(want[i]), Integer.toHexString(photo.getPixel(16 + i % 2 * 32, 16 + i / 2 * 32)));
	}
}
