// SPDX-License-Identifier: MIT
package dev.dine.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import dev.dine.helpers.LoggingActivity;

// C: a tap on "go" starts a second C over the first; there it starts Y and finishes, as a login that goes on to a router
public class ChainActivity extends LoggingActivity {
	public ChainActivity() {
		super("C");
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		((TextView)content).setText("go");
		content.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				boolean root = isTaskRoot();
				startActivity(new Intent(ChainActivity.this, root ? ChainActivity.class : HopActivity.class));
				if (!root)
					finish();
			}
		});
	}
}
