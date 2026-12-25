// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.animation.LayoutTransition;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

// View, ViewConfiguration, LayoutTransition and Drawable answers apps rely on, as Android 10's
public class ViewPropertyTest extends android.test.InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	public void testRotationPropertySetsRotation() {
		View view = new View(context());
		View.ROTATION.set(view, 30f);
		assertEquals(30f, view.getRotation());
		assertEquals(0f, view.getRotationX());
		assertEquals(30f, View.ROTATION.get(view));
	}

	public void testSetZIsElevationPlusTranslationZ() {
		View view = new View(context());
		view.setElevation(2f);
		view.setZ(5f);
		assertEquals(5f, view.getZ());
		assertEquals(3f, view.getTranslationZ());
	}

	public void testScrollFactorsAreDensityScaled() {
		ViewConfiguration configuration = ViewConfiguration.get(context());
		DisplayMetrics metrics = context().getResources().getDisplayMetrics();
		assertEquals(64 * metrics.density, configuration.getScaledVerticalScrollFactor(), 0.5f);
		assertEquals(64 * metrics.density, configuration.getScaledHorizontalScrollFactor(), 0.5f);
		assertEquals((int) (12 * metrics.density + 0.5f), configuration.getScaledEdgeSlop());
	}

	public void testSetAnimateParentHierarchyIsAccepted() {
		LayoutTransition transition = new LayoutTransition();
		transition.setAnimateParentHierarchy(false);
		FrameLayout group = new FrameLayout(context());
		group.setLayoutTransition(transition);
		group.addView(new View(context()));
		assertSame(transition, group.getLayoutTransition());
		assertEquals(1, group.getChildCount());
	}

	private static class Plain extends Drawable {
		@Override
		public void draw(Canvas canvas) {}

		@Override
		public void setAlpha(int alpha) {}

		@Override
		public void setColorFilter(ColorFilter filter) {}

		@Override
		public int getOpacity() {
			return PixelFormat.OPAQUE;
		}
	}

	public void testDrawableThemeAnswers() {
		Drawable drawable = new Plain();
		assertFalse(drawable.canApplyTheme());
		drawable.applyTheme(context().getTheme());
		assertFalse(drawable.isAutoMirrored());
		Drawable.ConstantState state = new ColorDrawable(Color.RED).getConstantState();
		assertNotNull(state);
		assertFalse(state.canApplyTheme());
	}

	// a child's IllegalArgumentException stays in its own draw: the parent and later siblings still draw
	private static class Throwing extends View {
		boolean drew;

		Throwing(Context context) {
			super(context);
		}

		@Override
		protected void onDraw(Canvas canvas) {
			drew = true;
			throw new IllegalArgumentException("bad draw");
		}
	}

	public void testChildDrawErrorDoesNotEscape() {
		FrameLayout group = new FrameLayout(context());
		Throwing bad = new Throwing(context());
		View later = new View(context());
		later.setBackgroundColor(Color.BLUE);
		group.addView(bad, new FrameLayout.LayoutParams(10, 10));
		group.addView(later, new FrameLayout.LayoutParams(10, 10));
		group.measure(View.MeasureSpec.makeMeasureSpec(10, View.MeasureSpec.EXACTLY),
		              View.MeasureSpec.makeMeasureSpec(10, View.MeasureSpec.EXACTLY));
		group.layout(0, 0, 10, 10);
		Bitmap bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
		group.draw(new Canvas(bitmap));
		assertTrue("the child drew", bad.drew);
		assertEquals("the later sibling drew", Color.BLUE, bitmap.getPixel(5, 5));
	}

	public void testLayoutTransitionDefaults() {
		LayoutTransition transition = new LayoutTransition();
		assertEquals(0, transition.getStartDelay(LayoutTransition.CHANGE_APPEARING));
		assertEquals(300, transition.getStartDelay(LayoutTransition.CHANGE_DISAPPEARING));
		assertEquals(300, transition.getStartDelay(LayoutTransition.APPEARING));
		assertEquals(0, transition.getStartDelay(LayoutTransition.DISAPPEARING));
		assertEquals(0, transition.getStartDelay(LayoutTransition.CHANGING));
		assertTrue(transition.getInterpolator(LayoutTransition.APPEARING) instanceof AccelerateDecelerateInterpolator);
		assertTrue(transition.getInterpolator(LayoutTransition.CHANGING) instanceof DecelerateInterpolator);
	}
}
