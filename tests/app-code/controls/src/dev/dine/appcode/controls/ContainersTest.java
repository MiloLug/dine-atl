// SPDX-License-Identifier: MIT
package dev.dine.appcode.controls;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View.MeasureSpec;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.view.ViewGroup;
import android.widget.BaseExpandableListAdapter;
import android.widget.ExpandableListView;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.OverScroller;
import android.widget.PopupMenu;
import android.widget.RatingBar;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TabHost;
import android.widget.TabWidget;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;
import android.widget.Toolbar;
import dev.dine.appcode.helpers.WindowActivity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

// where the containers put children of fixed sizes, by AOSP's rules, and the state of the composed widgets
@SuppressWarnings("deprecation")
public class ContainersTest extends android.test.InstrumentationTestCase {
	private <T> T onMain(Callable<T> body) {
		List<T> result = new ArrayList<>();
		getInstrumentation().runOnMainSync(() -> {
			try {
				result.add(body.call());
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		});
		return result.get(0);
	}

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private static View box(ViewGroup parent, LayoutParams params) {
		View view = new View(parent.getContext());
		parent.addView(view, params);
		return view;
	}

	private static void layout(View view, int width, int height) {
		view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
		view.layout(0, 0, width, height);
	}

	private static String frames(View... views) {
		StringBuilder out = new StringBuilder();
		for (View view : views)
			out.append(out.length() > 0 ? " " : "").append(view.getLeft() + "," + view.getTop() + "," + view.getWidth() + "x" + view.getHeight());
		return out.toString();
	}

	public void testRelativeLayoutRules() {
		assertEquals("150,0,50x20 165,25,30x30 80,90,40x20 0,110,80x90", onMain(() -> {
			RelativeLayout group = new RelativeLayout(context());
			RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(50, 20);
			params.addRule(RelativeLayout.ALIGN_PARENT_RIGHT);
			View corner = box(group, params);
			corner.setId(1);
			params = new RelativeLayout.LayoutParams(30, 30);
			params.addRule(RelativeLayout.BELOW, 1);
			params.addRule(RelativeLayout.ALIGN_RIGHT, 1);
			params.setMargins(0, 5, 5, 0);
			View below = box(group, params);
			params = new RelativeLayout.LayoutParams(40, 20);
			params.addRule(RelativeLayout.CENTER_IN_PARENT);
			View center = box(group, params);
			center.setId(2);
			params = new RelativeLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
			params.addRule(RelativeLayout.LEFT_OF, 2);
			params.addRule(RelativeLayout.BELOW, 2);
			View rest = box(group, params);
			layout(group, 200, 200);
			return frames(corner, below, center, rest);
		}));
	}

	public void testTableLayoutStretchesAColumn() {
		assertEquals("0,0,50x20 50,0,150x20 0,0,50x20 50,0,150x20", onMain(() -> {
			TableLayout table = new TableLayout(context());
			table.setColumnStretchable(1, true);
			View[] cells = new View[4];
			int[] widths = {30, 40, 50, 60};
			for (int i = 0; i < 4; i += 2) {
				TableRow row = new TableRow(context());
				table.addView(row);
				for (int j = i; j < i + 2; j++) {
					int width = widths[j];
					cells[j] = new View(context()) {
						@Override
						protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
							setMeasuredDimension(resolveSize(width, widthMeasureSpec), 20);
						}
					};
					row.addView(cells[j]);
				}
			}
			layout(table, 200, 100);
			return frames(cells);
		}));
	}

	public void testGridLayoutCells() {
		assertEquals("0,0,30x20 50,0,100x20 0,20,50x10 130,20,20x10", onMain(() -> {
			GridLayout grid = new GridLayout(context());
			grid.setColumnCount(2);
			View[] cells = new View[4];
			int[][] sizes = {{30, 20}, {40, 20}, {50, 10}, {20, 10}};
			for (int i = 0; i < 4; i++) {
				GridLayout.LayoutParams params = new GridLayout.LayoutParams();
				params.width = sizes[i][0];
				params.height = sizes[i][1];
				if (i % 2 == 1)
					params.columnSpec = GridLayout.spec(1, 1f);
				if (i == 3)
					params.setGravity(Gravity.RIGHT);
				cells[i] = box(grid, params);
			}
			layout(grid, 150, 30);
			return frames(cells);
		}));
	}

