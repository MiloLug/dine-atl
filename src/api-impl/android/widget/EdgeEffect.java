/* SPDX-License-Identifier: MIT */

package android.widget;

import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.util.AttributeSet;

/** Shows nothing and is always finished: the toolkit's scrollers have their own end effect. */
public class EdgeEffect {
	public static final BlendMode DEFAULT_BLEND_MODE = BlendMode.SRC_ATOP;

	private int color;
	private BlendMode blendMode = DEFAULT_BLEND_MODE;

	public EdgeEffect(Context context) {
		this(context, null);
	}

	public EdgeEffect(Context context, AttributeSet attrs) {
	}

	public void setSize(int width, int height) {
	}

	public boolean isFinished() {
		return true;
	}

	public void finish() {
	}

	public void onPull(float deltaDistance) {
	}

	public void onPull(float deltaDistance, float displacement) {
	}

	/** Returns how much of the pull was used. */
	public float onPullDistance(float deltaDistance, float displacement) {
		return 0;
	}

	public float getDistance() {
		return 0;
	}

	public void onRelease() {
	}

	public void onAbsorb(int velocity) {
	}

	public void setColor(int color) {
		this.color = color;
	}

	public int getColor() {
		return color;
	}

	public void setBlendMode(BlendMode blendMode) {
		this.blendMode = blendMode;
	}

	public BlendMode getBlendMode() {
		return blendMode;
	}

	/** Returns whether another frame is wanted. */
	public boolean draw(Canvas canvas) {
		return false;
	}

	public int getMaxHeight() {
		return 0;
	}
}
