// SPDX-License-Identifier: MIT
package dev.dine.widgets;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Debug;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.Arrays;
import java.util.Locale;

/* What a frame of a scrolled list costs, for `speed.py scroll` (tests/probes/speed). The list scrolls itself: each step
 * is posted from the draw pass of the one before, so a slower build does the same work, only later. */
public class ScrollSpeedActivity extends Activity {
	private static final int WARM_UP = 120, FRAMES = 1200;
	private static final int ROW_DP = 56, STEP_DP = 14;

	private final long[] passes = new long[FRAMES + 1];
	private ListView list;
	private int frame = -WARM_UP;
	private boolean stepped;
	private int extra;
	private long cpu;
	private long[] thread, process;

	// this thread's instructions and cycles so far; JNI_OnLoad_dinespeed registers both
	private static native long[] counters();
	// the same of the whole process
	private static native long[] processCounters();

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		System.loadLibrary("dinespeed");
		list = new ListView(this);
		list.setAdapter(new Rows());
		setContentView(list);
		list.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
			@Override
			public boolean onPreDraw() {
				pass();
				return true;
			}
		});
		list.post(this::step);
	}

	private int px(int dp) {
		return Math.round(dp * getResources().getDisplayMetrics().density);
	}

	private void step() {
		if (frame == FRAMES) {
			report();
			return;
		}
		if (frame == 0) {
			System.gc();
			cpu = Debug.threadCpuTimeNanos();
			thread = counters();
			process = processCounters();
		}
		stepped = true;
		list.scrollListBy(px(STEP_DP));
	}

	private void pass() {
		if (!stepped) {
			if (frame > 0)
				extra++;
			return;
		}
		stepped = false;
		frame++;
		if (frame >= 0)
			passes[frame] = System.nanoTime();
		list.post(this::step);
	}

	private void report() {
		long[] processNow = processCounters(), threadNow = counters();
		long cpuNow = Debug.threadCpuTimeNanos();
		if (extra > 0) {
			Log.i("widgets", "scroll failed: " + extra + " passes without a step");
			return;
		}
		double period = 1e9 / getWindowManager().getDefaultDisplay().getRefreshRate();
		long[] gaps = new long[FRAMES - 1]; // the first one holds the collection
		int late = 0;
		for (int i = 0; i < gaps.length; i++) {
			gaps[i] = passes[i + 2] - passes[i + 1];
			if (gaps[i] > 1.5 * period)
				late++;
		}
		Arrays.sort(gaps);
		row("app thread instructions", threadNow[0] - thread[0], FRAMES);
		row("app thread cycles", threadNow[1] - thread[1], FRAMES);
		row("app thread cpu us", (cpuNow - cpu) / 1e3, FRAMES);
		row("process instructions", processNow[0] - process[0], FRAMES);
		row("process cycles", processNow[1] - process[1], FRAMES);
		row("between passes ms", gaps[gaps.length / 2] / 1e6, 1);
		row("late frames per 1000", late * 1000.0, gaps.length);
		Log.i("widgets", "scroll done");
	}

	private static void row(String name, double total, int per) {
		Log.i("widgets", "speed " + name + ": " + String.format(Locale.US, "%.3f", total / per));
	}

	private class Rows extends BaseAdapter {
		@Override
		public int getCount() {
			return 100000;
		}

		@Override
		public Object getItem(int position) {
			return position;
		}

		@Override
		public long getItemId(int position) {
			return position;
		}

		@Override
		public View getView(int position, View old, ViewGroup parent) {
			Row row = old != null ? (Row)old : new Row(ScrollSpeedActivity.this);
			row.show(position);
			return row;
		}
	}

	private class Row extends LinearLayout {
		private final Badge badge;
		private final TextView title, detail;

		Row(Context context) {
			super(context);
			badge = new Badge(context);
			title = new TextView(context);
			detail = new TextView(context);
			addView(badge, new LayoutParams(px(ROW_DP), px(ROW_DP)));
			addView(title, new LayoutParams(px(120), px(ROW_DP)));
			addView(detail, new LayoutParams(px(160), px(ROW_DP)));
		}

		void show(int position) {
			badge.number = position;
			badge.invalidate();
			title.setText("Row " + position);
			detail.setText("detail of row " + position);
		}
	}

	private static class Badge extends View {
		private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		int number;

		Badge(Context context) {
			super(context);
		}

		@Override
		protected void onDraw(Canvas canvas) {
			float middle = getWidth() / 2f;
			paint.setColor(0xff000000 | number * 0x3f1d57);
			canvas.drawCircle(middle, middle, middle * 0.8f, paint);
			paint.setColor(0xffffffff);
			paint.setTextSize(middle * 0.6f);
			canvas.drawText(String.valueOf(number % 100), middle * 0.6f, middle * 1.2f, paint);
		}
	}
}
