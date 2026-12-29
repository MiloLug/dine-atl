// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class ScrollActivity extends Activity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		ScrollView scroll = new ScrollView(this);
		LinearLayout list = new LinearLayout(this);
		list.setOrientation(LinearLayout.VERTICAL);
		for (int i = 0; i < 100; i++) {
			TextView line = new TextView(this);
			line.setText("line " + i);
			list.addView(line, new LinearLayout.LayoutParams(300, 40));
		}
		scroll.addView(list);
		scroll.setOnScrollChangeListener((View view, int x, int y, int oldX, int oldY) -> Hang.here("a scroll listener"));
		setContentView(scroll);
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		Hang.log("ready");
	}
}
