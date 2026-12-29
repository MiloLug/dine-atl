// SPDX-License-Identifier: MIT
package dev.dine.activities;

import android.content.Intent;
import android.os.Bundle;
import dev.dine.helpers.LoggingActivity;

// Y: starts E and finishes in its own onCreate, as a splash or a router does; with "finish_first" the other way
// round, with "to_nothing" Z in E's place, with "again" another Y
public class HopActivity extends LoggingActivity {
	public HopActivity() {
		super("Y");
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		boolean finishFirst = getIntent().getBooleanExtra("finish_first", false);
		if (finishFirst)
			finish();
		Class<?> next = getIntent().getBooleanExtra("again", false) ? HopActivity.class
		                : getIntent().getBooleanExtra("to_nothing", false) ? GoneActivity.class : EndActivity.class;
		startActivity(new Intent(this, next));
		if (!finishFirst)
			finish();
	}
}
