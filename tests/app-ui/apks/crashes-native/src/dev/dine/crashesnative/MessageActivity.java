// SPDX-License-Identifier: MIT
package dev.dine.crashesnative;

import android.app.Activity;
import android.os.Bundle;

// the report of the failure asks the app's own exception for its message, which fails too
public class MessageActivity extends Activity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		throw new IllegalStateException() {
			@Override
			public String getMessage() {
				throw new IllegalArgumentException("in getMessage");
			}
		};
	}
}
