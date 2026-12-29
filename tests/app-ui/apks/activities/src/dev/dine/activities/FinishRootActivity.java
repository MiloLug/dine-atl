// SPDX-License-Identifier: MIT
package dev.dine.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import dev.dine.helpers.LoggingActivity;

// F: each tap on "next" starts an X that finishes at the next of AT, then a Y in each of its orders
public class FinishRootActivity extends LoggingActivity {
	private static final String[] AT = {"create", "start", "resume", "recreate", "attach", "destroy"};
	private int next;

	public FinishRootActivity() {
		super("F");
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		((TextView)content).setText("next");
		content.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				if (next < AT.length)
					startActivity(new Intent(FinishRootActivity.this, FinishingActivity.class).putExtra("at", AT[next++]));
				else
					startActivity(new Intent(FinishRootActivity.this, HopActivity.class).putExtra("finish_first", next++ > AT.length));
			}
		});
	}
}
