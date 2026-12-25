// SPDX-License-Identifier: MIT
package dev.dine.framework.lifecycle;

import android.app.Activity;
import android.os.Bundle;

public class NoSuperActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {}
}
