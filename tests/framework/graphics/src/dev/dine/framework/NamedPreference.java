// SPDX-License-Identifier: MIT
package dev.dine.framework;

import android.content.Context;
import android.preference.Preference;
import android.util.AttributeSet;

// AppStateTest's: basics and graphics each have a class of this name
@SuppressWarnings("deprecation")
public class NamedPreference extends Preference {
	public static int made;

	public NamedPreference(Context context, AttributeSet attrs) {
		super(context, attrs);
		made++;
	}
}
