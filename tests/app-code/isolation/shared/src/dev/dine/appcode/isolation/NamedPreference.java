// SPDX-License-Identifier: MIT
package dev.dine.appcode.isolation;

import android.content.Context;
import android.preference.Preference;
import android.util.AttributeSet;

// SharedAppState's: each isolation app has its own class of this name
@SuppressWarnings("deprecation")
public class NamedPreference extends Preference {
	public static int made;

	public NamedPreference(Context context, AttributeSet attrs) {
		super(context, attrs);
		made++;
	}
}
