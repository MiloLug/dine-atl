// SPDX-License-Identifier: MIT
package dev.dine.appcode.input;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ListView;
import android.widget.TextView;
import dev.dine.appcode.helpers.InputActivity;
import java.util.ArrayList;
import java.util.List;

// a scroll moves the rows: none is laid out again, as on Android
@SuppressWarnings("deprecation")
public class ListScrollTest extends android.test.InstrumentationTestCase {
	private static class Row extends FrameLayout {
		int layouts;

		Row(Context context) {
			super(context);
			addView(new TextView(context));
		}

		@Override
		protected void onLayout(boolean changed, int l, int t, int r, int b) {
			super.onLayout(changed, l, t, r, b);
			layouts++;
		}
	}

	private static class Rows extends BaseAdapter {
		private final Context context;

		Rows(Context context) {
			this.context = context;
		}

		public int getCount() {
			return 50;
		}

		public Object getItem(int position) {
			return position;
		}

		public long getItemId(int position) {
			return position;
		}

		public View getView(int position, View convertView, ViewGroup parent) {
			Row row = convertView instanceof Row ? (Row)convertView : new Row(context);
			row.setLayoutParams(new AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, 20));
			((TextView)row.getChildAt(0)).setText("item " + position);
			return row;
		}
	}

	private void onMain(Runnable runnable) {
		Input.onMain(getInstrumentation(), runnable);
	}

	private static void lay_out(AbsListView list) {
		int exactly100 = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);
		list.measure(exactly100, exactly100);
		list.layout(0, 0, 100, 100);
	}

	// out of touch mode a focused list shows its selection as the row's state
	public void testListViewSelectsTheRow() {
		final Context context = getInstrumentation().getTargetContext();
		final InputActivity activity = (InputActivity)getInstrumentation().startActivitySync(
				new android.content.Intent(context, InputActivity.class));
		getInstrumentation().setInTouchMode(false);
		final ListView[] list = new ListView[1];
		onMain(new Runnable() {
			public void run() {
				list[0] = new ListView(activity);
				list[0].setAdapter(new Rows(activity));
				activity.root.addView(list[0], new FrameLayout.LayoutParams(100, 100));
				list[0].requestFocus();
				list[0].setSelection(2);
			}
		});
		Input.settle(getInstrumentation(), 300);
		final StringBuilder selected = new StringBuilder();
		onMain(new Runnable() {
			public void run() {
				for (int i = 0; i < list[0].getChildCount(); i++)
					for (int state : list[0].getChildAt(i).getDrawableState())
						if (state == android.R.attr.state_selected)
							selected.append(list[0].getFirstVisiblePosition() + i).append(' ');
			}
		});
		getInstrumentation().setInTouchMode(true);
		assertEquals("2 ", selected.toString());
	}

	// a list that accepted a child's nested scroll leaves the drag to the child
	public void testNestedScrollingChildKeepsTheDrag() {
		final Context context = getInstrumentation().getTargetContext();
		final InputActivity activity = (InputActivity)getInstrumentation().startActivitySync(
				new android.content.Intent(context, InputActivity.class));
		final ListView[] list = new ListView[1];
		onMain(new Runnable() {
			public void run() {
				list[0] = new ListView(activity);
				list[0].setAdapter(new Rows(activity));
				activity.root.addView(list[0], new FrameLayout.LayoutParams(100, 100));
			}
		});
		Input.settle(getInstrumentation(), 300);
		final int[] got = new int[3];
		onMain(new Runnable() {
			public void run() {
				final View child = list[0].getChildAt(0);
				Runnable accept = new Runnable() {
					public void run() {
						list[0].onNestedScrollAccepted(child, child, View.SCROLL_AXIS_VERTICAL);
					}
				};
				got[0] = drag(accept);
				// the child above never stopped: the next gesture is the list's again
				got[1] = drag(null);
				got[2] = drag(new Runnable() {
					public void run() {
						list[0].onNestedScrollAccepted(child, child, View.SCROLL_AXIS_VERTICAL);
						list[0].onStopNestedScroll(child);
					}
				});
			}

			// a child accepts after it got the DOWN
			private int drag(Runnable afterDown) {
				int before = list[0].getFirstVisiblePosition() * 20 - list[0].getChildAt(0).getTop();
				for (float[] event : new float[][] {{MotionEvent.ACTION_DOWN, 90}, {MotionEvent.ACTION_MOVE, 40},
						{MotionEvent.ACTION_MOVE, 20}, {MotionEvent.ACTION_CANCEL, 20}}) {
					list[0].dispatchTouchEvent(Input.touch((int)event[0], 50, event[1]));
					if (event[0] == MotionEvent.ACTION_DOWN && afterDown != null)
						afterDown.run();
				}
				return list[0].getFirstVisiblePosition() * 20 - list[0].getChildAt(0).getTop() - before;
			}
		});
		assertEquals("a nested scroll's drag moved the list by " + got[0], 0, got[0]);
		assertTrue("a drag after an unstopped nested scroll moved the list by " + got[1], got[1] > 0);
		assertTrue("a drag after a stopped nested scroll moved the list by " + got[2], got[2] > 0);
	}

	public void testListViewMovesItsRows() {
		final Context context = getInstrumentation().getTargetContext();
		final int[] got = new int[5];
		final List<Integer> relayouts = new ArrayList<>();
		onMain(new Runnable() {
			public void run() {
				ListView list = new ListView(context);
				list.setAdapter(new Rows(context));
				lay_out(list);
				got[4] = list.getChildAt(1).getTop() - list.getChildAt(0).getTop(); // a row and its divider
				Row first = (Row)list.getChildAt(1);
				int before = first.layouts;
				int top = first.getTop();
				list.scrollListBy(10);
				got[0] = first.getTop() - top;
				relayouts.add(first.layouts - before);
				list.scrollListBy(50);
				got[1] = list.getFirstVisiblePosition();
				got[2] = list.getChildCount();
				got[3] = list.getChildAt(0).getBottom() > 0 ? 1 : 0;
			}
		});
		assertEquals(-10, got[0]);
		assertEquals("[0]", relayouts.toString());
		assertEquals((60 - 1) / got[4], got[1]); // the rows wholly above the top, as AOSP detaches them
		assertTrue("rows " + got[2], got[2] >= 5);
		assertEquals(1, got[3]);
	}

	// a scroll moves the rows in AbsListView; a selection near the end, with offsetChildrenTopAndBottom
	public void testGridViewMovesItsRows() {
		final Context context = getInstrumentation().getTargetContext();
		final int[] got = new int[6];
		onMain(new Runnable() {
			public void run() {
				GridView grid = new GridView(context);
				grid.setNumColumns(2);
				grid.setAdapter(new Rows(context));
				lay_out(grid);
				got[2] = grid.getChildAt(2).getTop() - grid.getChildAt(0).getTop(); // a row and its spacing
				Row first = (Row)grid.getChildAt(0);
				int before = first.layouts;
				int top = first.getTop();
				grid.scrollListBy(10);
				got[0] = first.getTop() - top;
				got[5] = first.layouts - before;
				grid.scrollListBy(50);
				got[1] = grid.getFirstVisiblePosition();
				grid.setSelection(49);
				lay_out(grid);
				got[3] = grid.getChildAt(grid.getChildCount() - 1).getBottom();
				got[4] = grid.getHeight() - grid.getListPaddingBottom();
			}
		});
		assertEquals(-10, got[0]);
		assertEquals("relayouts of a row that moved", 0, got[5]);
		assertEquals((60 - 1) / got[2] * 2, got[1]);
		assertEquals("the last row ends at the bottom", got[4], got[3]);
	}
}
