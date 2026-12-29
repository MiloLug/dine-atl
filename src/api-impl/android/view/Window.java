/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 *
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/view/Window.java, core/java/android/view/ViewRootImpl.java and
 * core/java/com/android/internal/policy/PhoneWindow.java at android-security-10.0.0_r75, Apache
 * License 2.0; see licensing/AOSP.md.
 */

package android.view;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.transition.Transition;
import android.util.AndroidRuntimeException;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.WindowInsets.Type;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.Toolbar;

import com.android.internal.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static android.view.WindowManager.LayoutParams.*;

/**
 * An activity's, a dialog's or an added view's window: AOSP's Window, PhoneWindow and DecorView, and the
 * window's part of ViewRootImpl. An activity's fills the app's toolkit window. The others are in the
 * registry of src/shared/windows.c, which orders, places and shows them.
 */
public class Window {
	private static final String TAG = "Window";

	public static final int FEATURE_OPTIONS_PANEL = 0;
	public static final int FEATURE_NO_TITLE = 1;
	public static final int FEATURE_PROGRESS = 2;
	public static final int FEATURE_LEFT_ICON = 3;
	public static final int FEATURE_RIGHT_ICON = 4;
	public static final int FEATURE_INDETERMINATE_PROGRESS = 5;
	public static final int FEATURE_CONTEXT_MENU = 6;
	public static final int FEATURE_CUSTOM_TITLE = 7;
	public static final int FEATURE_ACTION_BAR = 8;
	public static final int FEATURE_ACTION_BAR_OVERLAY = 9;
	public static final int FEATURE_ACTION_MODE_OVERLAY = 10;
	public static final int FEATURE_SWIPE_TO_DISMISS = 11;
	public static final int FEATURE_CONTENT_TRANSITIONS = 12;
	public static final int FEATURE_ACTIVITY_TRANSITIONS = 13;
	public static final int FEATURE_MAX = FEATURE_ACTIVITY_TRANSITIONS;

	@Deprecated
	protected static final int DEFAULT_FEATURES = 1 << FEATURE_OPTIONS_PANEL | 1 << FEATURE_CONTEXT_MENU;

	public static final int ID_ANDROID_CONTENT = R.id.content;

	private static final int CUSTOM_TITLE_COMPATIBLE_FEATURES = DEFAULT_FEATURES | 1 << FEATURE_CUSTOM_TITLE | 1 << FEATURE_CONTENT_TRANSITIONS
	    | 1 << FEATURE_ACTIVITY_TRANSITIONS | 1 << FEATURE_ACTION_MODE_OVERLAY;

	// src/shared reads these three by name, and writes native_window
	private Context context;
	private final Window.Callback creator;
	private ViewGroup decorView; // null for a view that WindowManager.addView got

	/** The app's toolkit window (struct ui_window *). */
	public long native_window;

	final Token token = new Token(this);
	final KeyEvent.DispatcherState key_dispatcher_state = new KeyEvent.DispatcherState();
	/** Made by the first attach of the root. */
	public ViewTreeObserver view_tree_observer;
	/** The last insets the root got. */
	WindowInsets rootInsets = new WindowInsets();

	/** What the window shows: the decor, or the view that WindowManager.addView got. */
	private final View root;
	private final Handler handler;
	private final WindowManager.LayoutParams attributes = new WindowManager.LayoutParams();
	private Window.Callback callback;

	private Activity owner;
	private Window panel_parent;
	private long subwindow; // struct atl_subwindow *, 0 for an activity's window; guarded by token
	private boolean visible, was_visible;

	private boolean theme_read, reading_theme, content_set;
	private int features;
	private int forced_flags;
	private boolean background_set, dim_set, soft_input_set, status_color_set, navigation_color_set;
	private int status_color = Color.BLACK, navigation_color = Color.BLACK;
	private final TypedValue min_width_major = new TypedValue(), min_width_minor = new TypedValue();
	private CharSequence title;
	private WindowManager window_manager;
	private Toolbar action_bar;
	private boolean close_on_touch_outside, close_on_touch_outside_set;
	private Transition enter_transition, shared_enter_transition, shared_exit_transition, shared_reenter_transition;

	private final InsetsController insets_controller = new InsetsController(this);
	private boolean fits_system_windows = true;
	private int system_ui, dispatched_system_ui;
	private Rect background_padding = new Rect();
	private boolean system_ui_posted, insets_posted, insets_forced, layout_posted;

	private int keep_screen_on_views;
	private final List<View> exclusion_views = new ArrayList<>();
	private int[] exclusion_rects = {};

	private final Rect frame = new Rect();
	private int adjust; // SOFT_INPUT_ADJUST_*, unspecified until the first layout or show resolves it
	private int wanted_adjust; // what adjust becomes
	private boolean adjust_changed; // since the last layout
	private boolean adjust_by_views; // unspecified at the first layout: as AOSP, views decide again even after a setSoftInputMode
	private int pan;
	private boolean soft_input_pending;

	/** creator: the Activity or the Dialog that makes its window. */
	public Window(Context context, Window.Callback creator) {
		this.context = context;
		this.creator = creator;
		callback = creator;
		if (creator instanceof Activity)
			owner = (Activity)creator;
		handler = new Handler(context.getMainLooper());
		features = getDefaultFeatures(context);
		decorView = new FrameLayout(context);
		decorView.setId(ID_ANDROID_CONTENT);
		decorView.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
		root = decorView;
		root.decor_window = this;
		root.assignParent(new RootParent(root));
	}

	private Window(Context context, View view, WindowManager.LayoutParams params) {
		this.context = context;
		creator = null;
		handler = new Handler(context.getMainLooper());
		attributes.copyFrom(params);
		theme_read = true;
		root = view;
	}

	@Override
	protected void finalize() throws Throwable {
		try {
			atlFreeSubwindow();
		} finally {
			super.finalize();
		}
	}

	/** Stands for the window where AOSP has a window token. */
	public static final class Token extends Binder {
		final Window window;

		private Token(Window window) {
			this.window = window;
		}
	}

	boolean isActivity() {
		return creator instanceof Activity;
	}

