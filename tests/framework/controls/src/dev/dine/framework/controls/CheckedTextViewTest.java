// SPDX-License-Identifier: MIT
package dev.dine.framework.controls;

import android.R;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckedTextView;
import android.widget.Checkable;

public class CheckedTextViewTest extends android.test.InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private static boolean hasState(View view, int state) {
		for (int s : view.getDrawableState())
			if (s == state)
				return true;
		return false;
	}

	public void testItIsCheckable() {
		assertTrue(Checkable.class.isAssignableFrom(CheckedTextView.class));
		final boolean[] got = new boolean[4];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				CheckedTextView view = new CheckedTextView(context());
				view.setChecked(true);
				got[0] = view.isChecked();
				got[1] = hasState(view, R.attr.state_checked);
				view.toggle();
				got[2] = view.isChecked();
				got[3] = hasState(view, R.attr.state_checked);
			}
		});
		assertTrue(got[0]);
		assertTrue(got[1]);
		assertFalse(got[2]);
		assertFalse(got[3]);
	}

	public void testTheCheckMarkIsTheOneSet() {
		final Object[] got = new Object[3];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				CheckedTextView view = new CheckedTextView(context());
				ColorDrawable mark = new ColorDrawable(0xff00ff00);
				view.setCheckMarkDrawable(mark);
				got[0] = mark;
				got[1] = view.getCheckMarkDrawable();
				view.setCheckMarkDrawable(null);
				got[2] = view.getCheckMarkDrawable();
			}
		});
		assertSame(got[0], got[1]);
		assertNull(got[2]);
	}

	// AlertDialog's choice lists inflate these rows; their theme's mark is an <animated-selector>
	public void testChoiceRowsInflate() {
		final Object[] got = new Object[4];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				LayoutInflater inflater = LayoutInflater.from(context());
				CheckedTextView single = (CheckedTextView)inflater.inflate(R.layout.simple_list_item_single_choice, null);
				CheckedTextView multiple = (CheckedTextView)inflater.inflate(R.layout.simple_list_item_multiple_choice, null);
				got[0] = single;
				got[1] = multiple;
				got[2] = single.getCheckMarkDrawable();
				got[3] = multiple.getCheckMarkDrawable();
			}
		});
		assertNotNull(got[0]);
		assertNotNull(got[1]);
		assertNotNull(got[2]);
		assertNotNull(got[3]);
	}
}
