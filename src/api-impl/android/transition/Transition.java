/* Portions Copyright (C) 2013 The Android Open Source Project, from core/java/android/transition/Transition.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.transition;

import android.animation.Animator;
import android.animation.TimeInterpolator;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;
import android.view.InflateException;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import com.android.internal.R;
import java.util.ArrayList;
import java.util.List;
import java.util.StringTokenizer;

/* AOSP's API and settings without its engine: nothing runs a transition, so its listeners are
 * never called (general-todo ATL-293). Concrete, unlike AOSP's: Window makes plain ones. */
public class Transition implements Cloneable {
	public static final int MATCH_INSTANCE = 0x1;
	public static final int MATCH_NAME = 0x2;
	public static final int MATCH_ID = 0x3;
	public static final int MATCH_ITEM_ID = 0x4;

	private static final String MATCH_INSTANCE_STR = "instance";
	private static final String MATCH_NAME_STR = "name";
	private static final String MATCH_VIEW_NAME_STR = "viewName";
	private static final String MATCH_ID_STR = "id";
	private static final String MATCH_ITEM_ID_STR = "itemId";

	private static final int[] DEFAULT_MATCH_ORDER = {MATCH_NAME, MATCH_INSTANCE, MATCH_ID, MATCH_ITEM_ID};

	private String name = getClass().getName();
	private long duration = -1;
	private long startDelay = -1;
	private TimeInterpolator interpolator;
	private int[] matchOrder = DEFAULT_MATCH_ORDER;
	private EpicenterCallback epicenterCallback;

	private ArrayList<Integer> targetIds = new ArrayList<>();
	private ArrayList<View> targets = new ArrayList<>();
	private ArrayList<String> targetNames = new ArrayList<>();
	private ArrayList<Class> targetTypes = new ArrayList<>();
	private ArrayList<Integer> excludedIds = new ArrayList<>();
	private ArrayList<View> excludedTargets = new ArrayList<>();
	private ArrayList<String> excludedNames = new ArrayList<>();
	private ArrayList<Class> excludedTypes = new ArrayList<>();
	private ArrayList<Integer> excludedChildIds = new ArrayList<>();
	private ArrayList<View> excludedChildren = new ArrayList<>();
	private ArrayList<Class> excludedChildTypes = new ArrayList<>();
	private ArrayList<TransitionListener> listeners = new ArrayList<>();

	public Transition() {}

	/* Copyright (C) 2013 The Android Open Source Project */
	public Transition(Context context, AttributeSet attrs) {
		TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.Transition);
		long duration = a.getInt(R.styleable.Transition_duration, -1);
		if (duration >= 0) {
			setDuration(duration);
		}
		long startDelay = a.getInt(R.styleable.Transition_startDelay, -1);
		if (startDelay > 0) {
			setStartDelay(startDelay);
		}
		final int resID = a.getResourceId(R.styleable.Transition_interpolator, 0);
		if (resID > 0) {
			setInterpolator(AnimationUtils.loadInterpolator(context, resID));
		}
		String matchOrder = a.getString(R.styleable.Transition_matchOrder);
		if (matchOrder != null) {
			setMatchOrder(parseMatchOrder(matchOrder));
		}
		a.recycle();
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	private static int[] parseMatchOrder(String matchOrderString) {
		StringTokenizer st = new StringTokenizer(matchOrderString, ",");
		int matches[] = new int[st.countTokens()];
		int index = 0;
		while (st.hasMoreTokens()) {
			String token = st.nextToken().trim();
			if (MATCH_ID_STR.equalsIgnoreCase(token)) {
				matches[index] = Transition.MATCH_ID;
			} else if (MATCH_INSTANCE_STR.equalsIgnoreCase(token)) {
				matches[index] = Transition.MATCH_INSTANCE;
			} else if (MATCH_NAME_STR.equalsIgnoreCase(token)) {
				matches[index] = Transition.MATCH_NAME;
			} else if (MATCH_VIEW_NAME_STR.equalsIgnoreCase(token)) {
				matches[index] = Transition.MATCH_NAME;
			} else if (MATCH_ITEM_ID_STR.equalsIgnoreCase(token)) {
				matches[index] = Transition.MATCH_ITEM_ID;
			} else if (token.isEmpty()) {
				int[] smallerMatches = new int[matches.length - 1];
				System.arraycopy(matches, 0, smallerMatches, 0, index);
				matches = smallerMatches;
				index--;
			} else {
				throw new InflateException("Unknown match type in matchOrder: '" + token + "'");
			}
			index++;
		}
		return matches;
	}

