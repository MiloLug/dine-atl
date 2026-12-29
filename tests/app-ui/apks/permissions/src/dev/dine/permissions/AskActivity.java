// SPDX-License-Identifier: MIT
package dev.dine.permissions;

import android.Manifest;
import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import java.util.Arrays;

/* A button per request: the location, or the location and the microphone at once. Logs "ask: <results>". */
public class AskActivity extends Activity {
	private static final String LOCATION = Manifest.permission.ACCESS_FINE_LOCATION, MICROPHONE = Manifest.permission.RECORD_AUDIO;

	private void button(LinearLayout column, String label, String... permissions) {
		Button button = new Button(this);
		button.setText(label);
		button.setOnClickListener(view -> requestPermissions(permissions, 1));
		column.addView(button);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout column = new LinearLayout(this);
		column.setOrientation(LinearLayout.VERTICAL);
		button(column, "location", LOCATION);
		button(column, "both", LOCATION, MICROPHONE);
		setContentView(column);
	}

	@Override
	public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
		Log.i("permissions", "ask: " + Arrays.toString(results));
	}
}
