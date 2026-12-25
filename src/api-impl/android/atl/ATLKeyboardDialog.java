// SPDX-License-Identifier: MIT
package android.atl;

import android.R;
import android.app.Dialog;
import android.content.Context;
import android.view.WindowManager;

/** Holds an input method's view in a toolkit window of its own, at the screen's bottom edge. It lives as long as the process. */
public class ATLKeyboardDialog extends Dialog {
	public ATLKeyboardDialog(Context context) {
		super(context, R.style.Theme_InputMethod); // no background of its own
		getWindow().setType(WindowManager.LayoutParams.TYPE_INPUT_METHOD);
	}

	@Override
	protected boolean atlNativeAlert() {
		return true;
	}

	/** Returns the window that shows the decor; no other native of Dialog can take this handle. */
	@Override
	protected native long nativeInit();
	private native void nativePresent(long window);
	private native void nativeHide(long window);

	@Override
	protected void showNative() {
		nativePresent(nativePtr);
	}

	@Override
	protected void closeNative() {
		nativeHide(nativePtr);
	}

	@Override
	public void setTitle(CharSequence title) {}

	@Override
	protected void destroyNative() {}

	@Override
	protected void setCanceledOnTouchOutsideNative(boolean cancel) {}
}
