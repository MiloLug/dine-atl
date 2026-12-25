// SPDX-License-Identifier: MIT
package dev.dine.framework.lifecycle;

import android.app.Activity;
import android.os.Bundle;

public class AnswerActivity extends Activity {
	static volatile AnswerActivity latest;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		latest = this;
	}
}
