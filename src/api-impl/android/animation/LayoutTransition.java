// SPDX-License-Identifier: MIT
package android.animation;

import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import java.util.ArrayList;
import java.util.List;

/* LayoutTransition's API with no animation: it keeps what an app sets and reports, and ViewGroup's
 * calls on a change start nothing, so children appear, disappear and move at once. */
public class LayoutTransition {
	public static final int CHANGE_APPEARING = 0;
	public static final int CHANGE_DISAPPEARING = 1;
	public static final int APPEARING = 2;
	public static final int DISAPPEARING = 3;
	public static final int CHANGING = 4;

	private static final int TYPES = 5;
	private static final long DEFAULT_DURATION = 300;

	private final Animator[] animators = new Animator[TYPES];
	private final long[] durations = {DEFAULT_DURATION, DEFAULT_DURATION, DEFAULT_DURATION, DEFAULT_DURATION, DEFAULT_DURATION};
	private final long[] startDelays = {0, DEFAULT_DURATION, DEFAULT_DURATION, 0, 0};
	private final long[] staggers = new long[TYPES];
	private static final TimeInterpolator ACCEL_DECEL = new AccelerateDecelerateInterpolator();
	private static final TimeInterpolator DECEL = new DecelerateInterpolator();
	private final TimeInterpolator[] interpolators = {DECEL, DECEL, ACCEL_DECEL, ACCEL_DECEL, DECEL};
	// AOSP's default: every type but CHANGING
	private int enabled = (1 << CHANGE_APPEARING) | (1 << CHANGE_DISAPPEARING) | (1 << APPEARING) | (1 << DISAPPEARING);
	private ArrayList<TransitionListener> listeners;

	public LayoutTransition() {}

	public void setDuration(long duration) {
		for (int i = 0; i < TYPES; i++)
			durations[i] = duration;
	}

	public void setDuration(int transitionType, long duration) {
		durations[transitionType] = duration;
	}

	public long getDuration(int transitionType) {
		return durations[transitionType];
	}

	public void setStartDelay(int transitionType, long delay) {
		startDelays[transitionType] = delay;
	}

	public long getStartDelay(int transitionType) {
		return startDelays[transitionType];
	}

	public void setStagger(int transitionType, long duration) {
		staggers[transitionType] = duration;
	}

	public long getStagger(int transitionType) {
		return staggers[transitionType];
	}

	public void setInterpolator(int transitionType, TimeInterpolator interpolator) {
		interpolators[transitionType] = interpolator;
	}

	public TimeInterpolator getInterpolator(int transitionType) {
		return interpolators[transitionType];
	}

	public void setAnimator(int transitionType, Animator animator) {
		animators[transitionType] = animator;
	}

	public Animator getAnimator(int transitionType) {
		if (animators[transitionType] == null)
			animators[transitionType] = new ObjectAnimator();
		return animators[transitionType];
	}

	public void enableTransitionType(int transitionType) {
		enabled |= 1 << transitionType;
	}

	public void disableTransitionType(int transitionType) {
		enabled &= ~(1 << transitionType);
	}

	public boolean isTransitionTypeEnabled(int transitionType) {
		return (enabled & (1 << transitionType)) != 0;
	}

	public void setAnimateParentHierarchy(boolean animateParentHierarchy) {}

	public boolean isChangingLayout() {
		return false;
	}

	public boolean isRunning() {
		return false;
	}

	public void cancel() {}

	public void cancel(int transitionType) {}

	public void startChangingAnimations() {}

	public void endChangingAnimations() {}

	public void layoutChange(ViewGroup parent) {}

	public void addChild(ViewGroup parent, View child) {}

	public void removeChild(ViewGroup parent, View child) {}

	@Deprecated
	public void showChild(ViewGroup parent, View child) {}

	public void showChild(ViewGroup parent, View child, int oldVisibility) {}

	@Deprecated
	public void hideChild(ViewGroup parent, View child) {}

	public void hideChild(ViewGroup parent, View child, int newVisibility) {}

	public void addTransitionListener(TransitionListener listener) {
		if (listeners == null)
			listeners = new ArrayList<>();
		listeners.add(listener);
	}

	public void removeTransitionListener(TransitionListener listener) {
		if (listeners != null)
			listeners.remove(listener);
	}

	public List<TransitionListener> getTransitionListeners() {
		return listeners;
	}

	public interface TransitionListener {
		void startTransition(LayoutTransition transition, ViewGroup container, View view, int transitionType);

		void endTransition(LayoutTransition transition, ViewGroup container, View view, int transitionType);
	}
}
