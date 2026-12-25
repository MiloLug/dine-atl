// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

// a view's drawable state, as Android 10's View and ViewGroup
public class ViewStateTest extends android.test.InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private static boolean has(View view, int state) {
		for (int s : view.getDrawableState())
			if (s == state)
				return true;
		return false;
	}

	public void testSelectedActivatedHoveredAreStates() {
		View view = new View(context());
		assertFalse(has(view, android.R.attr.state_selected));
		view.setSelected(true);
		view.setActivated(true);
		view.setHovered(true);
		assertTrue(view.isSelected() && view.isActivated() && view.isHovered());
		assertTrue("selected", has(view, android.R.attr.state_selected));
		assertTrue("activated", has(view, android.R.attr.state_activated));
		assertTrue("hovered", has(view, android.R.attr.state_hovered));
		view.setSelected(false);
		assertFalse("selected cleared", has(view, android.R.attr.state_selected));
	}

	public void testGroupSelectionReachesChildren() {
		LinearLayout group = new LinearLayout(context());
		View child = new View(context());
		group.addView(child);
		group.setSelected(true);
		group.setActivated(true);
		assertTrue(has(child, android.R.attr.state_selected));
		assertTrue(has(child, android.R.attr.state_activated));
	}

	// hover is not dispatched to children, so only a duplicating child shows the group's
	public void testDuplicateParentStateFromXml() {
		ViewGroup group = (ViewGroup) LayoutInflater.from(context()).inflate(R.layout.duplicate_state, null);
		View duplicating = group.getChildAt(0);
		View own = group.getChildAt(1);
		assertTrue(duplicating.isDuplicateParentStateEnabled());
		assertFalse(has(duplicating, android.R.attr.state_hovered));
		group.setHovered(true);
		assertTrue("duplicating child", has(duplicating, android.R.attr.state_hovered));
		assertFalse("own child", has(own, android.R.attr.state_hovered));
	}

	public void testDuplicateParentStateFromSetter() {
		LinearLayout group = new LinearLayout(context());
		View child = new View(context());
		child.setDuplicateParentStateEnabled(true);
		group.addView(child);
		assertTrue(has(child, android.R.attr.state_enabled));
		group.setEnabled(false);
		assertFalse("the group's disabled state", has(child, android.R.attr.state_enabled));
	}

	public void testSetEnabledRefreshesTheState() {
		View view = new View(context());
		assertTrue(has(view, android.R.attr.state_enabled));
		view.setEnabled(false);
		assertFalse(has(view, android.R.attr.state_enabled));
	}

	// a drawable whose state change shows without invalidateSelf: the view must redraw itself
	private static class Stateful extends Drawable {
		int changes;

		@Override
		public boolean isStateful() {
			return true;
		}

		@Override
		protected boolean onStateChange(int[] state) {
			changes++;
			return true;
		}

		@Override
		public void draw(Canvas canvas) {}

		@Override
		public void setAlpha(int alpha) {}

		@Override
		public void setColorFilter(ColorFilter filter) {}

		@Override
		public int getOpacity() {
			return PixelFormat.TRANSLUCENT;
		}
	}

	private static class Counting extends View {
		int invalidates;

		Counting(Context context) {
			super(context);
		}

		@Override
		public void invalidate() {
			invalidates++;
			super.invalidate();
		}
	}

	public void testRefreshDrawableStateUpdatesAndInvalidates() {
		Counting view = new Counting(context());
		Stateful background = new Stateful();
		view.setBackground(background);
		view.getDrawableState();
		background.changes = 0;
		view.invalidates = 0;
		view.setPressed(true);
		assertTrue(has(view, android.R.attr.state_pressed));
		assertTrue("the drawable got the state", background.changes > 0);
		assertTrue("the view redrew", view.invalidates > 0);
	}
}
