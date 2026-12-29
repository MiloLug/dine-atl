// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.widget.Button;

/* For the sharing:sheet-ios row: text shared through the host's own sheet, once on create and again
 * from the "share" button. */
public class SheetActivity extends Activity {
	private void share() {
		try {
			startActivity(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "dine sheet"));
		} catch (ActivityNotFoundException e) {
			MainActivity.log("sheet " + e.getMessage());
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Button button = new Button(this);
		button.setText("share");
		button.setOnClickListener(v -> share());
		setContentView(button);
		new Handler().post(this::share);
	}
}
