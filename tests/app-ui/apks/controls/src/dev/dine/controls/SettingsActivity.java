// SPDX-License-Identifier: MIT
package dev.dine.controls;

import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceActivity;
import android.preference.PreferenceManager;
import android.preference.PreferenceScreen;
import android.util.Log;
import android.view.View;
import android.widget.ListView;

// a settings screen from XML; logs the saved values after each click
public class SettingsActivity extends PreferenceActivity {
	private static final String TAG = "controls";

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		PreferenceManager.getDefaultSharedPreferences(this).edit().clear().commit();
		addPreferencesFromResource(R.xml.settings);
		onRows(this, () -> Log.i(TAG, "settings shown"));
	}

	/** Once, after the layout that first holds rows. */
	static void onRows(PreferenceActivity activity, Runnable run) {
		ListView list = activity.getListView();
		list.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
			@Override
			public void onLayoutChange(View v, int l, int t, int r, int b, int oldL, int oldT, int oldR, int oldB) {
				if (list.getChildCount() == 0)
					return;
				list.removeOnLayoutChangeListener(this);
				list.post(run);
			}
		});
	}

	@Override
	public boolean onPreferenceTreeClick(PreferenceScreen screen, Preference preference) {
		Log.i(TAG, "settings " + preference.getKey() + " " + preference.getSharedPreferences().getBoolean(preference.getKey(), false));
		return super.onPreferenceTreeClick(screen, preference);
	}
}
