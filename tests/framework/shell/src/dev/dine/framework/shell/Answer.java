// SPDX-License-Identifier: MIT
package dev.dine.framework.shell;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

// answers RESULT_OK with ANSWER and finishes
public class Answer extends Activity {
	static final Intent ANSWER = new Intent("dev.dine.framework.shell.ANSWERED");

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setResult(RESULT_OK, ANSWER);
		finish();
	}
}
