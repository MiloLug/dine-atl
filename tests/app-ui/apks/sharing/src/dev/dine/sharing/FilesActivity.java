// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;

import java.io.File;
import java.io.IOException;

/* Two picks, which the test shell answers with the app's files; the app ends with both in its hands. */
public class FilesActivity extends Activity {
	private int results;

	static Intent pick() {
		return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		try {
			ATLTestHooks.takeShell();
		} catch (InterruptedException e) {
			throw new RuntimeException(e);
		}
		next();
	}

	private void next() {
		startActivityForResult(pick(), 1);
		new Handler().post(this::answer);
	}

	private void answer() {
		File file = new File(getFilesDir(), "picked-" + results);
		try {
			file.createNewFile();
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		if (!ATLTestHooks.shellAnswerPick(new String[] {file.getPath()}))
			new Handler().postDelayed(this::answer, 20);
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		MainActivity.log("picked " + data.getData().getLastPathSegment());
		if (++results < 2) {
			next();
			return;
		}
		ATLTestHooks.releaseShell();
		finish();
	}
}
