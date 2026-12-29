// SPDX-License-Identifier: MIT
package dev.dine.exits;

import android.app.Application;
import android.content.Context;

public class StepApplication extends Application {
	@Override
	protected void attachBaseContext(Context base) {
		super.attachBaseContext(base);
		Step.at("attach");
	}

	@Override
	public void onCreate() {
		super.onCreate();
		Step.at("application");
	}
}
