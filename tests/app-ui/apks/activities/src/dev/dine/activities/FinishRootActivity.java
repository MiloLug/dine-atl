// SPDX-License-Identifier: MIT
package dev.dine.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import dev.dine.helpers.LoggingActivity;

// F: each tap on "next" starts an X that finishes at the next of AT, or for null a Y, first in one of its orders, then in the other
public class FinishRootActivity extends LoggingActivity {
	private static final String[] AT = {"create", "start", "resume", "recreate", null, null, "attach", "destroy"};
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
				String at = AT[next++];
				if (at != null)
					startActivity(new Intent(FinishRootActivity.this, FinishingActivity.class).putExtra("at", at));
				else
					startActivity(new Intent(FinishRootActivity.this, HopActivity.class).putExtra("finish_first", AT[next] != null));
			}
		});
	}
}
