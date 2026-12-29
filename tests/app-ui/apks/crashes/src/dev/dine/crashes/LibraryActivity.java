// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.os.Bundle;

public class LibraryActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		System.loadLibrary("absent");
	}
}
