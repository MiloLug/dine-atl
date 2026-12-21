/*
 * Copyright (C) 2006 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * core/java/android/view/ViewConfiguration.java at android-security-10.0.0_r75: its values and API,
 * with the per-density scaling written for ATL (no window manager, no core settings).
 */

package android.view;

import android.content.Context;
import android.util.SparseArray;

public class ViewConfiguration {
	private static final int SCROLL_BAR_SIZE = 4;
	private static final int SCROLL_BAR_FADE_DURATION = 250;
	private static final int SCROLL_BAR_DEFAULT_DELAY = 300;
	private static final int FADING_EDGE_LENGTH = 12;
	private static final int PRESSED_STATE_DURATION = 64;
	private static final int DEFAULT_LONG_PRESS_TIMEOUT = 500;
	private static final int DEFAULT_MULTI_PRESS_TIMEOUT = 300;
	private static final int KEY_REPEAT_DELAY = 50;
	private static final int GLOBAL_ACTIONS_KEY_TIMEOUT = 500;
	private static final int SCREENSHOT_CHORD_KEY_TIMEOUT = 500;
	private static final int A11Y_SHORTCUT_KEY_TIMEOUT = 3000;
	private static final int A11Y_SHORTCUT_KEY_TIMEOUT_AFTER_CONFIRMATION = 1000;
	private static final int TAP_TIMEOUT = 100;
	private static final int JUMP_TAP_TIMEOUT = 500;
	private static final int DOUBLE_TAP_TIMEOUT = 300;
	private static final int DOUBLE_TAP_MIN_TIME = 40;
	private static final int HOVER_TAP_TIMEOUT = 150;
	private static final int HOVER_TAP_SLOP = 20;
	private static final int ZOOM_CONTROLS_TIMEOUT = 3000;
	private static final int EDGE_SLOP = 12;
	// the interpreter's pan:main and the headless backend's own pans (backends/ui/headless/input.c) take 8 dp
	private static final int TOUCH_SLOP = 8;
	private static final int HOVER_SLOP = 4;
	private static final int MIN_SCROLLBAR_TOUCH_TARGET = 48;
	private static final int DOUBLE_TAP_TOUCH_SLOP = TOUCH_SLOP;
	private static final int PAGING_TOUCH_SLOP = TOUCH_SLOP * 2;
	private static final int DOUBLE_TAP_SLOP = 100;
	private static final int WINDOW_TOUCH_SLOP = 16;
	private static final int MINIMUM_FLING_VELOCITY = 50;
	private static final int MAXIMUM_FLING_VELOCITY = 8000;
	private static final long SEND_RECURRING_ACCESSIBILITY_EVENTS_INTERVAL_MILLIS = 100;
	private static final int MAXIMUM_DRAWING_CACHE_SIZE = 480 * 800 * 4;
	private static final float SCROLL_FRICTION = 0.015f;
	private static final int OVERSCROLL_DISTANCE = 0;
	private static final int OVERFLING_DISTANCE = 6;
	private static final float HORIZONTAL_SCROLL_FACTOR = 64;
	private static final float VERTICAL_SCROLL_FACTOR = 64;
	private static final long ACTION_MODE_HIDE_DURATION_DEFAULT = 2000;
	private static final int LONG_PRESS_TOOLTIP_HIDE_TIMEOUT = 1500;
	private static final int HOVER_TOOLTIP_SHOW_TIMEOUT = 500;
	private static final int HOVER_TOOLTIP_HIDE_TIMEOUT = 15000;
	private static final int HOVER_TOOLTIP_HIDE_SHORT_TIMEOUT = 3000;
	private static final float AMBIGUOUS_GESTURE_MULTIPLIER = 2f;
	private static final float MINIMUM_SCALING_SPAN_MM = 27;

	// keyed by density * 100: the values depend on nothing else, so apps sharing the VM share these
	private static final SparseArray<ViewConfiguration> configurations = new SparseArray<>();

	private final int densityDpi;
	private final int edgeSlop;
	private final int fadingEdgeLength;
	private final int minimumFlingVelocity;
	private final int maximumFlingVelocity;
	private final int scrollbarSize;
	private final int touchSlop;
	private final int hoverSlop;
	private final int minScrollbarTouchTarget;
	private final int doubleTapTouchSlop;
	private final int pagingTouchSlop;
	private final int doubleTapSlop;
	private final int windowTouchSlop;
	private final int maximumDrawingCacheSize;
	private final int overscrollDistance;
	private final int overflingDistance;
	private final float horizontalScrollFactor;
	private final float verticalScrollFactor;

