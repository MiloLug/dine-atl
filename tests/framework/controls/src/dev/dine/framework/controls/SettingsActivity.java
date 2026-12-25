// SPDX-License-Identifier: MIT
package dev.dine.framework.controls;

import android.os.Bundle;
import android.preference.PreferenceActivity;

@SuppressWarnings("deprecation")
public class SettingsActivity extends PreferenceActivity {
	static final String THEME = "theme";
	static volatile SettingsActivity latest;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		int theme = getIntent().getIntExtra(THEME, 0);
		if (theme != 0)
			setTheme(theme);
		super.onCreate(savedInstanceState);
		addPreferencesFromResource(R.xml.settings);
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		latest = this;
	}
}
