// SPDX-License-Identifier: MIT
package dev.dine.permissionslegacy;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import java.util.Arrays;

/* An app built before runtime permissions (targetSdk 22), for the permissions:* rows: it logs
 * "legacy: <step> ..." and declares only FINE, which brings COARSE. */
public class Main extends Activity {
	private static int launches;

	static void log(String line) {
		Log.i("legacy", "legacy: " + line);
	}

	static String state(Context context) {
		return "fine " + name(context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)) +
		    " coarse " + name(context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION));
	}

	private static String name(int result) {
		return result == PackageManager.PERMISSION_GRANTED ? "granted" : "denied";
	}

	private Button button(LinearLayout layout, String label, Runnable action) {
		Button button = new Button(this);
		button.setText(label);
		button.setOnClickListener(v -> action.run());
		layout.addView(button);
		return button;
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		log("create " + ++launches + " " + state(this));
		requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION}, 1);
		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		button(layout, "Check", () -> log("check " + state(this)));
		button(layout, "Again", () -> {
			startActivity(new Intent(this, Main.class));
			finish();
		});
		button(layout, "Done", this::finish);
		setContentView(layout);
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
		log("own-request " + requestCode + " " + Arrays.toString(permissions) + " " + Arrays.toString(grantResults));
	}
}
