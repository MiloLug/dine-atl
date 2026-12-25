// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.animation.IntEvaluator;
import android.animation.Keyframe;
import android.animation.PropertyValuesHolder;

public class PropertyValuesHolderTest extends android.test.InstrumentationTestCase {
	public static class Target {
		private int size = 4;
		Object label;

		public int getSize() {
			return size;
		}

		public void setSize(int size) {
			this.size = size;
		}

		public void setLabel(Integer label) {
			this.label = label;
		}
	}

	private static void at(PropertyValuesHolder holder, Target target, float fraction) {
		holder.calculateValue(fraction);
		holder.setAnimatedValue(target);
	}

	public void testOneValueStartsAtTheGetters() {
		Target target = new Target();
		PropertyValuesHolder holder = PropertyValuesHolder.ofInt("size", 14);
		holder.setupSetterAndGetter(target);
		holder.init();
		at(holder, target, 0.5f);
		assertEquals(9, target.size);
		at(holder, target, 1);
		assertEquals(14, target.size);
	}

	public void testKeyframesAndObjects() {
		Target target = new Target();
		PropertyValuesHolder frames = PropertyValuesHolder.ofKeyframe("size", Keyframe.ofInt(0, 0), Keyframe.ofInt(0.25f, 100), Keyframe.ofInt(1, 40));
		frames.setupSetterAndGetter(target);
		frames.init();
		at(frames, target, 0.25f);
		assertEquals(100, target.size);
		at(frames, target, 0.625f);
		assertEquals(70, target.size);
		PropertyValuesHolder object = PropertyValuesHolder.ofObject("label", new IntEvaluator(), 10, 20);
		object.setupSetterAndGetter(target);
		object.init();
		at(object, target, 0.5f);
		assertEquals(15, target.label);
	}

	public void testAMissingSetterIsNotThrown() {
		Target target = new Target();
		PropertyValuesHolder holder = PropertyValuesHolder.ofInt("missing", 1, 2);
		holder.setupSetterAndGetter(target);
		holder.init();
		at(holder, target, 1);
		assertEquals(4, target.size);
	}
}
