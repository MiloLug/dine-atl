// SPDX-License-Identifier: MIT
package dev.dine.activities;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import dev.dine.helpers.LoggingActivity;

// X: finishes inside the callback its intent names; a tap on "again" shows a dialog and brings
// itself a new intent, whose callback finishes it
public class FinishingActivity extends LoggingActivity {
	public FinishingActivity() {
		super("X");
	}

	private void finishAt(String callback) {
		if (callback.equals(getIntent().getStringExtra("at")))
			finish();
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		finishAt("create");
		if ("recreate".equals(getIntent().getStringExtra("at")) && savedInstanceState == null)
			recreate();
		content.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
			public void onViewAttachedToWindow(View v) {
				if ("attach".equals(getIntent().getStringExtra("at")))
					startActivity(new Intent(FinishingActivity.this, EndActivity.class));
				finishAt("attach");
			}
			public void onViewDetachedFromWindow(View v) {}
		});
		((TextView)content).setText("again");
		content.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				if ("destroy".equals(getIntent().getStringExtra("at"))) {
					recreate();
					return;
				}
				new AlertDialog.Builder(FinishingActivity.this).setTitle("X's").show();
				startActivity(new Intent(FinishingActivity.this, FinishingActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
			}
		});
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		log("onNewIntent");
		finish();
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		finishAt("destroy");
	}

	@Override
	protected void onStart() {
		super.onStart();
		finishAt("start");
	}

	@Override
	protected void onResume() {
		super.onResume();
		finishAt("resume");
	}
}
