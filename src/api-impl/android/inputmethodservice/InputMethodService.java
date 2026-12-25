/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from
 * core/java/android/inputmethodservice/InputMethodService.java at android-17.0.0_r2, Apache License 2.0;
 * see licensing/AOSP.md.
 */
package android.inputmethodservice;

import android.app.ActivityThread;
import android.app.Dialog;
import android.atl.ATLKeyboardDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Region;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputBinding;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/** A keyboard app as the desktop's on-screen keyboard: {@link #launch_keyboard} stands in for the
 * input method manager service, the compositor's active text field for the client. */
public class InputMethodService extends AbstractInputMethodService {
	private final DesktopInputConnection connection = new DesktopInputConnection();
	private boolean layerShell;
	private LayoutInflater inflater;
	private Dialog window;
	private FrameLayout candidatesFrame;
	private FrameLayout inputFrame;
	private View inputView;
	private InputBinding binding;
	private EditorInfo editorInfo;
	private boolean initialized;
	private boolean viewsCreated;
	private boolean inputStarted;
	private boolean inputViewStarted;
	private boolean candidatesViewStarted;
	private boolean showInputRequested;
	private boolean lastShowInputRequested;
	private boolean windowConfigured;
	private boolean decorViewVisible;
	private boolean inputViewShown;
	private int candidatesVisibility;

	// calls atlActiveChanged; false: the desktop has no text fields for us
	private native boolean nativeStart();
	private native void nativeHideHost();
	private native void nativeSetVisible(boolean visible);
	// each null or 0 for none; the lengths and the cursor in bytes
	static native void nativeSend(byte[] commit, byte[] preedit, int cursor, int before, int after);
	// false: no virtual keyboard, or it has no such key
	static native boolean nativeSendKey(int keyCode, int metaState, boolean down);

	/** @hide ATLKeyboardViewer: the life that the system gives an input method, up to its shown input view */
	public void launch_keyboard(boolean layerShell) {
		this.layerShell = layerShell;
		Context app = ActivityThread.currentApplication();
		int theme = Resources.selectSystemTheme(0, app.getApplicationInfo().targetSdkVersion,
		                                        android.R.style.Theme_InputMethod,
		                                        android.R.style.Theme_Holo_InputMethod,
		                                        android.R.style.Theme_DeviceDefault_InputMethod,
		                                        android.R.style.Theme_DeviceDefault_InputMethod);
		attachBaseContext(new ContextThemeWrapper(app, theme));
		onCreate();
		onCreateInputMethodInterface(); // as onBind: keyboards set up state in it
		binding = new InputBinding(connection, null, -1, -1); // another program's text field: no uid to tell
		onBindInput();
		startInput(connection.editorInfo(), false);
		showWindow(true);
		if (layerShell)
			nativeHideHost();
		if (nativeStart() && layerShell)
			nativeSetVisible(false); // until a text field asks
	}

	// from C: the compositor's done event; null text: the field doesn't tell its text
	private void atlActiveChanged(boolean active, boolean changed, byte[] text, int cursor, int anchor) {
		if (changed)
			connection.dropComposing();
		connection.setSurroundingText(text, cursor, anchor);
		if (!changed)
			return;
		if (active) {
			startInput(connection.editorInfo(), false);
			showWindow(true);
		} else if (layerShell) { // the ordinary window has no other way back
			finishInput();
		}
		if (layerShell)
			nativeSetVisible(active);
	}

	@Override
	public void onCreate() {
		super.onCreate();
		inflater = (LayoutInflater)getSystemService(Context.LAYOUT_INFLATER_SERVICE);
		window = layerShell ? new ATLKeyboardDialog(this) : new Dialog(this);
		WindowManager.LayoutParams lp = window.getWindow().getAttributes();
		lp.type = WindowManager.LayoutParams.TYPE_INPUT_METHOD;
		lp.setTitle("InputMethod");
		lp.gravity = Gravity.BOTTOM;
		lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
		lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
		window.getWindow().setAttributes(lp);
		window.getWindow().setFlags(
		    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
		    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
		        | WindowManager.LayoutParams.FLAG_DIM_BEHIND);
		initViews();
	}

	// AOSP's layout/input_method.xml without the fullscreen editor
	private void initViews() {
		initialized = false;
		viewsCreated = false;
		showInputRequested = false;
		windowConfigured = false;
		LinearLayout root = new LinearLayout(this);
		root.setOrientation(LinearLayout.VERTICAL);
		candidatesFrame = new FrameLayout(this);
		candidatesFrame.setId(android.R.id.candidatesArea);
		inputFrame = new FrameLayout(this);
		inputFrame.setId(android.R.id.inputArea);
		for (FrameLayout frame : new FrameLayout[] {candidatesFrame, inputFrame})
			root.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		window.setContentView(root);
		inputView = null;
		inputViewShown = false;
		candidatesVisibility = getCandidatesHiddenVisibility();
		candidatesFrame.setVisibility(candidatesVisibility);
		inputFrame.setVisibility(View.GONE);
	}

