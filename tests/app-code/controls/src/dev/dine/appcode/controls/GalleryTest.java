// SPDX-License-Identifier: MIT
package dev.dine.appcode.controls;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.Gallery;
import android.widget.TextView;
import dev.dine.appcode.helpers.WindowActivity;

// a Gallery shows its selection, moves it, and recycles to one child per position
@SuppressWarnings("deprecation")
public class GalleryTest extends android.test.InstrumentationTestCase {
	private void onMain(Runnable runnable) {
		getInstrumentation().runOnMainSync(runnable);
	}

	private void settle() {
		getInstrumentation().waitForIdleSync();
		SystemClock.sleep(600);
		getInstrumentation().waitForIdleSync();
	}

	// "selected <text>, one child per position", or what the children are instead
	private String shown(final Gallery gallery) {
		final String[] got = new String[1];
		onMain(new Runnable() {
			public void run() {
				StringBuilder children = new StringBuilder();
				StringBuilder wanted = new StringBuilder();
				for (int i = 0; i < gallery.getChildCount(); i++) {
					children.append(((TextView)gallery.getChildAt(i)).getText()).append(',');
					wanted.append("item ").append(gallery.getFirstVisiblePosition() + i).append(',');
				}
				View selected = gallery.getSelectedView();
				got[0] = "selected " + (selected == null ? null : ((TextView)selected).getText()) + ", "
						+ (children.length() > 0 && children.toString().equals(wanted.toString())
								? "one child per position" : "children " + children);
			}
		});
		return got[0];
	}

	public void testShowsAndMovesTheSelection() {
		final Context context = getInstrumentation().getTargetContext();
		final WindowActivity activity = (WindowActivity)getInstrumentation().startActivitySync(
				new Intent(context, WindowActivity.class));
		final float dp = context.getResources().getDisplayMetrics().density; // the theme's spacing is -20dip
		final Gallery[] gallery = new Gallery[1];
		onMain(new Runnable() {
			public void run() {
				String[] items = new String[20];
				for (int i = 0; i < items.length; i++)
					items[i] = "item " + i;
				gallery[0] = new Gallery(activity);
				gallery[0].setAdapter(new ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1, items) {
					@Override
					public View getView(int position, View convertView, ViewGroup parent) {
						TextView view = (TextView)super.getView(position, convertView, parent);
						view.setLayoutParams(new Gallery.LayoutParams((int)(60 * dp), Gallery.LayoutParams.WRAP_CONTENT));
						return view;
					}
				});
				activity.root.addView(gallery[0], new FrameLayout.LayoutParams((int)(200 * dp), (int)(60 * dp)));
			}
		});
		settle();
		assertEquals("selected item 0, one child per position", shown(gallery[0]));
		onMain(new Runnable() {
			public void run() {
				gallery[0].setSelection(10);
			}
		});
		settle();
		assertEquals("selected item 10, one child per position", shown(gallery[0]));
		for (int i = 0; i < 3; i++) {
			onMain(new Runnable() {
				public void run() {
					gallery[0].onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT,
							new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
				}
			});
			settle();
		}
		assertEquals("selected item 13, one child per position", shown(gallery[0]));
	}
}