	public void set_native_window(long native_window) {
		this.native_window = native_window;
		if (view_tree_observer != null)
			view_tree_observer.atlSetWindow(native_window);
	}

	public Context getContext() {
		return context;
	}

	public final Window.Callback getCallback() {
		return callback;
	}

	public void setCallback(Window.Callback callback) {
		this.callback = callback;
	}

	public WindowManager getWindowManager() {
		if (window_manager == null)
			window_manager = new WindowManagerImpl(context, this);
		return window_manager;
	}

	public View getDecorView() {
		readTheme();
		return root;
	}

	/** Returns null until the theme is read, as AOSP's until it makes the decor. */
	public View peekDecorView() {
		return theme_read ? root : null;
	}

	public void setContentView(View view) {
		readTheme();
		decorView.removeAllViews();
		ViewGroup.LayoutParams params = view.getLayoutParams();
		if (params == null)
			params = new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
		decorView.addView(view, params);
		content_set = true;
		requestInsets();
	}

	public View findViewById(int id) {
		View view = getDecorView().findViewById(id);
		if (view != null || id != R.id.action_bar)
			return view;
		// ActionBar has no view here; callers cast this one without a check
		if (action_bar == null)
			action_bar = new Toolbar(context);
		return action_bar;
	}

	public View getCurrentFocus() {
		return root.findFocus();
	}

	public boolean superDispatchKeyEvent(KeyEvent event) {
		return root.dispatchKeyEvent(event);
	}

	public boolean superDispatchTouchEvent(MotionEvent event) {
		return root.dispatchTouchEvent(event);
	}

	public void setTitle(CharSequence title) {
		this.title = title;
		if (isActivity())
			set_title(title != null ? title.toString() : "");
	}

	/* Copyright (C) 2006 The Android Open Source Project: getDefaultFeatures to removeFeature */
	public static int getDefaultFeatures(Context context) {
		int features = 0;
		if (context.getResources().getBoolean(R.bool.config_defaultWindowFeatureOptionsPanel))
			features |= 1 << FEATURE_OPTIONS_PANEL;
		if (context.getResources().getBoolean(R.bool.config_defaultWindowFeatureContextMenu))
			features |= 1 << FEATURE_CONTEXT_MENU;
		return features;
	}

	protected final int getFeatures() {
		return features;
	}

	public boolean hasFeature(int feature) {
		return (features & 1 << feature) != 0;
	}

