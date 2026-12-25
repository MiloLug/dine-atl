/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 * Portions Copyright (C) 2007 The Android Open Source Project, from
 * core/java/android/view/inputmethod/InputMethodManager.java at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md.
 */

package android.view.inputmethod;

import android.atl.ATLLoadedApp;
import android.content.Context;
import android.os.Handler;
import android.os.IBinder;
import android.os.ResultReceiver;
import android.view.View;
import android.widget.EditText;

import java.util.ArrayList;
import java.util.List;

/**
 * The keyboard of one app. The toolkit has the keyboard: an {@link EditText} talks to it itself, any other view with an
 * {@link InputConnection} goes through this class's natives, which only gtk has.
 */
public final class InputMethodManager {
	/* Copyright (C) 2007 The Android Open Source Project */
	/** Flag for {@link #showSoftInput}: the user didn't ask for the keyboard. */
	public static final int SHOW_IMPLICIT = 0x0001;
	/** Flag for {@link #showSoftInput}: only an explicit hide closes the keyboard. */
	public static final int SHOW_FORCED = 0x0002;
	/** Flag for {@link #hideSoftInputFromWindow}: keep a keyboard that the user asked for. */
	public static final int HIDE_IMPLICIT_ONLY = 0x0001;
	/** Flag for {@link #hideSoftInputFromWindow}: keep a keyboard shown with {@link #SHOW_FORCED}. */
	public static final int HIDE_NOT_ALWAYS = 0x0002;
	/** Result: the keyboard was shown and stays. */
	public static final int RESULT_UNCHANGED_SHOWN = 0;
	/** Result: the keyboard was hidden and stays. */
	public static final int RESULT_UNCHANGED_HIDDEN = 1;
	/** Result: the keyboard is now shown. */
	public static final int RESULT_SHOWN = 2;
	/** Result: the keyboard is now hidden. */
	public static final int RESULT_HIDDEN = 3;

	// Settings reads it too: the default method is the first
	private final ArrayList<InputMethodInfo> input_method_list = new ArrayList<>();

	private EditText served;       // the field that is typed into
	private View connected;        // or the view with a connection of its own
	private boolean requested;     // a show request stands, whether or not the toolkit shows a keyboard for it
	private boolean explicit;
	private boolean forced;
	private boolean keyboard_up;   // the toolkit shows a keyboard
	private int show_requests;

	// a view that leaves its window without losing Java's focus first, as in a closed one, lets go of the keyboard
	private final View.OnAttachStateChangeListener detach = new View.OnAttachStateChangeListener() {
		@Override
		public void onViewAttachedToWindow(View view) {
		}

		@Override
		public void onViewDetachedFromWindow(View view) {
			if (view == served)
				release(served);
			else if (view == connected)
				endRequest();
		}
	};

	/** The connection stays referenced until {@link #native_disconnect}. */
	private static native boolean native_connect(long widget, InputConnection connection, int input_type);

	/** Asks for an on-screen keyboard for the connected view; returns whether the toolkit took the request. */
	private static native boolean native_show();

	/** Whether the toolkit took the request, at once or later. */
	private static native boolean native_shown();

	private static native void native_disconnect();

	/** Returns the manager of the app that the context belongs to. */
	public static InputMethodManager atlOf(Context context) {
		return context.atl_process_app().input_method;
	}

	private void serve(EditText field) {
		if (connected != null)
			disconnect();
		if (served == field)
			return;
		if (served != null)
			served.removeOnAttachStateChangeListener(detach);
		served = field;
		if (field != null)
			field.addOnAttachStateChangeListener(detach);
	}

	private void disconnect() {
		connected.removeOnAttachStateChangeListener(detach);
		connected = null;
		keyboard_up = false;
		native_disconnect();
	}

	private void request(int flags) {
		show_requests++;
		requested = true;
		if ((flags & SHOW_IMPLICIT) == 0)
			explicit = true;
		if ((flags & SHOW_FORCED) != 0)
			explicit = forced = true;
	}

	private void endRequest() {
		boolean stood = requested;
		requested = explicit = forced = keyboard_up = false;
		if (connected != null)
			disconnect();
		else if (stood && served != null)
			served.atlSetKeyboard(false);
	}

	private void release(EditText field) {
		if (served != field)
			return;
		endRequest();
		serve(null);
	}

	/** Java's focus came to the field. */
	public void atlFocusIn(EditText field) {
		serve(field);
		if (requested)
			keyboard_up = field.atlSetKeyboard(true);
	}

