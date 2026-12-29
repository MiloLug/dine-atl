// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import java.io.File;

/* Asks the shell once for each thing it can do, for the lines of the none backend. */
public class MainActivity extends Activity {
	static void log(String line) {
		Log.i("shell", "shell: " + line);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		getPackageManager().resolveActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/a")), 0);
		getPackageManager().resolveActivity(new Intent(Intent.ACTION_VIEW, Files.uri("a.txt")), 0);
		getPackageManager().resolveActivity(new Intent(Intent.ACTION_SEND).setType("text/plain"), 0);
		File file = new File(getFilesDir(), "a.txt");
		getContentResolver().getType(ATLTestHooks.grantPicked(this, file.getPath(), Intent.FLAG_GRANT_READ_URI_PERMISSION));
		startActivityForResult(FilesActivity.pick(), 1);
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		finish();
	}
}
