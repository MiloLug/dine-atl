// SPDX-License-Identifier: MIT
package dev.dine.widgets;

import android.os.Bundle;
import android.preference.PreferenceActivity;
import android.preference.PreferenceManager;
import android.preference.SeekBarPreference;
import android.util.Log;

// gtk only: SeekBar has natives nowhere else
public class SliderActivity extends PreferenceActivity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		PreferenceManager.getDefaultSharedPreferences(this).edit().clear().commit();
		addPreferencesFromResource(R.xml.slider);
		SeekBarPreference level = (SeekBarPreference)findPreference("level");
		SettingsActivity.onRows(this, () -> {
			level.setProgress(7);
			Log.i("widgets", "slider saved " + level.getSharedPreferences().getInt("level", -1));
		});
	}
}