	/** Java's focus left the field. The next one may be another field, so the keyboard waits for the change to end. */
	public void atlFocusOut(final EditText field) {
		if (served != field)
			return;
		new Handler(field.getContext().getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				if (!field.isFocused())
					release(field);
			}
		});
	}

	/** The toolkit's focus came to the field or left it; keyboard: the toolkit's keyboard came with it. */
	public void atlToolkitFocus(EditText field, boolean focused, boolean keyboard) {
		if (!focused) {
			if (served == field && keyboard_up)
				requested = explicit = forced = keyboard_up = false;
			return;
		}
		if (!field.isFocused()) {
			field.requestFocus();
			if (!field.isFocused()) {
				field.atlToolkitFocusRefused();
				return;
			}
		}
		serve(field);
		if (keyboard) {
			if (!requested)
				request(SHOW_IMPLICIT);
			keyboard_up = true;
		}
	}

	/** Returns how many show requests there were: two equal readings had none between them. */
	public int atlShowRequests() {
		return show_requests;
	}

	/** Back: hides the keyboard if one is up, and returns whether one was. */
	public boolean atlHideKeyboard() {
		if (!keyboard_up && (connected == null || !native_shown()))
			return false;
		endRequest();
		return true;
	}

	public boolean showSoftInput(View view, int flags) {
		if (view == null)
			return false;
		if (view instanceof EditText) {
			EditText field = (EditText)view;
			serve(field);
			request(flags);
			keyboard_up = field.atlSetKeyboard(true);
			return true;
		}
		if (view != connected) {
			EditorInfo info = new EditorInfo();
			info.packageName = view.getContext().getPackageName();
			info.fieldId = view.getId();
			InputConnection connection = view.onCreateInputConnection(info);
			if (connection == null)
				return false;
			boolean in_window = native_connect(view.widget, connection, info.inputType);
			if (connected != null)
				connected.removeOnAttachStateChangeListener(detach);
			else if (requested && served != null)
				served.atlSetKeyboard(false);
			connected = null;
			if (!in_window)
				return false;
			connected = view;
			view.addOnAttachStateChangeListener(detach);
		}
		request(flags);
		keyboard_up = native_show();
		return keyboard_up;
	}

	public boolean showSoftInput(View view, int flags, ResultReceiver resultReceiver) {
		boolean was = requested;
		boolean shown = showSoftInput(view, flags);
		if (resultReceiver != null && shown)
			resultReceiver.send(was ? RESULT_UNCHANGED_SHOWN : RESULT_SHOWN, null);
		return shown;
	}

	/** Ends the show request that stands; the token is AOSP's and says nothing here. */
	public boolean hideSoftInputFromWindow(IBinder windowToken, int flags) {
		if (!requested)
			return false;
		// InputMethodManagerService.hideCurrentInputLocked's two refusals
		if ((flags & HIDE_IMPLICIT_ONLY) != 0 && explicit)
			return false;
		if ((flags & HIDE_NOT_ALWAYS) != 0 && forced)
			return false;
		endRequest();
		return true;
	}

	public boolean hideSoftInputFromWindow(IBinder windowToken, int flags, ResultReceiver resultReceiver) {
		boolean hidden = hideSoftInputFromWindow(windowToken, flags);
		if (resultReceiver != null)
			resultReceiver.send(hidden ? RESULT_HIDDEN : requested ? RESULT_UNCHANGED_SHOWN : RESULT_UNCHANGED_HIDDEN, null);
		return hidden;
	}

	public void toggleSoftInput(int showFlags, int hideFlags) {
		if (requested)
			hideSoftInputFromWindow(null, hideFlags);
		else if (served != null && served.isFocused())
			showSoftInput(served, showFlags);
	}

	public void toggleSoftInputFromWindow(IBinder windowToken, int showFlags, int hideFlags) {
		toggleSoftInput(showFlags, hideFlags);
	}

	public void restartInput(View view) {
		if (view instanceof EditText)
			((EditText)view).atlSendConfig();
	}

	public boolean isActive(View view) {
		return view != null && (view == connected || view == served && connected == null && served.isFocused());
	}

	public boolean isActive() {
		return served != null || connected != null;
	}

	public boolean isAcceptingText() {
		return isActive();
	}

	public boolean isFullscreenMode() {
		return false;
	}

	public List<InputMethodInfo> getInputMethodList() {
		return input_method_list;
	}

	public List<InputMethodInfo> getEnabledInputMethodList() {
		return input_method_list;
	}

	public InputMethodSubtype getCurrentInputMethodSubtype() {
		return new InputMethodSubtype();
	}

	/** Does nothing: no input method follows the selection. */
	public void updateSelection(View view, int selStart, int selEnd, int candidatesStart, int candidatesEnd) {
	}
}
