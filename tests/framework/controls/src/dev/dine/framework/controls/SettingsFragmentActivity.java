// SPDX-License-Identifier: MIT
package dev.dine.framework.controls;

import android.app.Activity;
import android.os.Bundle;
import android.preference.PreferenceFragment;

@SuppressWarnings("deprecation")
public class SettingsFragmentActivity extends Activity {
	public static class Settings extends PreferenceFragment {
		@Override
		public void onCreate(Bundle savedInstanceState) {
			super.onCreate(savedInstanceState);
			addPreferencesFromResource(R.xml.settings);
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		getFragmentManager().beginTransaction().replace(android.R.id.content, new Settings(), "settings").commit();
	}
}
