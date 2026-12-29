// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.drawable.BitmapDrawable;

public class BlendModeTest extends BlendModeChecks {
	@Override
	protected boolean inAView() {
		return false;
	}

	// <bitmap android:filter="false">: the flag, and the draw that follows it
	public void testBitmapXmlFilterAttribute() {
		Resources resources = getInstrumentation().getTargetContext().getResources();
		final BitmapDrawable hard = (BitmapDrawable)resources.getDrawable(R.drawable.hard_photo);
		final BitmapDrawable soft = (BitmapDrawable)resources.getDrawable(R.drawable.photo);
		assertFalse(hard.getPaint().isFilterBitmap());
		assertTrue(soft.getPaint().isFilterBitmap());
		final int left = hard.getBitmap().getPixel(16, 16), right = hard.getBitmap().getPixel(48, 16);
		check(new Checks() {
			public void run(Mismatches mismatches) {
				for (BitmapDrawable drawable : new BitmapDrawable[] {hard, soft}) {
					drawable.setBounds(0, 0, 128, 128);
					Bitmap bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
					drawable.draw(canvasFor(bitmap));
					boolean blended = false;
					for (int x = 56; x < 72; x++) { // across the edge between the first two quarters
						int pixel = pixel(bitmap, x, 20);
						blended |= channelDistance(pixel, left) > TOLERANCE && channelDistance(pixel, right) > TOLERANCE;
					}
					if (blended == (drawable == hard))
						mismatches.report((drawable == hard ? "android:filter=false" : "default") + (blended ? ": the edge is blended" : ": the edge is hard"));
				}
			}
		});
	}

	private static Bitmap opaque(int size) {
		Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(OPAQUE);
		return bitmap;
	}

	private static Paint paint(int color, BlendMode mode) {
		Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		paint.setColor(color);
		paint.setBlendMode(mode);
		return paint;
	}

	private static final BlendMode[] LAYERED = {BlendMode.MODULATE, BlendMode.COLOR_DODGE, BlendMode.COLOR_BURN, BlendMode.SOFT_LIGHT,
	                                            BlendMode.PLUS, BlendMode.MULTIPLY};

	private static float[] over(float[] top, float[] below) {
		return blend(BlendMode.SRC_OVER, top, below);
	}

	// pixel 4,4 of the 16x16 is inside the circle's bounds, outside the circle
	public void testALayersModeEndsAtItsClip() {
		check(mismatches -> {
			for (BlendMode mode : LAYERED) {
				float[] blended = blend(mode, premultiplied(SOURCE), premultiplied(OPAQUE));
				Bitmap quadrant = opaque(4);
				Canvas canvas = new Canvas(quadrant);
				canvas.clipRect(0, 0, 2, 2);
				canvas.saveLayer(null, paint(0xff000000, mode));
				canvas.drawRect(0, 0, 4, 4, paint(SOURCE, BlendMode.SRC_OVER));
				canvas.restore();
				mismatches.check(mode + " in the rect", blended, quadrant.getPixel(1, 1));
				for (int[] at : new int[][] {{3, 0}, {0, 3}, {3, 3}})
					mismatches.check(mode + " outside the rect", premultiplied(OPAQUE), quadrant.getPixel(at[0], at[1]));

				Bitmap round = opaque(16);
				canvas = new Canvas(round);
				Path circle = new Path();
				circle.addCircle(8, 8, 4, Path.Direction.CW);
				canvas.clipPath(circle);
				canvas.saveLayer(null, paint(0xff000000, mode));
				canvas.drawRect(0, 0, 16, 16, paint(SOURCE, BlendMode.SRC_OVER));
				canvas.restore();
				mismatches.check(mode + " in the circle", blended, round.getPixel(8, 8));
				mismatches.check(mode + " outside the circle", premultiplied(OPAQUE), round.getPixel(4, 4));
			}
		});
	}

	// a mode in a layer blends with the layer, not with what is below it
	public void testAModeInALayerBlendsWithTheLayer() {
		check(mismatches -> {
			for (BlendMode mode : LAYERED) {
				Bitmap nested = opaque(1);
				Canvas canvas = new Canvas(nested);
				canvas.saveLayer(null, null);
				canvas.saveLayer(null, paint(0xff000000, mode));
				canvas.drawRect(0, 0, 1, 1, paint(SOURCE, BlendMode.SRC_OVER));
				canvas.restore();
				canvas.restore();
				mismatches.check(mode + " of a nested layer", over(blend(mode, premultiplied(SOURCE), new float[4]), premultiplied(OPAQUE)),
				                 nested.getPixel(0, 0));

				Bitmap onto = opaque(1);
				canvas = new Canvas(onto);
				canvas.saveLayer(null, null);
				canvas.drawColor(TRANSLUCENT);
				canvas.drawRect(0, 0, 1, 1, paint(SOURCE, mode));
				canvas.restore();
				mismatches.check(mode + " onto a layer's content",
				                 over(blend(mode, premultiplied(SOURCE), premultiplied(TRANSLUCENT)), premultiplied(OPAQUE)), onto.getPixel(0, 0));
			}
		});
	}

	// Skia's lerp(d, mode(s, d), coverage)
	public void testAnAntialiasedEdgeOfAModeIsALerp() {
		check(mismatches -> {
			Bitmap edge = opaque(8), coverage = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
			new Canvas(edge).drawCircle(4, 4, 2.6f, paint(SOURCE, BlendMode.MODULATE));
			new Canvas(coverage).drawCircle(4, 4, 2.6f, paint(0xffffffff, BlendMode.SRC_OVER));
			float[] below = premultiplied(OPAQUE), blended = blend(BlendMode.MODULATE, premultiplied(SOURCE), below);
			int partial = 0;
			for (int y = 0; y < 8; y++) {
				for (int x = 0; x < 8; x++) {
					float c = (coverage.getPixel(x, y) >>> 24) / 255f;
					if (c == 0 || c == 1)
						continue;
					partial++;
					float[] want = new float[4];
					for (int i = 0; i < 4; i++)
						want[i] = below[i] * (1 - c) + blended[i] * c;
					mismatches.check("edge " + x + "," + y, want, edge.getPixel(x, y));
				}
			}
			if (partial == 0)
				mismatches.report("the circle has no antialiased edge");
		});
	}

	public void testBlendModeOfAPorterDuffXfermode() {
		Paint paint = new Paint();
		paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.MULTIPLY));
		assertEquals(BlendMode.MODULATE, paint.getBlendMode());
		paint.setBlendMode(BlendMode.SCREEN);
		assertEquals(BlendMode.SCREEN, paint.getBlendMode());
	}
}