	public Transition setDuration(long duration) {
		this.duration = duration;
		return this;
	}

	public long getDuration() {
		return duration;
	}

	public Transition setStartDelay(long startDelay) {
		this.startDelay = startDelay;
		return this;
	}

	public long getStartDelay() {
		return startDelay;
	}

	public Transition setInterpolator(TimeInterpolator interpolator) {
		this.interpolator = interpolator;
		return this;
	}

	public TimeInterpolator getInterpolator() {
		return interpolator;
	}

	public String[] getTransitionProperties() {
		return null;
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	public void setMatchOrder(int... matches) {
		if (matches == null || matches.length == 0) {
			matchOrder = DEFAULT_MATCH_ORDER;
		} else {
			for (int i = 0; i < matches.length; i++) {
				int match = matches[i];
				if (!isValidMatch(match)) {
					throw new IllegalArgumentException("matches contains invalid value");
				}
				if (alreadyContains(matches, i)) {
					throw new IllegalArgumentException("matches contains a duplicate value");
				}
			}
			matchOrder = matches.clone();
		}
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	private static boolean isValidMatch(int match) {
		return (match >= MATCH_INSTANCE && match <= MATCH_ITEM_ID);
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	private static boolean alreadyContains(int[] array, int searchIndex) {
		int value = array[searchIndex];
		for (int i = 0; i < searchIndex; i++) {
			if (array[i] == value) {
				return true;
			}
		}
		return false;
	}

	public void captureStartValues(TransitionValues transitionValues) {}

	public void captureEndValues(TransitionValues transitionValues) {}

	public Animator createAnimator(ViewGroup sceneRoot, TransitionValues startValues, TransitionValues endValues) {
		return null;
	}

	public boolean isTransitionRequired(TransitionValues startValues, TransitionValues endValues) {
		return startValues != null && endValues != null;
	}

	public Transition addTarget(int targetId) {
		if (targetId != 0)
			targetIds.add(targetId);
		return this;
	}

	public Transition addTarget(String targetName) {
		if (targetName != null)
			targetNames.add(targetName);
		return this;
	}

	public Transition addTarget(Class targetType) {
		if (targetType != null)
			targetTypes.add(targetType);
		return this;
	}

	public Transition addTarget(View target) {
		targets.add(target);
		return this;
	}

	public Transition removeTarget(int targetId) {
		if (targetId != 0)
			targetIds.remove((Integer)targetId);
		return this;
	}

	public Transition removeTarget(String targetName) {
		targetNames.remove(targetName);
		return this;
	}

	public Transition removeTarget(Class target) {
		targetTypes.remove(target);
		return this;
	}

	public Transition removeTarget(View target) {
		targets.remove(target);
		return this;
	}

	public Transition excludeTarget(int targetId, boolean exclude) {
		toggle(excludedIds, targetId != 0 ? (Integer)targetId : null, exclude);
		return this;
	}

	public Transition excludeTarget(String targetName, boolean exclude) {
		toggle(excludedNames, targetName, exclude);
		return this;
	}

	public Transition excludeTarget(View target, boolean exclude) {
		toggle(excludedTargets, target, exclude);
		return this;
	}

	public Transition excludeTarget(Class type, boolean exclude) {
		toggle(excludedTypes, type, exclude);
		return this;
	}

	public Transition excludeChildren(int targetId, boolean exclude) {
		toggle(excludedChildIds, targetId != 0 ? (Integer)targetId : null, exclude);
		return this;
	}

	public Transition excludeChildren(View target, boolean exclude) {
		toggle(excludedChildren, target, exclude);
		return this;
	}

	public Transition excludeChildren(Class type, boolean exclude) {
		toggle(excludedChildTypes, type, exclude);
		return this;
	}

	private static <T> void toggle(ArrayList<T> list, T item, boolean add) {
		if (item == null)
			return;
		if (add) {
			if (!list.contains(item))
				list.add(item);
		} else {
			list.remove(item);
		}
	}

	public List<Integer> getTargetIds() {
		return targetIds;
	}

	public List<View> getTargets() {
		return targets;
	}

	public List<String> getTargetNames() {
		return targetNames;
	}

	public List<Class> getTargetTypes() {
		return targetTypes;
	}

	public Transition addListener(TransitionListener listener) {
		listeners.add(listener);
		return this;
	}

	public Transition removeListener(TransitionListener listener) {
		listeners.remove(listener);
		return this;
	}

	public void setEpicenterCallback(EpicenterCallback epicenterCallback) {
		this.epicenterCallback = epicenterCallback;
	}

	public EpicenterCallback getEpicenterCallback() {
		return epicenterCallback;
	}

	public Rect getEpicenter() {
		return epicenterCallback != null ? epicenterCallback.onGetEpicenter(this) : null;
	}

	public String getName() {
		return name;
	}

	/* A copy with this one's settings, targets, exclusions and listeners, none shared with it. */
	@Override
	public Transition clone() {
		try {
			Transition clone = (Transition)super.clone();
			clone.targetIds = new ArrayList<>(targetIds);
			clone.targets = new ArrayList<>(targets);
			clone.targetNames = new ArrayList<>(targetNames);
			clone.targetTypes = new ArrayList<>(targetTypes);
			clone.excludedIds = new ArrayList<>(excludedIds);
			clone.excludedTargets = new ArrayList<>(excludedTargets);
			clone.excludedNames = new ArrayList<>(excludedNames);
			clone.excludedTypes = new ArrayList<>(excludedTypes);
			clone.excludedChildIds = new ArrayList<>(excludedChildIds);
			clone.excludedChildren = new ArrayList<>(excludedChildren);
			clone.excludedChildTypes = new ArrayList<>(excludedChildTypes);
			clone.listeners = new ArrayList<>(listeners);
			return clone;
		} catch (CloneNotSupportedException e) {
			throw new AssertionError(e);
		}
	}

	@Override
	public String toString() {
		return toString("");
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	String toString(String indent) {
		String result = indent + getClass().getSimpleName() + "@" +
		                Integer.toHexString(hashCode()) + ": ";
		if (duration != -1) {
			result += "dur(" + duration + ") ";
		}
		if (startDelay != -1) {
			result += "dly(" + startDelay + ") ";
		}
		if (interpolator != null) {
			result += "interp(" + interpolator + ") ";
		}
		if (targetIds.size() > 0 || targets.size() > 0) {
			result += "tgts(";
			if (targetIds.size() > 0) {
				for (int i = 0; i < targetIds.size(); ++i) {
					if (i > 0) {
						result += ", ";
					}
					result += targetIds.get(i);
				}
			}
			if (targets.size() > 0) {
				for (int i = 0; i < targets.size(); ++i) {
					if (i > 0) {
						result += ", ";
					}
					result += targets.get(i);
				}
			}
			result += ")";
		}
		return result;
	}

	/* AOSP's five methods, as defaults where AOSP's are abstract: a listener implements only the
	 * calls it wants. */
	public static interface TransitionListener {
		default void onTransitionStart(Transition transition) {}

		default void onTransitionEnd(Transition transition) {}

		default void onTransitionCancel(Transition transition) {}

		default void onTransitionPause(Transition transition) {}

		default void onTransitionResume(Transition transition) {}
	}

	public static abstract class EpicenterCallback {
		public abstract Rect onGetEpicenter(Transition transition);
	}
}
