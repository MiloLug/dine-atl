// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

public class LayoutParamsTest extends android.test.InstrumentationTestCase {
	static class Params extends ViewGroup.LayoutParams {
		Params(ViewGroup.LayoutParams source) {
			super(source);
		}
	}

	// osmdroid's MapView: params of its own class, made from a foreign child's with the copy constructor
	static class Group extends ViewGroup {
		Group(Context context) {
			super(context);
		}

		@Override
		protected boolean checkLayoutParams(ViewGroup.LayoutParams params) {
			return params instanceof Params;
		}

		@Override
		protected ViewGroup.LayoutParams generateLayoutParams(ViewGroup.LayoutParams params) {
			return new Params(params);
		}

		@Override
		protected void onLayout(boolean changed, int l, int t, int r, int b) {}
	}

	// gravity and weight belong to the groups that lay them out, as on Android
	public void testTheBaseParamsHaveNoGravityOrWeight() {
		for (Class<?> params : new Class<?>[] {ViewGroup.LayoutParams.class, ViewGroup.MarginLayoutParams.class})
			for (String name : new String[] {"gravity", "weight"})
				try {
					params.getField(name);
					fail(params.getSimpleName() + " has " + name);
				} catch (NoSuchFieldException e) {
				}
	}

	public void testCopyConstructorCopiesTheSize() {
		ViewGroup.LayoutParams copy = new ViewGroup.LayoutParams(new ViewGroup.LayoutParams(40, 30));
		assertEquals(40, copy.width);
		assertEquals(30, copy.height);
		ViewGroup.MarginLayoutParams margins = new ViewGroup.MarginLayoutParams(new ViewGroup.LayoutParams(40, 30));
		assertEquals(40, margins.width);
		assertEquals(30, margins.height);
	}

	public void testForeignParamsBecomeTheGroupsOwn() {
		final Context context = getInstrumentation().getTargetContext();
		final ViewGroup.LayoutParams[] got = new ViewGroup.LayoutParams[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				Group group = new Group(context);
				View child = new View(context);
				group.addView(child, new FrameLayout.LayoutParams(40, 30));
				got[0] = child.getLayoutParams();
			}
		});
		assertTrue(String.valueOf(got[0]), got[0] instanceof Params);
		assertEquals(40, got[0].width);
		assertEquals(30, got[0].height);
	}
}
