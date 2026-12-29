// SPDX-License-Identifier: MIT
package dev.dine.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.WindowManager;
import dev.dine.helpers.LoggingActivity;

// W: the task's root; most buttons finish it and start another activity, in the order they name
public class LeavingActivity extends LoggingActivity {
	public LeavingActivity() {
		super("W");
	}

	private Intent hop() {
		return new Intent(this, HopActivity.class).putExtra("finish_first", true);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		button("finish, start", () -> {
			finish();
			startActivity(hop());
		});
		button("start, finish", () -> {
			startActivity(hop().putExtra("again", true));
			finish();
		});
		button("to nothing", () -> {
			finish();
			startActivity(hop().putExtra("to_nothing", true));
		});
		button("to a recreate", () -> {
			finish();
			startActivity(new Intent(this, FinishingActivity.class).putExtra("at", "recreate"));
		});
		for (String at : new String[] {"attach", "destroy"})
			button((at.equals("attach") ? "to an " : "to a ") + at, () -> startActivity(new Intent(this, FinishingActivity.class).putExtra("at", at)));
		button("keep on", () -> {
			getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
			finish();
			startActivity(new Intent(this, EndActivity.class).putExtra("keep_on", true));
		});
		button("route", () -> startActivity(new Intent(this, RouteActivity.class)));
	}
}