	public void testLinearLayoutWeightsAndDividers() {
		assertEquals("0,0,100x20 0,24,100x57 0,85,100x115", onMain(() -> {
			LinearLayout column = new LinearLayout(context());
			column.setOrientation(LinearLayout.VERTICAL);
			column.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
			ColorDrawable divider = new ColorDrawable(0xff000000) {
				@Override
				public int getIntrinsicHeight() {
					return 4;
				}
			};
			column.setDividerDrawable(divider);
			View fixed = box(column, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 20));
			View one = box(column, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
			View two = box(column, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 2));
			layout(column, 100, 200);
			return frames(fixed, one, two);
		}));
	}

	public void testScrollViewFillsItsViewport() {
		assertEquals("0,0,100x30 0,0,100x200", onMain(() -> {
			ScrollView scroll = new ScrollView(context());
			LinearLayout content = new LinearLayout(context());
			box(content, new LinearLayout.LayoutParams(10, 30));
			scroll.addView(content, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
			layout(scroll, 100, 200);
			String wrapped = frames(content);
			scroll.setFillViewport(true);
			layout(scroll, 100, 200);
			return wrapped + " " + frames(content);
		}));
	}

	// what a page of text scrolls by from the keyboard; its children take the focus first
	public void testScrollViewsTakeFocus() {
		assertEquals("true true", onMain(() -> {
			String out = "";
			for (FrameLayout scroll : new FrameLayout[] {new ScrollView(context()), new HorizontalScrollView(context())})
				out += " " + (scroll.isFocusable() && scroll.getDescendantFocusability() == ViewGroup.FOCUS_AFTER_DESCENDANTS);
			return out.trim();
		}));
	}

	private static FrameLayout scroller(Context context, boolean vertical) {
		FrameLayout scroll = vertical ? new ScrollView(context) : new HorizontalScrollView(context);
		View content = new View(context);
		content.setMinimumWidth(vertical ? 0 : 5000);
		content.setMinimumHeight(vertical ? 5000 : 0);
		scroll.addView(content, new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
		return scroll;
	}

	private static void fling(FrameLayout scroll, int velocity) {
		if (scroll instanceof ScrollView)
			((ScrollView)scroll).fling(velocity);
		else
			((HorizontalScrollView)scroll).fling(velocity);
	}

	private static int offset(FrameLayout scroll) {
		return scroll instanceof ScrollView ? scroll.getScrollY() : scroll.getScrollX();
	}

	public void testAFlingEndsWhereItsScrollerDoes() {
		for (boolean vertical : new boolean[] {true, false}) {
			assertEquals("true 4800 0", onMain(() -> {
				FrameLayout scroll = scroller(context(), vertical);
				layout(scroll, 200, 200);
				OverScroller free = new OverScroller(context());
				free.fling(0, 0, 0, 1000, 0, 0, 0, 100000);
				fling(scroll, 1000);
				String out = "" + (offset(scroll) > 0 && offset(scroll) == free.getFinalY());
				fling(scroll, 100000);
				out += " " + offset(scroll);
				fling(scroll, -100000);
				return out + " " + offset(scroll);
			}));
		}
	}

	public void testAFlingInAWindowReachesTheEnd() throws InterruptedException {
		for (boolean vertical : new boolean[] {true, false}) {
			Activity activity = getInstrumentation().startActivitySync(new Intent(context(), WindowActivity.class));
			FrameLayout scroll = onMain(() -> {
				FrameLayout view = scroller(activity, vertical);
				activity.setContentView(view, new LayoutParams(200, 200));
				return view;
			});
			long end = System.currentTimeMillis() + 10000;
			while (!onMain(scroll::isLaidOut) && System.currentTimeMillis() < end)
				Thread.sleep(20);
			int range = onMain(() -> vertical ? 5000 - scroll.getHeight() : 5000 - scroll.getWidth());
			onMain(() -> {
				fling(scroll, 100000);
				return true;
			});
			while (onMain(() -> offset(scroll)) != range && System.currentTimeMillis() < end)
				Thread.sleep(20);
			assertEquals(range, (int)onMain(() -> offset(scroll)));
			onMain(() -> {
				activity.finish();
				return true;
			});
		}
	}

	private static class Groups extends BaseExpandableListAdapter {
		private final Context context;

		Groups(Context context) {
			this.context = context;
		}

		public int getGroupCount() { return 2; }
		public int getChildrenCount(int group) { return 3; }
		public Object getGroup(int group) { return "group " + group; }
		public Object getChild(int group, int child) { return group + "/" + child; }
		public long getGroupId(int group) { return group; }
		public long getChildId(int group, int child) { return child; }
		public boolean hasStableIds() { return true; }
		public boolean isChildSelectable(int group, int child) { return true; }

		public View getGroupView(int group, boolean expanded, View convert, ViewGroup parent) {
			return text(getGroup(group));
		}

		public View getChildView(int group, int child, boolean last, View convert, ViewGroup parent) {
			return text(getChild(group, child));
		}

		private View text(Object value) {
			TextView view = new TextView(context);
			view.setText(value.toString());
			return view;
		}
	}

	public void testExpandableListViewExpands() {
		assertEquals(Arrays.asList("rows 2", "expand 0", "rows 5", "child 0/1", "position 4", "collapse 0", "rows 2"), onMain(() -> {
			List<String> log = new ArrayList<>();
			ExpandableListView list = new ExpandableListView(context());
			list.setAdapter(new Groups(context()));
			list.setOnGroupExpandListener(group -> log.add("expand " + group));
			list.setOnGroupCollapseListener(group -> log.add("collapse " + group));
			list.setOnChildClickListener((parent, view, group, child, id) -> log.add("child " + group + "/" + child));
			layout(list, 200, 400);
			log.add("rows " + list.getCount());
			list.performItemClick(new View(context()), 0, 0);
			log.add("rows " + list.getCount());
			list.performItemClick(new View(context()), 2, 0);
			log.add("position " + list.getFlatListPosition(ExpandableListView.getPackedPositionForGroup(1)));
			list.performItemClick(new View(context()), 0, 0);
			log.add("rows " + list.getCount());
			return log;
		}));
	}

	private static TabHost tabHost(Activity activity) {
		TabHost host = new TabHost(activity, null);
		LinearLayout column = new LinearLayout(activity);
		column.setOrientation(LinearLayout.VERTICAL);
		TabWidget tabs = new TabWidget(activity);
		tabs.setId(android.R.id.tabs);
		column.addView(tabs);
		FrameLayout content = new FrameLayout(activity);
		content.setId(android.R.id.tabcontent);
		column.addView(content);
		host.addView(column);
		host.setup();
		return host;
	}

	// an activity can't run inside a tab: the tab is there, with nothing in it
	public void testAnIntentTabIsEmpty() {
		Activity activity = getInstrumentation().startActivitySync(new Intent(context(), WindowActivity.class));
		assertEquals(Arrays.asList("one 0", "changed two", "8 0", "changed one", "same true 0 8", "2 views"), onMain(() -> {
			List<String> log = new ArrayList<>();
			TabHost host = tabHost(activity);
			for (String tag : new String[] {"one", "two"})
				host.addTab(host.newTabSpec(tag).setIndicator(new View(activity)).setContent(new Intent(activity, RowsActivity.class)));
			host.setOnTabChangedListener(tag -> log.add("changed " + tag));
			View one = host.getCurrentView();
			log.add(host.getCurrentTabTag() + " " + one.getVisibility());
			host.setCurrentTab(1);
			View two = host.getCurrentView();
			log.add(one.getVisibility() + " " + two.getVisibility());
			host.setCurrentTab(0);
			log.add("same " + (host.getCurrentView() == one) + " " + one.getVisibility() + " " + two.getVisibility());
			log.add(host.getTabContentView().getChildCount() + " views");
			return log;
		}));
		activity.finish();
	}

	public void testTabHostSwitchesContent() {
		Activity activity = getInstrumentation().startActivitySync(new Intent(context(), WindowActivity.class));
		assertEquals(Arrays.asList("made one", "one 0", "made two", "changed two", "two 1", "one 8 two 0"), onMain(() -> {
			List<String> log = new ArrayList<>();
			TabHost host = tabHost(activity);
			View[] made = new View[2];
			TabHost.TabContentFactory factory = tag -> {
				log.add("made " + tag);
				return made[tag.equals("one") ? 0 : 1] = new View(activity);
			};
			for (String tag : new String[] {"one", "two"})
				host.addTab(host.newTabSpec(tag).setIndicator(new View(activity)).setContent(factory));
			host.setOnTabChangedListener(tag -> log.add("changed " + tag));
			log.add(host.getCurrentTabTag() + " " + host.getCurrentTab());
			host.setCurrentTabByTag("two");
			log.add(host.getCurrentTabTag() + " " + host.getCurrentTab());
			log.add("one " + made[0].getVisibility() + " two " + made[1].getVisibility());
			return log;
		}));
		activity.finish();
	}

	public void testPopupMenuItems() {
		assertEquals(Arrays.asList("b", "a", "sub", "2", "b gone", "true", "null"), onMain(() -> {
			Menu menu = new PopupMenu(context(), new View(context())).getMenu();
			menu.add(1, 10, 5, "a");
			menu.add(1, 11, 2, "b");
			menu.addSubMenu(2, 12, 9, "sub").add(0, 20, 0, "inner");
			List<String> log = new ArrayList<>();
			for (int i = 0; i < menu.size(); i++)
				log.add(menu.getItem(i).getTitle().toString());
			log.add(menu.findItem(20) != null ? "2" : "no submenu item");
			menu.setGroupVisible(1, false);
			MenuItem item = menu.findItem(11);
			log.add(item.getTitle() + (item.isVisible() ? "" : " gone"));
			menu.removeGroup(1);
			log.add("" + menu.hasVisibleItems());
			log.add("" + menu.findItem(10));
			return log;
		}));
	}

	public void testRatingBarKeepsItsSteps() {
		assertEquals("5 0.5 2.5 1 5.0", onMain(() -> {
			RatingBar bar = new RatingBar(context());
			int[] changes = new int[1];
			bar.setOnRatingBarChangeListener((view, rating, fromUser) -> changes[0]++);
			String out = bar.getNumStars() + " " + bar.getStepSize();
			bar.setRating(2.5f);
			out += " " + bar.getRating() + " " + changes[0];
			bar.setRating(9);
			return out + " " + bar.getRating();
		}));
	}

	public void testToolbarReadsItsNavigationIcon() {
		assertEquals("true back", onMain(() -> {
			Toolbar bar = (Toolbar)View.inflate(context(), R.layout.toolbar, null);
			return (bar.getNavigationIcon() != null) + " " + bar.getNavigationContentDescription();
		}));
	}

	public void testToolbarPlacesItsTitle() {
		assertEquals(Arrays.asList("title", "sub", "clicked", "true true"), onMain(() -> {
			List<String> log = new ArrayList<>();
			Toolbar bar = new Toolbar(context());
			bar.setTitle("title");
			bar.setSubtitle("sub");
			bar.setNavigationIcon(new ColorDrawable(0xff000000));
			bar.setNavigationOnClickListener(view -> log.add("clicked"));
			bar.setContentInsetsRelative(0, 0);
			layout(bar, 400, 100);
			View navigation = null;
			List<View> texts = new ArrayList<>();
			for (int i = 0; i < bar.getChildCount(); i++) {
				View child = bar.getChildAt(i);
				if (child instanceof TextView && ((TextView)child).length() > 0) {
					texts.add(child);
					log.add(((TextView)child).getText().toString());
				} else {
					navigation = child;
				}
			}
			navigation.performClick();
			log.add((texts.get(0).getLeft() >= navigation.getRight()) + " " + (texts.get(1).getTop() >= texts.get(0).getBottom()));
			return log;
		}));
	}
}