	@Deprecated
	public ViewConfiguration() {
		this(1, 160);
	}

	private ViewConfiguration(float density, int densityDpi) {
		this.densityDpi = densityDpi;
		edgeSlop = (int)(density * EDGE_SLOP + 0.5f);
		fadingEdgeLength = (int)(density * FADING_EDGE_LENGTH + 0.5f);
		minimumFlingVelocity = (int)(density * MINIMUM_FLING_VELOCITY + 0.5f);
		maximumFlingVelocity = (int)(density * MAXIMUM_FLING_VELOCITY + 0.5f);
		scrollbarSize = (int)(density * SCROLL_BAR_SIZE + 0.5f);
		touchSlop = (int)(density * TOUCH_SLOP + 0.5f);
		hoverSlop = (int)(density * HOVER_SLOP + 0.5f);
		minScrollbarTouchTarget = (int)(density * MIN_SCROLLBAR_TOUCH_TARGET + 0.5f);
		doubleTapTouchSlop = (int)(density * DOUBLE_TAP_TOUCH_SLOP + 0.5f);
		pagingTouchSlop = (int)(density * PAGING_TOUCH_SLOP + 0.5f);
		doubleTapSlop = (int)(density * DOUBLE_TAP_SLOP + 0.5f);
		windowTouchSlop = (int)(density * WINDOW_TOUCH_SLOP + 0.5f);
		maximumDrawingCacheSize = (int)(MAXIMUM_DRAWING_CACHE_SIZE * density * density);
		overscrollDistance = (int)(density * OVERSCROLL_DISTANCE + 0.5f);
		overflingDistance = (int)(density * OVERFLING_DISTANCE + 0.5f);
		horizontalScrollFactor = density * HORIZONTAL_SCROLL_FACTOR;
		verticalScrollFactor = density * VERTICAL_SCROLL_FACTOR;
	}

	// context null: density 1 (GestureDetector's constructors without a context pass null)
	public static ViewConfiguration get(Context context) {
		float density = 1;
		int densityDpi = 160;
		if (context != null) {
			density = context.getResources().getDisplayMetrics().density;
			densityDpi = context.getResources().getDisplayMetrics().densityDpi;
		}
		final int key = (int)(100.0f * density);
		synchronized (configurations) {
			ViewConfiguration configuration = configurations.get(key);
			if (configuration == null) {
				configuration = new ViewConfiguration(density, densityDpi);
				configurations.put(key, configuration);
			}
			return configuration;
		}
	}

	@Deprecated
	public static int getScrollBarSize() {
		return SCROLL_BAR_SIZE;
	}

	public int getScaledScrollBarSize() {
		return scrollbarSize;
	}

	public int getScaledMinScrollbarTouchTarget() {
		return minScrollbarTouchTarget;
	}

	public static int getScrollBarFadeDuration() {
		return SCROLL_BAR_FADE_DURATION;
	}

	public static int getScrollDefaultDelay() {
		return SCROLL_BAR_DEFAULT_DELAY;
	}

	@Deprecated
	public static int getFadingEdgeLength() {
		return FADING_EDGE_LENGTH;
	}

	public int getScaledFadingEdgeLength() {
		return fadingEdgeLength;
	}

	public static int getPressedStateDuration() {
		return PRESSED_STATE_DURATION;
	}

	public static int getLongPressTimeout() {
		return DEFAULT_LONG_PRESS_TIMEOUT;
	}

	public static int getMultiPressTimeout() {
		return DEFAULT_MULTI_PRESS_TIMEOUT;
	}

	public static int getKeyRepeatTimeout() {
		return getLongPressTimeout();
	}

	public static int getKeyRepeatDelay() {
		return KEY_REPEAT_DELAY;
	}

	public static int getTapTimeout() {
		return TAP_TIMEOUT;
	}

	public static int getJumpTapTimeout() {
		return JUMP_TAP_TIMEOUT;
	}

	public static int getDoubleTapTimeout() {
		return DOUBLE_TAP_TIMEOUT;
	}

	public static int getDoubleTapMinTime() {
		return DOUBLE_TAP_MIN_TIME;
	}

	public static int getHoverTapTimeout() {
		return HOVER_TAP_TIMEOUT;
	}

	public static int getHoverTapSlop() {
		return HOVER_TAP_SLOP;
	}

	@Deprecated
	public static int getEdgeSlop() {
		return EDGE_SLOP;
	}

