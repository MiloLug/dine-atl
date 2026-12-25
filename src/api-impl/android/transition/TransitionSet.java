/* Portions Copyright (C) 2013 The Android Open Source Project, from core/java/android/transition/TransitionSet.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.transition;

import android.animation.TimeInterpolator;
import android.content.Context;
import android.content.res.TypedArray;
import android.util.AndroidRuntimeException;
import android.util.AttributeSet;
import com.android.internal.R;
import java.util.ArrayList;

/* AOSP's children, ordering and settings passed down; like Transition, it never runs. */
public class TransitionSet extends Transition {
	public static final int ORDERING_TOGETHER = 0;
	public static final int ORDERING_SEQUENTIAL = 1;

	private ArrayList<Transition> transitions = new ArrayList<>();
	private boolean playTogether = true;
	private boolean interpolatorSet;

	public TransitionSet() {}

	/* Copyright (C) 2013 The Android Open Source Project */
	public TransitionSet(Context context, AttributeSet attrs) {
		super(context, attrs);
		TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.TransitionSet);
		int ordering = a.getInt(R.styleable.TransitionSet_transitionOrdering,
		                        TransitionSet.ORDERING_TOGETHER);
		setOrdering(ordering);
		a.recycle();
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	public TransitionSet setOrdering(int ordering) {
		switch (ordering) {
			case ORDERING_SEQUENTIAL:
				playTogether = false;
				break;
			case ORDERING_TOGETHER:
				playTogether = true;
				break;
			default:
				throw new AndroidRuntimeException("Invalid parameter for TransitionSet " +
				                                  "ordering: " + ordering);
		}
		return this;
	}

	public int getOrdering() {
		return playTogether ? ORDERING_TOGETHER : ORDERING_SEQUENTIAL;
	}

	/* A child takes this set's duration, interpolator and epicenter callback when set, as AOSP's. */
	public TransitionSet addTransition(Transition transition) {
		if (transition != null) {
			transitions.add(transition);
			if (getDuration() >= 0)
				transition.setDuration(getDuration());
			if (interpolatorSet)
				transition.setInterpolator(getInterpolator());
			if (getEpicenterCallback() != null)
				transition.setEpicenterCallback(getEpicenterCallback());
		}
		return this;
	}

	public TransitionSet removeTransition(Transition transition) {
		transitions.remove(transition);
		return this;
	}

	public int getTransitionCount() {
		return transitions.size();
	}

	public Transition getTransitionAt(int index) {
		if (index < 0 || index >= transitions.size())
			return null;
		return transitions.get(index);
	}

	/* Transition's attribute constructor calls the setters before this class's fields exist. */
	@Override
	public TransitionSet setDuration(long duration) {
		super.setDuration(duration);
		if (duration >= 0 && transitions != null) {
			for (Transition transition : transitions)
				transition.setDuration(duration);
		}
		return this;
	}

	@Override
	public TransitionSet setStartDelay(long startDelay) {
		return (TransitionSet)super.setStartDelay(startDelay);
	}

	@Override
	public TransitionSet setInterpolator(TimeInterpolator interpolator) {
		interpolatorSet = true;
		super.setInterpolator(interpolator);
		if (transitions != null) {
			for (Transition transition : transitions)
				transition.setInterpolator(interpolator);
		}
		return this;
	}

	@Override
	public void setEpicenterCallback(EpicenterCallback epicenterCallback) {
		super.setEpicenterCallback(epicenterCallback);
		for (Transition transition : transitions)
			transition.setEpicenterCallback(epicenterCallback);
	}

	@Override
	public TransitionSet addTarget(android.view.View target) {
		return (TransitionSet)super.addTarget(target);
	}

	@Override
	public TransitionSet addTarget(int targetId) {
		return (TransitionSet)super.addTarget(targetId);
	}

	@Override
	public TransitionSet addTarget(String targetName) {
		return (TransitionSet)super.addTarget(targetName);
	}

	@Override
	public TransitionSet addTarget(Class targetType) {
		return (TransitionSet)super.addTarget(targetType);
	}

	@Override
	public TransitionSet removeTarget(int targetId) {
		return (TransitionSet)super.removeTarget(targetId);
	}

	@Override
	public TransitionSet removeTarget(android.view.View target) {
		return (TransitionSet)super.removeTarget(target);
	}

	@Override
	public TransitionSet removeTarget(Class target) {
		return (TransitionSet)super.removeTarget(target);
	}

	@Override
	public TransitionSet removeTarget(String target) {
		return (TransitionSet)super.removeTarget(target);
	}

	@Override
	public TransitionSet addListener(TransitionListener listener) {
		return (TransitionSet)super.addListener(listener);
	}

	@Override
	public TransitionSet removeListener(TransitionListener listener) {
		return (TransitionSet)super.removeListener(listener);
	}

	@Override
	String toString(String indent) {
		String result = super.toString(indent);
		for (int i = 0; i < transitions.size(); ++i)
			result += "\n" + transitions.get(i).toString(indent + "  ");
		return result;
	}

	@Override
	public TransitionSet clone() {
		TransitionSet clone = (TransitionSet)super.clone();
		clone.transitions = new ArrayList<>();
		for (Transition transition : transitions)
			clone.transitions.add(transition.clone());
		return clone;
	}
}
