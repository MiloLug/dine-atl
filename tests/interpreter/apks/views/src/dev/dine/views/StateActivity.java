// SPDX-License-Identifier: MIT
package dev.dine.views;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/* One view for each state a view-tree dump words: checked, disabled, invisible, gone, and a scroll
 * node scrolled by 20 px; then a pressed, a selected and an activated view whose selector backgrounds
 * pick a colour each, logged; last a child detached and added back, which has one node. The
 * interpreter suite dumps it once laid out (views-state.viewtree). */
public class StateActivity extends Activity {
	private static class Column extends LinearLayout {
		Column(Context context) {
			super(context);
		}

		void addBack(View child) {
			detachViewFromParent(child);
			addViewInLayout(child, -1, child.getLayoutParams());
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		final Column column = new Column(this);
		column.setOrientation(LinearLayout.VERTICAL);
		CheckBox checked = new CheckBox(this);
		checked.setText("checked");
		checked.setChecked(true);
		column.addView(checked);
		CheckBox unchecked = new CheckBox(this);
		unchecked.setText("unchecked");
		column.addView(unchecked);
		TextView disabled = new TextView(this);
		disabled.setText("disabled");
		disabled.setEnabled(false);
		column.addView(disabled);
		TextView invisible = new TextView(this);
		invisible.setText("invisible");
		invisible.setVisibility(View.INVISIBLE);
		column.addView(invisible);
		TextView gone = new TextView(this);
		gone.setText("gone");
		gone.setVisibility(View.GONE);
		column.addView(gone);
		final ScrollView scroll = new ScrollView(this);
		LinearLayout tall = new LinearLayout(this);
		tall.setOrientation(LinearLayout.VERTICAL);
		for (int i = 0; i < 10; i++) {
			TextView row = new TextView(this);
			row.setText("row " + i);
			tall.addView(row);
		}
		scroll.addView(tall);
		column.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 100));
		final View pressed = selectorView("pressed");
		pressed.setPressed(true);
		final View selected = selectorView("selected");
		selected.setSelected(true);
		final View activated = selectorView("activated");
		activated.setActivated(true);
		for (View view : new View[] {pressed, selected, activated})
			column.addView(view, new LinearLayout.LayoutParams(40, 10));
		TextView back = new TextView(this);
		back.setText("back");
		column.addView(back);
		column.addBack(back);
		setContentView(column);
		column.post(new Runnable() {
			public void run() {
				scroll.scrollTo(0, 20);
				column.postDelayed(new Runnable() {
					public void run() {
						for (View view : new View[] {pressed, selected, activated}) {
							int color = ((ColorDrawable) view.getBackground().getCurrent()).getColor();
							Log.i("views", "views state " + view.getTag() + " " + Integer.toHexString(color));
						}
						Log.i("views", "views state");
					}
				}, 200);
			}
		});
	}

	private View selectorView(String name) {
		StateListDrawable selector = new StateListDrawable();
		selector.addState(new int[] {android.R.attr.state_pressed}, new ColorDrawable(0xff00c000));
		selector.addState(new int[] {android.R.attr.state_selected}, new ColorDrawable(0xff0000c0));
		selector.addState(new int[] {android.R.attr.state_activated}, new ColorDrawable(0xffc00000));
		selector.addState(new int[0], new ColorDrawable(0xff808080));
		View view = new View(this);
		view.setTag(name);
		view.setBackground(selector);
		return view;
	}
}
