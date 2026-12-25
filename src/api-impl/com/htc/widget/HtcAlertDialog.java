/* SPDX-License-Identifier: MIT */
package com.htc.widget;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;

/** The AlertDialog of HTC's Sense SDK, as the platform's own (doc/HtcClasses.md). */
public class HtcAlertDialog extends AlertDialog {
	public HtcAlertDialog(Context context) {
		super(context);
	}

	public static class Builder {
		private final HtcAlertDialog dialog;
		private final Context context;

		public Builder(Context context) {
			this.context = context;
			dialog = new HtcAlertDialog(context);
		}

		public Builder setTitle(int title) {
			return setTitle(context.getText(title));
		}

		public Builder setTitle(CharSequence title) {
			dialog.setTitle(title);
			return this;
		}

		public Builder setMessage(int message) {
			return setMessage(context.getText(message));
		}

		public Builder setMessage(CharSequence message) {
			dialog.setMessage(message);
			return this;
		}

		public Builder setIcon(int icon) {
			dialog.setIcon(icon);
			return this;
		}

		public Builder setPositiveButton(int text, DialogInterface.OnClickListener listener) {
			return setPositiveButton(context.getText(text), listener);
		}

		public Builder setPositiveButton(CharSequence text, DialogInterface.OnClickListener listener) {
			dialog.setButton(DialogInterface.BUTTON_POSITIVE, text, listener);
			return this;
		}

		public Builder setNegativeButton(int text, DialogInterface.OnClickListener listener) {
			return setNegativeButton(context.getText(text), listener);
		}

		public Builder setNegativeButton(CharSequence text, DialogInterface.OnClickListener listener) {
			dialog.setButton(DialogInterface.BUTTON_NEGATIVE, text, listener);
			return this;
		}

		public HtcAlertDialog create() {
			return dialog;
		}
	}
}