	public boolean requestFeature(int featureId) {
		if (content_set)
			throw new AndroidRuntimeException("requestFeature() must be called before adding content");
		int newFeatures = features | 1 << featureId;
		if ((newFeatures & 1 << FEATURE_CUSTOM_TITLE) != 0 && (newFeatures & ~CUSTOM_TITLE_COMPATIBLE_FEATURES) != 0)
			throw new AndroidRuntimeException("You cannot combine custom titles with other title features");
		if (hasFeature(FEATURE_NO_TITLE) && featureId == FEATURE_ACTION_BAR)
			return false; // Ignore. No title dominates.
		if (hasFeature(FEATURE_ACTION_BAR) && featureId == FEATURE_NO_TITLE)
			removeFeature(FEATURE_ACTION_BAR);
		if (hasFeature(FEATURE_ACTION_BAR) && featureId == FEATURE_SWIPE_TO_DISMISS || hasFeature(FEATURE_SWIPE_TO_DISMISS) && featureId == FEATURE_ACTION_BAR)
			throw new AndroidRuntimeException("You cannot combine swipe dismissal and the action bar.");
		if (featureId == FEATURE_INDETERMINATE_PROGRESS && context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH))
			throw new AndroidRuntimeException("You cannot use indeterminate progress on a watch.");
		features |= 1 << featureId;
		return true;
	}

	protected void removeFeature(int featureId) {
		features &= ~(1 << featureId);
	}

	/* Copyright (C) 2006 The Android Open Source Project: PhoneWindow.generateLayout without its frame
	 * layouts; what the app set before is kept */
	private void readTheme() {
		if (theme_read)
			return;
		theme_read = reading_theme = true;
		TypedArray a = context.obtainStyledAttributes(R.styleable.Window);
		boolean floating = a.getBoolean(R.styleable.Window_windowIsFloating, false);
		if (floating) {
			attributes.width = attributes.height = WRAP_CONTENT;
			themeFlag(FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_INSET_DECOR, false);
		} else {
			themeFlag(FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_INSET_DECOR, true);
		}

		if (a.getBoolean(R.styleable.Window_windowNoTitle, false))
			requestFeature(FEATURE_NO_TITLE);
		else if (a.getBoolean(R.styleable.Window_windowActionBar, false))
			requestFeature(FEATURE_ACTION_BAR);
		if (a.getBoolean(R.styleable.Window_windowActionBarOverlay, false))
			requestFeature(FEATURE_ACTION_BAR_OVERLAY);
		if (a.getBoolean(R.styleable.Window_windowActionModeOverlay, false))
			requestFeature(FEATURE_ACTION_MODE_OVERLAY);
		if (a.getBoolean(R.styleable.Window_windowContentTransitions, false))
			requestFeature(FEATURE_CONTENT_TRANSITIONS);
		if (a.getBoolean(R.styleable.Window_windowActivityTransitions, false))
			requestFeature(FEATURE_ACTIVITY_TRANSITIONS);

		if (a.getBoolean(R.styleable.Window_windowFullscreen, false))
			themeFlag(FLAG_FULLSCREEN, true);
		if (a.getBoolean(R.styleable.Window_windowTranslucentStatus, false))
			themeFlag(FLAG_TRANSLUCENT_STATUS, true);
		if (a.getBoolean(R.styleable.Window_windowTranslucentNavigation, false))
			themeFlag(FLAG_TRANSLUCENT_NAVIGATION, true);
		if (a.getBoolean(R.styleable.Window_windowShowWallpaper, false))
			themeFlag(FLAG_SHOW_WALLPAPER, true);
		int target = context.getApplicationInfo().targetSdkVersion;
		if (a.getBoolean(R.styleable.Window_windowEnableSplitTouch, target >= Build.VERSION_CODES.HONEYCOMB))
			themeFlag(FLAG_SPLIT_TOUCH, true);
		if (!floating && target >= Build.VERSION_CODES.LOLLIPOP && a.getBoolean(R.styleable.Window_windowDrawsSystemBarBackgrounds, false))
			themeFlag(FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS, true);

		a.getValue(R.styleable.Window_windowMinWidthMajor, min_width_major);
		a.getValue(R.styleable.Window_windowMinWidthMinor, min_width_minor);
		if (!status_color_set)
			status_color = a.getColor(R.styleable.Window_statusBarColor, Color.BLACK);
		if (!navigation_color_set)
			navigation_color = a.getColor(R.styleable.Window_navigationBarColor, Color.BLACK);
		if (a.getBoolean(R.styleable.Window_windowLightStatusBar, false))
			root.setSystemUiVisibility(root.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
		if (a.getBoolean(R.styleable.Window_windowLightNavigationBar, false))
			root.setSystemUiVisibility(root.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
		if (attributes.layoutInDisplayCutoutMode == LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT)
			attributes.layoutInDisplayCutoutMode = a.getInt(R.styleable.Window_windowLayoutInDisplayCutoutMode, LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT);
		if (target >= Build.VERSION_CODES.HONEYCOMB && a.getBoolean(R.styleable.Window_windowCloseOnTouchOutside, false))
			setCloseOnTouchOutsideIfNotSet(true);
		if (!soft_input_set)
			attributes.softInputMode = a.getInt(R.styleable.Window_windowSoftInputMode, attributes.softInputMode);
		if (a.getBoolean(R.styleable.Window_backgroundDimEnabled, floating)) {
			themeFlag(FLAG_DIM_BEHIND, true);
			if (!dim_set)
				attributes.dimAmount = a.getFloat(R.styleable.Window_backgroundDimAmount, 0.5f);
		}
		if (attributes.windowAnimations == 0)
			attributes.windowAnimations = a.getResourceId(R.styleable.Window_windowAnimationStyle, 0);
		if (!background_set && a.hasValue(R.styleable.Window_windowBackground))
			setRootBackground(a.getDrawable(R.styleable.Window_windowBackground));
		a.recycle();
		reading_theme = false;
		attributesChanged();
	}

	private void themeFlag(int flags, boolean set) {
		flags &= ~forced_flags;
		attributes.flags = set ? attributes.flags | flags : attributes.flags & ~flags;
	}

	public void setBackgroundDrawable(Drawable drawable) {
		background_set = true;
		setRootBackground(drawable);
		sendFrame();
	}

	public void setBackgroundDrawableResource(int resId) {
		setBackgroundDrawable(resId != 0 ? context.getDrawable(resId) : null);
	}

	// The background's padding goes with it. The root is also the app's content view: any other padding is the app's.
	private void setRootBackground(Drawable drawable) {
		boolean relative = root.isPaddingRelative();
		int start = relative ? root.getPaddingStart() : root.getPaddingLeft(), top = root.getPaddingTop();
		int end = relative ? root.getPaddingEnd() : root.getPaddingRight(), bottom = root.getPaddingBottom();
		root.setBackground(drawable); // takes the drawable's padding, zeros too
		Rect padding = new Rect();
		if (drawable == null || !drawable.getPadding(padding))
			padding.setEmpty();
		if (!padding.equals(background_padding))
			root.setPadding(padding.left, padding.top, padding.right, padding.bottom);
		else if (relative)
			root.setPaddingRelative(start, top, end, bottom);
		else
			root.setPadding(start, top, end, bottom);
		background_padding = padding;
		if (isActivity() && native_window != 0)
			clear_background(native_window);
	}

	/** Returns the live object: a change to it counts from the next setAttributes on. */
	public WindowManager.LayoutParams getAttributes() {
		return attributes;
	}

	public void setAttributes(WindowManager.LayoutParams params) {
		attributes.copyFrom(params);
		attributesChanged();
	}

	public void addFlags(int flags) {
		setFlags(flags, flags);
	}

	public void clearFlags(int flags) {
		setFlags(0, flags);
	}

	public void setFlags(int flags, int mask) {
		attributes.flags = attributes.flags & ~mask | flags & mask;
		forced_flags |= mask;
		attributesChanged();
	}

	public void setLayout(int width, int height) {
		attributes.width = width;
		attributes.height = height;
		attributesChanged();
	}

	public void setGravity(int gravity) {
		attributes.gravity = gravity;
		attributesChanged();
	}

	public void setType(int type) {
		attributes.type = type;
		attributesChanged();
	}

	public void setFormat(int format) {
		attributes.format = format != PixelFormat.UNKNOWN ? format : PixelFormat.OPAQUE;
		attributesChanged();
	}

	public void setDimAmount(float amount) {
		attributes.dimAmount = amount;
		dim_set = true;
		attributesChanged();
	}

	public void setSoftInputMode(int mode) {
		soft_input_set = mode != SOFT_INPUT_STATE_UNSPECIFIED;
		if (soft_input_set)
			attributes.softInputMode = mode;
		attributesChanged();
	}

	/** Kept in the attributes; windows aren't animated. */
	public void setWindowAnimations(int resId) {
		attributes.windowAnimations = resId;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	void adjustLayoutParams(WindowManager.LayoutParams params) {
		boolean system = params.type >= FIRST_SYSTEM_WINDOW && params.type <= LAST_SYSTEM_WINDOW;
		if (params.token == null && !system)
			params.token = token;
		if (params.packageName == null)
			params.packageName = context.getPackageName();
	}

	// what the host and the registry take of the attributes
	private void attributesChanged() {
		if (reading_theme)
			return;
		int mode = attributes.softInputMode & SOFT_INPUT_MASK_ADJUST;
		if (mode != SOFT_INPUT_ADJUST_UNSPECIFIED)
			setAdjust(mode);
		insets_controller.setFlags(system_ui, attributes.flags);
		sendLayout();
		sendState();
		if (visible)
			postInsets(false);
	}

	private boolean joined() {
		return isActivity() || subwindow != 0;
	}

	private void sendLayout() {
		if (subwindow != 0)
			set_layout(subwindow, attributes.type, attributes.flags, attributes.gravity, attributes.x, attributes.y, attributes.width, attributes.height,
			    minWidth(), attributes.dimAmount);
	}

	/* Copyright (C) 2006 The Android Open Source Project: DecorView.onMeasure's */
	private int minWidth() {
		DisplayMetrics metrics = context.getResources().getDisplayMetrics();
		TypedValue value = metrics.widthPixels < metrics.heightPixels ? min_width_minor : min_width_major;
		if (value.type == TypedValue.TYPE_DIMENSION)
			return (int)value.getDimension(metrics);
		if (value.type == TypedValue.TYPE_FRACTION)
			return (int)value.getFraction(metrics.widthPixels, metrics.widthPixels);
		return 0;
	}

	private void sendState() {
		if (!joined())
			return;
		sendFrame();
		sendKeepScreenOn();
		set_screen_brightness(subwindow, attributes.screenBrightness);
		set_soft_input(subwindow, adjust, pan);
	}

	private void sendKeepScreenOn() {
		if (joined())
			set_keep_screen_on(subwindow, keep_screen_on_views > 0 || (attributes.flags & FLAG_KEEP_SCREEN_ON) != 0);
	}

	void barsChanged() {
		sendFrame();
		if (visible)
			postInsets(false);
	}

	private void sendFrame() {
		if (!joined() || reading_theme)
			return;
		boolean fullscreen = insets_controller.hides(Type.statusBars());
		int cutout = attributes.layoutInDisplayCutoutMode;
		boolean under_status_bar = !fits_system_windows || (attributes.flags & FLAG_LAYOUT_NO_LIMITS) != 0 || (system_ui & View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN) != 0;
		// 3: LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS, which API 30 added
		boolean cover_top = under_status_bar ? cutout != LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
		    : fullscreen && (cutout == LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES || cutout == 3);
		set_frame(subwindow, (attributes.flags & FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS) != 0, status_color, insets_controller.lightStatusBar(), fullscreen, cover_top,
		    insets_controller.hides(Type.navigationBars()), insets_controller.immersive(), backgroundColor(), themeColor(R.attr.textColorPrimary));
	}

	private int backgroundColor() {
		Drawable background = root.getBackground();
		if (background instanceof ColorDrawable)
			return ((ColorDrawable)background).getColor();
		return themeColor(R.attr.colorBackground);
	}

	/** 0 for a theme without the color, or whose value for it is none. */
	private int themeColor(int attr) {
		TypedArray a = context.obtainStyledAttributes(new int[] {attr});
		try {
			return a.getColor(0, 0);
		} catch (RuntimeException e) { // only a hint for the host: the app must not end of it
			return 0;
		} finally {
			a.recycle();
		}
	}

	public int getStatusBarColor() {
		return status_color;
	}

	public void setStatusBarColor(int color) {
		status_color = color;
		status_color_set = true;
		sendFrame();
	}

	public int getNavigationBarColor() {
		return navigation_color;
	}

	/** Kept only: the host's navigation bar has no color. */
	public void setNavigationBarColor(int color) {
		navigation_color = color;
		navigation_color_set = true;
	}

	/** Does nothing: the host draws no scrim behind its bars. */
	public void setStatusBarContrastEnforced(boolean ensureContrast) {}

	/** Does nothing: the host draws no scrim behind its bars. */
	public void setNavigationBarContrastEnforced(boolean enforceContrast) {}

	public void setDecorFitsSystemWindows(boolean decorFitsSystemWindows) {
		if (fits_system_windows == decorFitsSystemWindows)
			return;
		fits_system_windows = decorFitsSystemWindows;
		sendFrame();
		requestInsets();
	}

	public WindowInsetsController getInsetsController() {
		readTheme();
		return insets_controller;
	}

	/* Copyright (C) 2006 The Android Open Source Project: View.performCollectViewAttributes */
	private static int collectSystemUi(View view) {
		if (view.getVisibility() != View.VISIBLE)
			return 0;
		int flags = view.getSystemUiVisibility();
		if (view instanceof ViewGroup) {
			ViewGroup group = (ViewGroup)view;
			for (int i = 0; i < group.getChildCount(); i++)
				flags |= collectSystemUi(group.getChildAt(i));
		}
		return flags;
	}

	/** A view changed its own flags; the window has every shown view's together. */
	void setViewSystemUi(int flags) {
		if (!updateSystemUi() || reading_theme || system_ui_posted)
			return;
		system_ui_posted = true;
		handler.post(new Runnable() {
			@Override
			public void run() {
				system_ui_posted = false;
				int visibility = system_ui & View.SYSTEM_UI_CLEARABLE_FLAGS;
				if (visibility == dispatched_system_ui)
					return;
				dispatched_system_ui = visibility;
				root.dispatchSystemUiVisibilityChanged(visibility);
			}
		});
	}

	private boolean updateSystemUi() {
		int flags = collectSystemUi(root);
		if (flags == system_ui)
			return false;
		system_ui = flags;
		insets_controller.setFlags(system_ui, attributes.flags);
		barsChanged();
		return true;
	}

	int atlSystemUi() {
		return system_ui;
	}

	/** Sends the insets again in a post, which later requests join. */
	void requestInsets() {
		postInsets(true);
	}

	private void postInsets(boolean force) {
		insets_forced |= force;
		if (insets_posted)
			return;
		insets_posted = true;
		handler.post(new Runnable() {
			@Override
			public void run() {
				insets_posted = false;
				if (visible) // else its next show dispatches them
					dispatchInsets(insets_forced);
			}
		});
	}

	private void dispatchInsets() {
		dispatchInsets(true);
	}

	/** force: also when they are what the root got last. */
	private void dispatchInsets(boolean force) {
		WindowInsets insets = readInsets();
		if (!force && insets.equals(rootInsets))
			return;
		rootInsets = insets;
		insets_forced = false; // cleared first: a view may ask again meanwhile
		root.dispatchApplyWindowInsets(insets);
		root.requestLayout();
		updatePan();
	}

	private WindowInsets readInsets() {
		int[] px = joined() ? get_insets(subwindow, frame.left, frame.top, frame.width(), frame.height()) : new int[20];
		Insets gestures = insetsAt(px, 0), mandatory = insetsAt(px, 4), navigation = insetsAt(px, 8), status = insetsAt(px, 12), ime = insetsAt(px, 16);
		boolean hides_status = insets_controller.hides(Type.statusBars()), hides_navigation = insets_controller.hides(Type.navigationBars());
		return new WindowInsets.Builder()
		    .setInsets(Type.systemGestures(), gestures)
		    .setInsetsIgnoringVisibility(Type.systemGestures(), gestures)
		    .setInsets(Type.mandatorySystemGestures(), mandatory)
		    .setInsetsIgnoringVisibility(Type.mandatorySystemGestures(), mandatory)
		    .setInsets(Type.navigationBars(), hides_navigation ? Insets.NONE : navigation)
		    .setInsetsIgnoringVisibility(Type.navigationBars(), navigation)
		    .setVisible(Type.navigationBars(), !hides_navigation)
		    .setInsets(Type.statusBars(), hides_status ? Insets.NONE : status)
		    .setInsetsIgnoringVisibility(Type.statusBars(), status)
		    .setVisible(Type.statusBars(), !hides_status)
		    .setInsets(Type.ime(), ime)
		    .setVisible(Type.ime(), !ime.equals(Insets.NONE))
		    .build();
	}

	private static Insets insetsAt(int[] px, int i) {
		return Insets.of(px[i], px[i + 1], px[i + 2], px[i + 3]);
	}

	/** An activity's window comes to the front: the host takes its state. */
	private void updateFrame() {
		readTheme();
		updateSystemUi();
		set_title(title != null ? title.toString() : "");
		sendState();
		sendExclusion(true);
	}

	private static void atlPostFrame(final long nativeWindow) {
		Choreographer.getInstance().postCallback(Choreographer.CALLBACK_TRAVERSAL, new Runnable() {
			@Override
			public void run() {
				atlFrame(nativeWindow);
			}
		}, null);
	}

	private void atlSetFrame(int left, int top, int width, int height) {
		if (frame.left == left && frame.top == top && frame.width() == width && frame.height() == height)
			return;
		frame.set(left, top, left + width, top + height);
		postInsets(false);
	}

	/** The window's place on the screen, px; 0 for an activity's. */
	int atlFrameLeft() {
		return frame.left;
	}

	int atlFrameTop() {
		return frame.top;
	}

	private void atlSetVisible(boolean visible) {
		if (this.visible == visible)
			return;
		this.visible = visible;
		if (visible && !isActivity())
			dispatchInsets();
		else if (visible)
			postInsets(false); // what onResume changed
		if (visible && !was_visible && view_tree_observer != null) {
			was_visible = true;
			view_tree_observer.dispatchOnWindowAttachedChange(true);
		}
		try {
			root.dispatchWindowVisibilityChanged(visible ? View.VISIBLE : View.GONE);
		} finally {
			// also when a view threw: the caller of dismiss() may catch it
			if (!visible && !this.visible && creator instanceof Dialog)
				((Dialog)creator).atlWindowVisible(false);
		}
		if (!visible || !this.visible) // a view changed it meanwhile
			return;
		if (creator instanceof Dialog)
			((Dialog)creator).atlWindowVisible(true);
		if (this.visible && soft_input_pending) {
			soft_input_pending = false;
			atlSoftInputState(true);
		}
	}

	public boolean atlVisible() {
		return visible;
	}

	/** The window takes part in the toolkit window's passes. */
	boolean atlDrawn() {
		return isActivity() || visible;
	}

	private void atlLeaked(Object owner) {
		String message = "Activity " + owner.getClass().getName() + " has leaked window " + root;
		Log.e(TAG, message, new AndroidRuntimeException(message));
		if (creator == null)
			detachView();
	}

	private void atlConfigurationChanged() {
		if (owner == null || context.atl_process_app().atlHandlesUiMode(owner))
			root.dispatchConfigurationChanged(new Configuration(context.getResources().getConfiguration()));
	}

	/** Joins the registry, hidden; owner: the Activity it belongs to, or null. */
	public void atlAddSubwindow(Object owner) {
		this.owner = (Activity)owner;
		subwindow = nativeAddSubwindow(owner, panel_parent != null ? panel_parent.subwindow : 0, root);
		if (view_tree_observer != null)
			view_tree_observer.atlSetWindow(native_window);
		attributesChanged();
	}

	/** At a show. hasRoot: the root is drawn; chrome: the ui slot's alert around it or alone, 0 for none. */
	public void atlSetSubwindowRoot(boolean hasRoot, long chrome) {
		nativeSetSubwindowRoot(subwindow, hasRoot ? root.widget : 0, chrome);
	}

	/** Returns false when the window needs the token of a live activity or window and has none. */
	public boolean atlShowSubwindow() {
		readTheme();
		updateSystemUi();
		if (view_tree_observer != null)
			view_tree_observer.atlSetWindow(native_window);
		return nativeShowSubwindow(subwindow);
	}

	/** The window stays in the registry. */
	public void atlHideSubwindow() {
		nativeHideSubwindow(subwindow, false);
	}

	/** Returns false when its activity's end has removed it already. */
	public boolean atlRemoveSubwindow() {
		try {
			return nativeHideSubwindow(subwindow, true);
		} finally {
			windowDetached();
		}
	}

	private void windowDetached() {
		if (was_visible && view_tree_observer != null)
			view_tree_observer.dispatchOnWindowAttachedChange(false);
		was_visible = false;
		// ends the toolkit's observations until the next show
		if (view_tree_observer != null)
			view_tree_observer.atlSetWindow(0);
	}

	/** From a finalizer: any thread, and more than once. */
	public void atlFreeSubwindow() {
		long freed;
		synchronized (token) {
			freed = subwindow;
			subwindow = 0;
		}
		if (freed != 0)
			nativeFreeSubwindow(freed);
	}

	/** Returns the topmost shown window over the activities that can have the focus, or null. */
	public static Window atlKeyWindow(Context context) {
		return nativeKeyWindow(context);
	}

	/** The window that this popup is attached to, or null. */
	Window atlPanelParent() {
		return panel_parent;
	}

	/** WindowManager.addView, with checked parameters whose token is set. */
	static void atlAddView(Context context, View view, WindowManager.LayoutParams params) {
		Window window = new Window(context, view, params);
		Window parent = params.token instanceof Token ? ((Token)params.token).window : null;
		if (parent != null && params.type < FIRST_SYSTEM_WINDOW) {
			window.owner = parent.owner;
			if (params.type >= FIRST_SUB_WINDOW)
				window.panel_parent = parent;
		}
		view.setLayoutParams(params);
		view.assignParent(new RootParent(view));
		view.decor_window = window;
		window.atlAddSubwindow(window.owner);
		view.dispatchAttachedToWindow();
		window.atlSetSubwindowRoot(true, 0);
		window.soft_input_pending = true;
		if (!window.atlShowSubwindow()) {
			window.detachView();
			throw new WindowManager.BadTokenException("Unable to add window -- token " + params.token + " is not valid; is your activity running?");
		}
	}

	/** WindowManager.removeView. */
	void atlRemoveView() {
		if (creator != null)
			throw new IllegalArgumentException("View=" + root + " belongs to " + creator);
		windowDetached();
		detachView();
		visible = false; // the detach has told the views
		nativeHideSubwindow(subwindow, true);
	}

	private void detachView() {
		root.dispatchDetachedFromWindow();
		root.decor_window = null;
		root.assignParent(null);
		if (view_tree_observer != null)
			view_tree_observer.atlSetWindow(0);
	}

	/** A view began to ask for the screen to stay on, or ended it. */
	void viewKeepsScreenOn(boolean keep) {
		keep_screen_on_views += keep ? 1 : -1;
		sendKeepScreenOn();
	}

	void exclusionViewChanged(View view, boolean excludes) {
		exclusion_views.remove(view);
		if (excludes)
			exclusion_views.add(view);
		sendExclusion(false);
	}

	/** The view began or ceased to be shown, itself or with a parent. */
	void viewVisibilityChanged(View view) {
		if (!view.getSystemGestureExclusionRects().isEmpty())
			sendExclusion(false);
		// one that is only added decides nothing, as on Android
		if (view.isScrollContainer() && wanted_adjust != SOFT_INPUT_ADJUST_UNSPECIFIED && root.mAttachInfo != null && root.mAttachInfo.mViewVisibilityChanged)
			resolveAdjust();
	}

	/** After a layout or a scroll. */
	void updateExclusion() {
		if (!exclusion_views.isEmpty())
			sendExclusion(false);
	}

	/* Copyright (C) 2019 The Android Open Source Project: GestureExclusionTracker's update of a view */
	private void sendExclusion(boolean force) {
		if (!joined())
			return;
		List<Rect> rects = new ArrayList<>();
		for (View view : exclusion_views) {
			if (!view.isShown())
				continue;
			for (Rect local : view.getSystemGestureExclusionRects()) {
				Rect rect = new Rect(local);
				ViewParent parent = view.getParent();
				if (parent instanceof ViewGroup ? parent.getChildVisibleRect(view, rect, null) : rect.intersect(0, 0, view.getWidth(), view.getHeight()))
					rects.add(rect);
			}
		}
		int[] px = new int[rects.size() * 4];
		for (int i = 0; i < rects.size(); i++) {
			Rect rect = rects.get(i);
			px[i * 4] = rect.left;
			px[i * 4 + 1] = rect.top - pan;
			px[i * 4 + 2] = rect.right;
			px[i * 4 + 3] = rect.bottom - pan;
		}
		if (!force && Arrays.equals(px, exclusion_rects))
			return;
		exclusion_rects = px;
		set_exclusion_rects(subwindow, px);
	}

	/** The root was laid out. */
	void atlLaidOut() {
		adjust_changed = false;
		if (root.mAttachInfo != null && (wanted_adjust == SOFT_INPUT_ADJUST_UNSPECIFIED || root.mAttachInfo.mViewVisibilityChanged)) {
			root.mAttachInfo.mViewVisibilityChanged = false;
			resolveAdjust();
		}
		updatePan();
		updateExclusion();
	}

	/* Copyright (C) 2006 The Android Open Source Project: ViewRootImpl.performTraversals' */
	private void resolveAdjust() {
		if (wanted_adjust == SOFT_INPUT_ADJUST_UNSPECIFIED)
			adjust_by_views = true;
		if (!adjust_by_views)
			return;
		int mode = SOFT_INPUT_ADJUST_PAN;
		if (root.mAttachInfo != null) {
			for (View view : root.mAttachInfo.mScrollContainers) {
				if (view.isShown())
					mode = SOFT_INPUT_ADJUST_RESIZE;
			}
		}
		setAdjust(mode);
	}

	// posted for a shown window: a layout that runs already has the other mode's size, and a listener's requestLayout is lost in it
	private void setAdjust(int mode) {
		if (mode == wanted_adjust)
			return;
		wanted_adjust = mode;
		if (!visible) {
			takeAdjust();
			return;
		}
		handler.post(new Runnable() {
			@Override
			public void run() {
				takeAdjust();
			}
		});
	}

	private void takeAdjust() {
		if (adjust == wanted_adjust)
			return;
		adjust = wanted_adjust;
		adjust_changed = true;
		if (adjust != SOFT_INPUT_ADJUST_PAN)
			pan = 0;
		sendSoftInput();
		if (visible) {
			dispatchInsets(false);
			root.requestLayout();
		}
	}

	// the host takes both in the next layout pass
	private void sendSoftInput() {
		if (!joined())
			return;
		set_soft_input(subwindow, adjust, pan);
		if (layout_posted)
			return;
		layout_posted = true;
		handler.post(new Runnable() {
			@Override
			public void run() {
				layout_posted = false;
				root.requestLayout();
			}
		});
	}

	/** A view took the focus. */
	void atlFocusMoved() {
		updatePan();
	}

	/** How far the keyboard moved the root up, px. */
	int atlPan() {
		return pan;
	}

	private void updatePan() {
		if (adjust_changed) // the root still has the other mode's height
			return;
		int wanted = wantedPan();
		if (wanted == pan)
			return;
		pan = wanted;
		sendSoftInput();
	}

	/* Copyright (C) 2006 The Android Open Source Project: ViewRootImpl.scrollToRectOrFocus for the
	 * bottom edge: the focused view stays above the keyboard */
	private int wantedPan() {
		int keyboard = rootInsets.getInsets(Type.ime()).bottom;
		if (adjust != SOFT_INPUT_ADJUST_PAN || keyboard <= rootInsets.getInsets(Type.navigationBars()).bottom)
			return 0;
		View focus = root.findFocus();
		if (focus == null)
			return pan;
		Rect shown = new Rect(), focused = new Rect();
		if (!focus.getGlobalVisibleRect(shown, null))
			return pan;
		focus.getFocusedRect(focused);
		if (root instanceof ViewGroup)
			((ViewGroup)root).offsetDescendantRectToMyCoords(focus, focused);
		int room = root.getHeight() - keyboard;
		if (!focused.intersect(shown) || focused.height() > room)
			return pan;
		return Math.max(focused.bottom - room, 0);
	}

	/** The next show applies the soft input state, as on entering the window. */
	public void atlSoftInputPending(boolean pending) {
		soft_input_pending = pending;
	}

	/** The window got the keys; forward: the user came to it, not back to it. */
	public void atlSoftInputState(final boolean forward) {
		final InputMethodManager manager = InputMethodManager.atlOf(context);
		final int requests = manager.atlShowRequests();
		handler.post(new Runnable() {
			@Override
			public void run() {
				if (hasKeys())
					applySoftInputState(manager, forward, manager.atlShowRequests() != requests);
			}
		});
	}

	private boolean hasKeys() {
		Window key = atlKeyWindow(context);
		return key != null ? key == this : isActivity() && owner.hasWindowFocus();
	}

	/* Copyright (C) 2006 The Android Open Source Project: the switch in InputMethodManagerService's
	 * startInputOrWindowGainedFocusInternalLocked with its doAutoShow; asked: the app asked for the keyboard meanwhile */
	private void applySoftInputState(InputMethodManager manager, boolean forward, boolean asked) {
		View focus = root.findFocus();
		boolean editor = focus != null && focus.onCheckIsTextEditor();
		if (wanted_adjust == SOFT_INPUT_ADJUST_UNSPECIFIED)
			resolveAdjust();
		boolean auto_show = wanted_adjust == SOFT_INPUT_ADJUST_RESIZE || context.getResources().getConfiguration().isLayoutSizeAtLeast(Configuration.SCREENLAYOUT_SIZE_LARGE);
		switch (attributes.softInputMode & SOFT_INPUT_MASK_STATE) {
			case SOFT_INPUT_STATE_UNSPECIFIED:
				if (!editor || !auto_show) {
					if (mayUseInputMethod(attributes.flags) && !asked)
						manager.hideSoftInputFromWindow(token, InputMethodManager.HIDE_NOT_ALWAYS);
				} else if (forward) {
					manager.showSoftInput(focus, InputMethodManager.SHOW_IMPLICIT);
				}
				break;
			case SOFT_INPUT_STATE_HIDDEN:
				if (forward && !asked)
					manager.hideSoftInputFromWindow(token, 0);
				break;
			case SOFT_INPUT_STATE_ALWAYS_HIDDEN:
				if (!asked)
					manager.hideSoftInputFromWindow(token, 0);
				break;
			case SOFT_INPUT_STATE_VISIBLE:
				if (forward && editor)
					manager.showSoftInput(focus, InputMethodManager.SHOW_IMPLICIT);
				break;
			case SOFT_INPUT_STATE_ALWAYS_VISIBLE:
				if (editor)
					manager.showSoftInput(focus, InputMethodManager.SHOW_IMPLICIT);
				break;
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setCloseOnTouchOutside(boolean close) {
		close_on_touch_outside = close;
		close_on_touch_outside_set = true;
	}

	/** @hide */
	public void setCloseOnTouchOutsideIfNotSet(boolean close) {
		if (!close_on_touch_outside_set)
			setCloseOnTouchOutside(close);
	}

	/** @hide the event is in the decor's coordinates */
	public boolean shouldCloseOnTouch(Context context, MotionEvent event) {
		boolean outside = event.getAction() == MotionEvent.ACTION_UP && isOutOfBounds(context, event) || event.getAction() == MotionEvent.ACTION_OUTSIDE;
		return close_on_touch_outside && peekDecorView() != null && outside;
	}

	private boolean isOutOfBounds(Context context, MotionEvent event) {
		int x = (int)event.getX(), y = (int)event.getY();
		int slop = ViewConfiguration.get(context).getScaledWindowTouchSlop();
		return x < -slop || y < -slop || x > root.getWidth() + slop || y > root.getHeight() + slop;
	}

	/** The window's touches and keys go to the queue, which the callback gets after onCreate. */
	public void takeInputQueue(InputQueue.Callback callback) {
		take_input_queue(native_window, callback, new InputQueue());
	}

	/** Throws: no surface stands for a whole window. */
	public void takeSurface(SurfaceHolder.Callback2 callback) {
		if (callback != null)
			throw new UnsupportedOperationException("a window's surface can't be taken");
	}

	// kept only: windows aren't animated

	public Transition getEnterTransition() {
		return enter_transition;
	}

	public void setEnterTransition(Transition transition) {
		enter_transition = transition;
	}

	public void setReturnTransition(Transition transition) {}

	public Transition getSharedElementEnterTransition() {
		return shared_enter_transition;
	}

	public void setSharedElementEnterTransition(Transition transition) {
		shared_enter_transition = transition;
	}

	public Transition getSharedElementExitTransition() {
		return shared_exit_transition;
	}

	public void setSharedElementExitTransition(Transition transition) {
		shared_exit_transition = transition;
	}

	public Transition getSharedElementReenterTransition() {
		return shared_reenter_transition != null ? shared_reenter_transition : shared_exit_transition;
	}

	public void setSharedElementReenterTransition(Transition transition) {
		shared_reenter_transition = transition;
	}

	public void setSharedElementReturnTransition(Transition transition) {}

	// a subwindow of 0 is the activity's window, which counts while it is the shown one

	private static native void atlFrame(long nativeWindow);
	private native void clear_background(long nativeWindow);
	private native void set_title(String title);
	public native void take_input_queue(long nativeWindow, InputQueue.Callback callback, InputQueue queue);
	private native int[] get_insets(long subwindow, int left, int top, int width, int height);
	private native void set_exclusion_rects(long subwindow, int[] rects);
	private native void set_frame(long subwindow, boolean hasColor, int color, boolean light, boolean fullscreen, boolean coverTop, boolean hideNavigation,
	                              boolean immersive, int background, int text);
	private native void set_keep_screen_on(long subwindow, boolean keep);
	private native void set_screen_brightness(long subwindow, float brightness);
	private native void set_soft_input(long subwindow, int adjust, int pan);

	private native long nativeAddSubwindow(Object owner, long parent, View root);
	private static native void nativeFreeSubwindow(long subwindow);
	private native void nativeSetSubwindowRoot(long subwindow, long root, long chrome);
	private native boolean nativeShowSubwindow(long subwindow);
	private native boolean nativeHideSubwindow(long subwindow, boolean remove);
	private static native Window nativeKeyWindow(Context context);
	private native void set_layout(long subwindow, int type, int flags, int gravity, int x, int y, int width, int height, int minWidth, float dimAmount);

	/** An added view's parent, where AOSP has its ViewRootImpl: apps read a non-null parent as "added". */
	private static final class RootParent implements ViewParent {
		private final View root;

		RootParent(View root) {
			this.root = root;
		}

		@Override
		public ViewParent getParent() {
			return null;
		}

		// the root's own request has reached the toolkit
		@Override
		public void requestLayout() {}

		@Override
		public boolean isLayoutRequested() {
			return root.isLayoutRequested();
		}

		@Override
		public boolean getChildVisibleRect(View child, Rect r, Point offset) {
			return r.intersect(0, 0, root.getWidth(), root.getHeight());
		}

		@Override
		public View focusSearch(View focused, int direction) {
			return root instanceof ViewGroup ? FocusFinder.getInstance().findNextFocus((ViewGroup)root, focused, direction) : null;
		}

		@Override
		public void focusableViewAvailable(View view) {
			if (!root.hasFocus()) {
				if (!root.isInTouchMode())
					view.requestFocus();
				return;
			}
			// a group that prefers its children's focus gives its own up
			View focused = root.findFocus();
			if (focused instanceof ViewGroup && ((ViewGroup)focused).getDescendantFocusability() == ViewGroup.FOCUS_AFTER_DESCENDANTS
			    && isDescendant(view, focused))
				view.requestFocus();
		}

		private static boolean isDescendant(View view, View ancestor) {
			for (ViewParent parent = view.getParent(); parent != null; parent = parent.getParent()) {
				if (parent == ancestor)
					return true;
			}
			return false;
		}

		@Override
		public ViewParent invalidateChildInParent(int[] location, Rect r) {
			return null;
		}

		@Override
		public boolean requestChildRectangleOnScreen(View child, Rect rectangle, boolean immediate) {
			return false;
		}

		@Override
		public boolean canResolveLayoutDirection() {
			return true;
		}

		@Override
		public boolean isLayoutDirectionResolved() {
			return true;
		}

		@Override
		public int getLayoutDirection() {
			return View.LAYOUT_DIRECTION_RESOLVED_DEFAULT;
		}

		@Override
		public boolean canResolveTextDirection() {
			return true;
		}

		@Override
		public boolean isTextDirectionResolved() {
			return true;
		}

		@Override
		public int getTextDirection() {
			return View.TEXT_DIRECTION_RESOLVED_DEFAULT;
		}

		@Override
		public boolean canResolveTextAlignment() {
			return true;
		}

		@Override
		public boolean isTextAlignmentResolved() {
			return true;
		}

		@Override
		public int getTextAlignment() {
			return View.TEXT_ALIGNMENT_RESOLVED_DEFAULT;
		}

		@Override
		public boolean onStartNestedScroll(View child, View target, int nestedScrollAxes) {
			return false;
		}

		@Override
		public boolean onNestedFling(View target, float velocityX, float velocityY, boolean consumed) {
			return false;
		}

		@Override
		public boolean onNestedPreFling(View target, float velocityX, float velocityY) {
			return false;
		}

		@Override
		public void invalidateChild(View child, Rect r) {}
		@Override
		public void requestChildFocus(View child, View focused) {}
		@Override
		public void clearChildFocus(View child) {}
		@Override
		public void bringChildToFront(View child) {}
		@Override
		public void childDrawableStateChanged(View child) {}
		@Override
		public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {}
		@Override
		public void childHasTransientStateChanged(View child, boolean hasTransientState) {}
		@Override
		public void requestFitSystemWindows() {}
		@Override
		public void onNestedScrollAccepted(View child, View target, int nestedScrollAxes) {}
		@Override
		public void onStopNestedScroll(View target) {}
		@Override
		public void onNestedScroll(View target, int dxConsumed, int dyConsumed, int dxUnconsumed, int dyUnconsumed) {}
		@Override
		public void onNestedPreScroll(View target, int dx, int dy, int[] consumed) {}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public interface Callback {
		boolean dispatchKeyEvent(KeyEvent event);
		boolean dispatchTouchEvent(MotionEvent event);
		View onCreatePanelView(int featureId);
		boolean onCreatePanelMenu(int featureId, Menu menu);
		boolean onPreparePanel(int featureId, View view, Menu menu);
		boolean onMenuOpened(int featureId, Menu menu);
		boolean onMenuItemSelected(int featureId, MenuItem item);
		void onContentChanged();
		void onPanelClosed(int featureId, Menu menu);
	}

	/** Never called: windows report no frame metrics. */
	public interface OnFrameMetricsAvailableListener {
	}
}