	public int getScaledEdgeSlop() {
		return edgeSlop;
	}

	@Deprecated
	public static int getTouchSlop() {
		return TOUCH_SLOP;
	}

	public int getScaledTouchSlop() {
		return touchSlop;
	}

	public int getScaledHoverSlop() {
		return hoverSlop;
	}

	public int getScaledDoubleTapTouchSlop() {
		return doubleTapTouchSlop;
	}

	public int getScaledPagingTouchSlop() {
		return pagingTouchSlop;
	}

	@Deprecated
	public static int getDoubleTapSlop() {
		return DOUBLE_TAP_SLOP;
	}

	public int getScaledDoubleTapSlop() {
		return doubleTapSlop;
	}

	public static long getSendRecurringAccessibilityEventsInterval() {
		return SEND_RECURRING_ACCESSIBILITY_EVENTS_INTERVAL_MILLIS;
	}

	@Deprecated
	public static int getWindowTouchSlop() {
		return WINDOW_TOUCH_SLOP;
	}

	public int getScaledWindowTouchSlop() {
		return windowTouchSlop;
	}

	@Deprecated
	public static int getMinimumFlingVelocity() {
		return MINIMUM_FLING_VELOCITY;
	}

	public int getScaledMinimumFlingVelocity() {
		return minimumFlingVelocity;
	}

	@Deprecated
	public static int getMaximumFlingVelocity() {
		return MAXIMUM_FLING_VELOCITY;
	}

	public int getScaledMaximumFlingVelocity() {
		return maximumFlingVelocity;
	}

	@Deprecated
	public int getScaledScrollFactor() {
		return (int)verticalScrollFactor;
	}

	public float getScaledHorizontalScrollFactor() {
		return horizontalScrollFactor;
	}

	public float getScaledVerticalScrollFactor() {
		return verticalScrollFactor;
	}

	@Deprecated
	public static int getMaximumDrawingCacheSize() {
		return MAXIMUM_DRAWING_CACHE_SIZE;
	}

	public int getScaledMaximumDrawingCacheSize() {
		return maximumDrawingCacheSize;
	}

	public int getScaledOverscrollDistance() {
		return overscrollDistance;
	}

	public int getScaledOverflingDistance() {
		return overflingDistance;
	}

	public static long getZoomControlsTimeout() {
		return ZOOM_CONTROLS_TIMEOUT;
	}

	@Deprecated
	public static long getGlobalActionKeyTimeout() {
		return GLOBAL_ACTIONS_KEY_TIMEOUT;
	}

	public long getDeviceGlobalActionKeyTimeout() {
		return GLOBAL_ACTIONS_KEY_TIMEOUT;
	}

	public long getScreenshotChordKeyTimeout() {
		return SCREENSHOT_CHORD_KEY_TIMEOUT;
	}

	public long getAccessibilityShortcutKeyTimeout() {
		return A11Y_SHORTCUT_KEY_TIMEOUT;
	}

	public long getAccessibilityShortcutKeyTimeoutAfterConfirmation() {
		return A11Y_SHORTCUT_KEY_TIMEOUT_AFTER_CONFIRMATION;
	}

	public static float getScrollFriction() {
		return SCROLL_FRICTION;
	}

	public static long getDefaultActionModeHideDuration() {
		return ACTION_MODE_HIDE_DURATION_DEFAULT;
	}

	public static float getAmbiguousGestureMultiplier() {
		return AMBIGUOUS_GESTURE_MULTIPLIER;
	}

	// no hardware menu key: apps show their overflow menus, as on a phone with a navigation bar
	public boolean hasPermanentMenuKey() {
		return false;
	}

	public boolean shouldShowMenuShortcutsWhenKeyboardPresent() {
		return false;
	}

	public int getScaledMinimumScalingSpan() {
		return (int)(MINIMUM_SCALING_SPAN_MM * densityDpi / 25.4f + 0.5f);
	}

	public boolean isFadingMarqueeEnabled() {
		return false;
	}

	public static int getLongPressTooltipHideTimeout() {
		return LONG_PRESS_TOOLTIP_HIDE_TIMEOUT;
	}

	public static int getHoverTooltipShowTimeout() {
		return HOVER_TOOLTIP_SHOW_TIMEOUT;
	}

	public static int getHoverTooltipHideTimeout() {
		return HOVER_TOOLTIP_HIDE_TIMEOUT;
	}

	public static int getHoverTooltipHideShortTimeout() {
		return HOVER_TOOLTIP_HIDE_SHORT_TIMEOUT;
	}
}
