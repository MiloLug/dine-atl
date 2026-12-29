// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics.view;

import static dev.dine.appcode.graphics.ViewDraw.assertPixel;
import static dev.dine.appcode.graphics.ViewDraw.drawn;
import static dev.dine.appcode.graphics.ViewDraw.paint;

import android.graphics.Bitmap;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Region;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;

import dev.dine.appcode.graphics.ViewDraw;

/* A view's draw as the backend replays it: gtk through GSK's nodes, the phone through CoreGraphics' replay of the list. */
public class ViewDrawTest extends android.test.InstrumentationTestCase {
	private static final int RED = 0xffff0000, GREEN = 0xff00ff00, BLUE = 0xff0000ff;

	private void onMain(Runnable run) {
		getInstrumentation().runOnMainSync(run);
	}

	// two clips in one level with a clipped level inside, then a clip in a layer: a restore ends its own level's and no more
	public void testARestoreEndsItsLevelsClips() {
		onMain(() -> {
			Bitmap levels = drawn(48, 16, 1, canvas -> {
				canvas.save();
				canvas.clipRect(0, 0, 16, 16);
				canvas.clipRect(0, 0, 32, 8);
				canvas.save();
				canvas.clipRect(0, 0, 8, 16);
				canvas.drawRect(0, 0, 48, 16, paint(RED));
				canvas.restore();
				canvas.drawRect(8, 0, 48, 16, paint(GREEN));
				canvas.restore();
				canvas.saveLayerAlpha(24, 0, 48, 16, 255);
				canvas.clipRect(24, 0, 32, 16);
				canvas.drawRect(0, 0, 48, 16, paint(BLUE));
				canvas.restore();
				canvas.drawRect(40, 0, 48, 16, paint(RED));
			});
			assertPixel("the inner level", RED, levels, 4, 4);
			assertPixel("below the inner level", 0, levels, 4, 12);
			assertPixel("the outer level", GREEN, levels, 12, 4);
			assertPixel("below the outer level", 0, levels, 12, 12);
			assertPixel("right of the outer level", 0, levels, 20, 4);
			assertPixel("the layer", BLUE, levels, 28, 12);
			assertPixel("right of the layer's clip", 0, levels, 36, 12);
			assertPixel("after them", RED, levels, 44, 12);
		});
	}

	public void testADifferenceClipLeavesAHole() {
		onMain(() -> {
			Bitmap hole = drawn(32, 16, 1, canvas -> {
				canvas.clipRect(8, 8, 16, 16, Region.Op.DIFFERENCE);
				canvas.drawRect(0, 0, 32, 16, paint(BLUE));
			});
			assertPixel("left of the hole", BLUE, hole, 4, 12);
			assertPixel("above the hole", BLUE, hole, 12, 4);
			assertPixel("right of the hole", BLUE, hole, 20, 12);
			assertPixel("the hole", 0, hole, 12, 12);
		});
	}

	public void testWhatADrawLeavesOpenEndsWithIt() {
		onMain(() -> {
			Bitmap open = drawn(24, 16, 1, canvas -> {
				canvas.clipRect(0, 0, 16, 16);
				canvas.drawRect(0, 0, 24, 16, paint(RED));
				canvas.saveLayerAlpha(0, 0, 12, 16, 255);
				canvas.clipRect(0, 0, 8, 16);
				canvas.drawRect(0, 0, 24, 16, paint(BLUE));
			});
			assertPixel("the layer", BLUE, open, 4, 8);
			assertPixel("right of the layer", RED, open, 14, 8);
			assertPixel("right of the clip", 0, open, 20, 8);
		});
	}

	public void testABitmapAndAFilteredDrawable() {
		Bitmap quarters = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
		int[] colors = {RED, 0xff00a000, BLUE, 0xffffc800};
		for (int y = 0; y < 64; y++) {
			for (int x = 0; x < 64; x++)
				quarters.setPixel(x, y, colors[y / 32 * 2 + x / 32]);
		}
		onMain(() -> {
			Bitmap bitmap = drawn(64, 64, 1, canvas -> canvas.drawBitmap(quarters, 0, 0, null));
			for (int i = 0; i < 4; i++)
				assertPixel("quarter " + i, colors[i], bitmap, 16 + i % 2 * 32, 16 + i / 2 * 32);
			Bitmap filtered = drawn(16, 16, 1, canvas -> {
				BitmapDrawable drawable = new BitmapDrawable(getInstrumentation().getTargetContext().getResources(), quarters);
				drawable.setColorFilter(BLUE, PorterDuff.Mode.SRC_ATOP);
				drawable.setBounds(0, 0, 16, 16);
				drawable.draw(canvas);
			});
			assertPixel("the filtered drawable", BLUE, filtered, 4, 4);
		});
	}

	public void testAGradientRunsAcrossItsRect() {
		onMain(() -> {
			Bitmap shaded = drawn(32, 8, 1, canvas -> {
				Paint gradient = new Paint();
				gradient.setShader(new LinearGradient(0, 0, 32, 0, RED, BLUE, Shader.TileMode.CLAMP));
				canvas.drawRect(0, 0, 32, 8, gradient);
			});
			int left = shaded.getPixel(1, 4), right = shaded.getPixel(30, 4);
			assertTrue(Integer.toHexString(left), left >>> 24 == 0xff && (left >> 16 & 0xff) >= 0xe0 && (left & 0xff) <= 0x20);
			assertTrue(Integer.toHexString(right), right >>> 24 == 0xff && (right & 0xff) >= 0xe0 && (right >> 16 & 0xff) <= 0x20);
		});
	}

	public void testAtOnePxPerPoint() {
		onMain(() -> ViewDraw.checkScale(1));
	}
}
