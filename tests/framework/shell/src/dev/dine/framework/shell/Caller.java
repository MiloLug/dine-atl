// SPDX-License-Identifier: MIT
package dev.dine.framework.shell;

import android.app.Activity;
import android.content.Intent;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// starts activities for a result; each result as "<request> <code> <data>"
public class Caller extends Activity {
	final List<String> results = new CopyOnWriteArrayList<>();

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		results.add(requestCode + " " + resultCode + " " + data);
	}
}
