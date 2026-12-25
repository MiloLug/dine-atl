// SPDX-License-Identifier: MIT
package dev.dine.device;

import android.app.Activity;
import android.content.Context;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.HapticFeedbackConstants;
import android.view.View;

/* The vibrator section: what the machine has, a one-shot (VIBRATE is declared), and the haptic
 * feedback of an attached view, which Gravity Defied's keypad asks for this way. */
class Vibration {
	private final Activity activity;
	private final Runnable next;

	Vibration(Activity activity, Runnable next) {
		this.activity = activity;
		this.next = next;
	}

	void run() {
		Vibrator vibrator = (Vibrator)activity.getSystemService(Context.VIBRATOR_SERVICE);
		MainActivity.log("vibrator has-vibrator " + vibrator.hasVibrator());
		MainActivity.log("vibrator amplitude-control " + vibrator.hasAmplitudeControl());
		vibrator.vibrate(VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE));
		MainActivity.log("vibrator one-shot returned");
		View view = new View(activity);
		view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
			@Override
			public void onViewAttachedToWindow(View v) {
				v.removeOnAttachStateChangeListener(this);
				// posted: the attach is still dispatching
				v.post(() -> {
					MainActivity.log("vibrator haptic " + v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY,
					                                                              HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING));
					next.run();
				});
			}

			@Override
			public void onViewDetachedFromWindow(View v) {}
		});
		activity.setContentView(view);
	}
}
