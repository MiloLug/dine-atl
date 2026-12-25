// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.AnimationDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.ColorStateListDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LevelListDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;

// What a drawable puts on a bitmap
public class DrawnDrawableTest extends android.test.InstrumentationTestCase {
	private static final int RED = 0xffff0000, GREEN = 0xff00ff00, BLUE = 0xff0000ff;
	private static final int[] PRESSED = {android.R.attr.state_pressed};

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private Drawable load(int id) {
		return context().getResources().getDrawable(id);
	}

	private static Bitmap draw(Drawable drawable, int size) {
		Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
		drawable.setBounds(0, 0, size, size);
		drawable.draw(new Canvas(bitmap));
		return bitmap;
	}

	public void testAColorStateListDrawableDrawsItsStatesColor() {
		ColorStateList colors = new ColorStateList(new int[][] {PRESSED, {}}, new int[] {GREEN, RED});
		Drawable drawable = new ColorStateListDrawable(colors);
		assertEquals(RED, draw(drawable, 4).getPixel(2, 2));
		drawable.setState(PRESSED);
		assertEquals(GREEN, draw(drawable, 4).getPixel(2, 2));
	}

	public void testAShapeTakesATintsBlendMode() {
		ShapeDrawable shape = new ShapeDrawable(new RectShape());
		shape.getPaint().setColor(RED);
		shape.setTintList(ColorStateList.valueOf(BLUE));
		shape.setTintBlendMode(BlendMode.DST);
		assertEquals(RED, draw(shape, 4).getPixel(2, 2));
		shape.setTintBlendMode(BlendMode.SRC_IN);
		assertEquals(BLUE, draw(shape, 4).getPixel(2, 2));
		assertEquals(BLUE, draw(shape.getConstantState().newDrawable(), 4).getPixel(2, 2));
	}

	public void testAVectorFillsByStateRuleAndGradient() {
		Drawable drawable = load(R.drawable.vector_fills).mutate();
		Bitmap bitmap = draw(drawable, 20);
		assertEquals(RED, bitmap.getPixel(5, 5));
		assertEquals(0xff808080, bitmap.getPixel(11, 1));
		assertEquals(0, bitmap.getPixel(15, 5));
		int left = bitmap.getPixel(2, 15), right = bitmap.getPixel(17, 15);
		assertTrue(Integer.toHexString(left), Color.red(left) > 200 && Color.blue(left) < 60);
		assertTrue(Integer.toHexString(right), Color.blue(right) > 200 && Color.red(right) < 60);
		assertTrue(drawable.isStateful());
		drawable.setState(PRESSED);
		assertEquals(GREEN, draw(drawable, 20).getPixel(5, 5));
	}

	public void testARipplesMaskIsNotDrawn() {
		assertEquals(0, draw(load(R.drawable.ripple_masked), 4).getPixel(2, 2));
	}

	public void testAnimationCopyKeepsDurationsAndOneShot() {
		AnimationDrawable frames = (AnimationDrawable)load(R.drawable.frames);
		AnimationDrawable copy = (AnimationDrawable)frames.getConstantState().newDrawable();
		assertEquals(100, copy.getDuration(0));
		assertEquals(200, copy.getDuration(1));
		assertTrue(copy.isOneShot());
	}

	public void testAnimationFramesTakeTheTheme() {
		TypedArray a = context().getTheme().obtainStyledAttributes(new int[] {android.R.attr.colorBackground});
		int background = a.getColor(0, 0);
		a.recycle();
		AnimationDrawable frames = (AnimationDrawable)context().getDrawable(R.drawable.frames_themed);
		assertEquals(background, ((ColorDrawable)frames.getFrame(0)).getColor());
	}

	private static Bitmap filled(int color) {
		Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(color);
		return bitmap;
	}

	// the toolkit shows a container by its handle, without its draw
	public void testAContainerShowsItsChildsNewHandle() {
		BitmapDrawable child = new BitmapDrawable(context().getResources(), filled(RED));
		LevelListDrawable levels = new LevelListDrawable();
		levels.addLevel(0, 0, child);
		levels.setLevel(0);
		levels.setBounds(0, 0, 4, 4);
		child.setBitmap(filled(GREEN));
		Bitmap shown = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		new Canvas(shown).atlDrawDrawable(levels, 4, 4);
		assertEquals(GREEN, shown.getPixel(2, 2));
	}
}
