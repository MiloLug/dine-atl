// SPDX-License-Identifier: MIT
package dev.dine.appcode.sharing;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// starts activities for a result; each result as "<request> <code> <data>"
public class Caller extends Activity {
	static volatile Caller latest;

	final List<String> results = new CopyOnWriteArrayList<>();
	final List<Intent> data = new CopyOnWriteArrayList<>();

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		latest = this;
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		this.data.add(data);
		results.add(requestCode + " " + resultCode + " " + data);
	}
}