	private void initialize() {
		if (!initialized) {
			initialized = true;
			onInitializeInterface();
		}
	}

	public void onInitializeInterface() {}

	@Override
	public void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		boolean visible = decorViewVisible;
		boolean showingInput = showInputRequested;
		initViews();
		inputViewStarted = false;
		candidatesViewStarted = false;
		if (inputStarted)
			startInput(editorInfo, true);
		if (visible) {
			if (showingInput)
				showWindow(true);
			else if (candidatesVisibility == View.VISIBLE)
				showWindow(false);
			else
				hideWindow();
		}
	}

	private void finishViews(boolean finishingInput) {
		if (inputViewStarted)
			onFinishInputView(finishingInput);
		else if (candidatesViewStarted)
			onFinishCandidatesView(finishingInput);
		inputViewStarted = false;
		candidatesViewStarted = false;
	}

	private void finishInput() {
		finishViews(true);
		if (inputStarted)
			onFinishInput();
		inputStarted = false;
	}

	private void startInput(EditorInfo info, boolean restarting) {
		if (!restarting)
			finishInput();
		inputStarted = true;
		editorInfo = info;
		initialize();
		onStartInput(info, restarting);
		if (!decorViewVisible)
			return;
		if (showInputRequested) {
			inputViewStarted = true;
			onStartInputView(info, restarting);
		} else if (candidatesVisibility == View.VISIBLE) {
			candidatesViewStarted = true;
			onStartCandidatesView(info, restarting);
		}
	}

	public void showWindow(boolean showInput) {
		boolean wasVisible = decorViewVisible;
		decorViewVisible = true;
		if (inputStarted && showInput)
			showInputRequested = true;
		initialize();
		updateFullscreenMode();
		updateInputViewShown();
		if (!viewsCreated) {
			viewsCreated = true;
			View view = onCreateCandidatesView();
			if (view != null)
				setCandidatesView(view);
		}
		if (showInputRequested) {
			if (!inputViewStarted) {
				inputViewStarted = true;
				onStartInputView(editorInfo, false);
			}
		} else if (!candidatesViewStarted) {
			candidatesViewStarted = true;
			onStartCandidatesView(editorInfo, false);
		}
		onWindowShown();
		if (!wasVisible)
			window.show();
	}

	public void hideWindow() {
		finishViews(false);
		if (decorViewVisible) {
			window.hide();
			decorViewVisible = false;
			onWindowHidden();
		}
		updateFullscreenMode();
	}

	public void onWindowShown() {}

	public void onWindowHidden() {}

	public AbstractInputMethodImpl onCreateInputMethodInterface() {
		return new InputMethodImpl();
	}

	// no input method manager service binds
	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}

	public LayoutInflater getLayoutInflater() {
		return inflater;
	}

	public Dialog getWindow() {
		return window;
	}

	public int getMaxWidth() {
		return ((WindowManager)getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getWidth();
	}

	public InputBinding getCurrentInputBinding() {
		return binding;
	}

	public InputConnection getCurrentInputConnection() {
		return binding != null ? connection : null;
	}

	public boolean getCurrentInputStarted() {
		return inputStarted;
	}

	public EditorInfo getCurrentInputEditorInfo() {
		return editorInfo;
	}

	// no fullscreen mode: it edits the client's extracted text, which the desktop doesn't tell
	public void updateFullscreenMode() {
		if (windowConfigured && lastShowInputRequested == showInputRequested)
			return;
		windowConfigured = true;
		lastShowInputRequested = showInputRequested;
		onConfigureWindow(window.getWindow(), false, !showInputRequested);
	}

	public boolean isFullscreenMode() {
		return false;
	}

	public void onConfigureWindow(Window win, boolean isFullscreen, boolean isCandidatesOnly) {
		window.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
		                             isFullscreen ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT);
	}

	public void onComputeInsets(Insets outInsets) {
		int[] loc = new int[2];
		if (inputFrame.getVisibility() == View.VISIBLE)
			inputFrame.getLocationInWindow(loc);
		else
			loc[1] = window.getWindow().getDecorView().getHeight();
		outInsets.contentTopInsets = isFullscreenMode() ? window.getWindow().getDecorView().getHeight() : loc[1];
		if (candidatesFrame.getVisibility() == View.VISIBLE)
			candidatesFrame.getLocationInWindow(loc);
		outInsets.visibleTopInsets = loc[1];
		outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE;
		outInsets.touchableRegion.setEmpty();
	}

	public void updateInputViewShown() {
		boolean shown = showInputRequested && onEvaluateInputViewShown();
		if (inputViewShown == shown || !decorViewVisible)
			return;
		inputViewShown = shown;
		inputFrame.setVisibility(shown ? View.VISIBLE : View.GONE);
		if (inputView == null) {
			initialize();
			View view = onCreateInputView();
			if (view != null)
				setInputView(view);
		}
	}

	public boolean isInputViewShown() {
		return inputViewShown && decorViewVisible;
	}

	// AOSP's asks for a hardware keyboard; whoever launches the on-screen one wants it anyway
	public boolean onEvaluateInputViewShown() {
		return true;
	}

	public void setCandidatesViewShown(boolean shown) {
		int visibility = shown ? View.VISIBLE : getCandidatesHiddenVisibility();
		if (candidatesVisibility != visibility) {
			candidatesFrame.setVisibility(visibility);
			candidatesVisibility = visibility;
		}
		if (!showInputRequested && decorViewVisible != shown) {
			if (shown)
				showWindow(false);
			else
				hideWindow();
		}
	}

	public int getCandidatesHiddenVisibility() {
		return View.INVISIBLE;
	}

	// as Android without a status bar
	public void showStatusIcon(int iconResId) {}

	public void hideStatusIcon() {}

	public void setCandidatesView(View view) {
		setFrameView(candidatesFrame, view);
	}

	public void setInputView(View view) {
		setFrameView(inputFrame, view);
		inputView = view;
	}

	private static void setFrameView(FrameLayout frame, View view) {
		frame.removeAllViews();
		frame.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
	}

	public View onCreateCandidatesView() {
		return null;
	}

	public View onCreateInputView() {
		return null;
	}

	public void onBindInput() {}

	public void onStartInput(EditorInfo attribute, boolean restarting) {}

	public void onStartInputView(EditorInfo info, boolean restarting) {}

	public void onFinishInputView(boolean finishingInput) {
		if (!finishingInput)
			finishComposing();
	}

	public void onStartCandidatesView(EditorInfo info, boolean restarting) {}

	public void onFinishCandidatesView(boolean finishingInput) {
		if (!finishingInput)
			finishComposing();
	}

	public void onFinishInput() {
		finishComposing();
	}

	private void finishComposing() {
		InputConnection ic = getCurrentInputConnection();
		if (ic != null)
			ic.finishComposingText();
	}

	public void requestHideSelf(int flags) {
		if (layerShell)
			nativeSetVisible(false);
		else
			hideWindow();
	}

	public void sendDownUpKeyEvents(int keyEventCode) {
		InputConnection ic = getCurrentInputConnection();
		if (ic == null)
			return;
		long eventTime = SystemClock.uptimeMillis();
		int flags = KeyEvent.FLAG_SOFT_KEYBOARD | KeyEvent.FLAG_KEEP_TOUCH_MODE;
		ic.sendKeyEvent(new KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyEventCode, 0, 0,
		                             KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags));
		ic.sendKeyEvent(new KeyEvent(eventTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyEventCode, 0, 0,
		                             KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags));
	}

	public boolean sendDefaultEditorAction(boolean fromEnterKey) {
		EditorInfo info = getCurrentInputEditorInfo();
		if (info == null
		    || (fromEnterKey && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0)
		    || (info.imeOptions & EditorInfo.IME_MASK_ACTION) == EditorInfo.IME_ACTION_NONE)
			return false;
		InputConnection ic = getCurrentInputConnection();
		if (ic != null)
			ic.performEditorAction(info.imeOptions & EditorInfo.IME_MASK_ACTION);
		return true;
	}

	public void sendKeyChar(char charCode) {
		if (charCode == '\n') {
			if (!sendDefaultEditorAction(true))
				sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
		} else if (charCode >= '0' && charCode <= '9') {
			sendDownUpKeyEvents(charCode - '0' + KeyEvent.KEYCODE_0);
		} else {
			InputConnection ic = getCurrentInputConnection();
			if (ic != null)
				ic.commitText(String.valueOf(charCode), 1);
		}
	}

	public class InputMethodImpl extends AbstractInputMethodImpl {
	}

	public static final class Insets {
		public static final int TOUCHABLE_INSETS_FRAME = 0;
		public static final int TOUCHABLE_INSETS_CONTENT = 1;
		public static final int TOUCHABLE_INSETS_VISIBLE = 2;
		public static final int TOUCHABLE_INSETS_REGION = 3;

		public int contentTopInsets;
		public int visibleTopInsets;
		public final Region touchableRegion = new Region();
		public int touchableInsets;
	}
}
