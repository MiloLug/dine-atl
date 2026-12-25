/* Portions Copyright (C) 2014 The Android Open Source Project, from
 * graphics/java/android/graphics/drawable/AnimatedStateListDrawable.java at android-17.0.0_r2, Apache License 2.0;
 * see licensing/AOSP.md. */

package android.graphics.drawable;

import android.content.res.Resources;

/* A StateListDrawable: its <transition> elements are skipped, so a state change switches at once. */
public class AnimatedStateListDrawable extends StateListDrawable {
	private AnimatedStateListState mState;

	public AnimatedStateListDrawable() {
		this(null, null);
	}

	/* Copyright (C) 2014 The Android Open Source Project */
	private AnimatedStateListDrawable(AnimatedStateListState state, Resources res) {
		super(null);
		setConstantState(new AnimatedStateListState(state, this, res));
		onStateChange(getState());
	}

	public void addState(int[] stateSet, Drawable drawable, int id) {
		addState(stateSet, drawable);
	}

	public <T extends Drawable & Animatable> void addTransition(int fromId, int toId, T transition, boolean reversible) {}

	/* Copyright (C) 2014 The Android Open Source Project */
	@Override
	StateListState cloneConstantState() {
		return new AnimatedStateListState(mState, this, null);
	}

	@Override
	protected void setConstantState(DrawableContainerState state) {
		super.setConstantState(state);
		mState = (AnimatedStateListState)state;
	}

	private static class AnimatedStateListState extends StateListState {
		AnimatedStateListState(AnimatedStateListState orig, AnimatedStateListDrawable owner, Resources res) {
			super(orig, owner, res);
		}

		@Override
		public Drawable newDrawable() {
			return new AnimatedStateListDrawable(this, null);
		}

		@Override
		public Drawable newDrawable(Resources res) {
			return new AnimatedStateListDrawable(this, res);
		}
	}
}
