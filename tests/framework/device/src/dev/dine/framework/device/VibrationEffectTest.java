// SPDX-License-Identifier: MIT
package dev.dine.framework.device;

import android.os.VibrationEffect;
import java.util.Arrays;

// VibrationEffect's validation and shapes, as AOSP's
public class VibrationEffectTest extends android.test.InstrumentationTestCase {
	private static final int D = VibrationEffect.DEFAULT_AMPLITUDE;

	private static void assertInvalid(String what, Runnable make) {
		try {
			make.run();
			fail(what + " was accepted");
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testOneShotValidation() {
		assertInvalid("a zero duration", () -> VibrationEffect.createOneShot(0, D));
		assertInvalid("a negative duration", () -> VibrationEffect.createOneShot(-1, D));
		assertInvalid("amplitude 0", () -> VibrationEffect.createOneShot(10, 0));
		assertInvalid("amplitude 256", () -> VibrationEffect.createOneShot(10, 256));
		assertInvalid("amplitude -2", () -> VibrationEffect.createOneShot(10, -2));
		VibrationEffect.createOneShot(1, 1);
		VibrationEffect.createOneShot(1, 255);
		assertEquals(10, VibrationEffect.createOneShot(10, D).getDuration());
	}

	public void testWaveformValidation() {
		assertInvalid("arrays of two lengths", () -> VibrationEffect.createWaveform(new long[] {10, 10}, new int[] {0}, -1));
		assertInvalid("no non-zero timing", () -> VibrationEffect.createWaveform(new long[] {0, 0}, -1));
		assertInvalid("a negative timing", () -> VibrationEffect.createWaveform(new long[] {10, -1}, -1));
		assertInvalid("amplitude 256", () -> VibrationEffect.createWaveform(new long[] {10}, new int[] {256}, -1));
		assertInvalid("amplitude -2", () -> VibrationEffect.createWaveform(new long[] {10}, new int[] {-2}, -1));
		assertInvalid("repeat -2", () -> VibrationEffect.createWaveform(new long[] {10, 10}, -2));
		assertInvalid("a repeat past the end", () -> VibrationEffect.createWaveform(new long[] {10, 10}, 2));
		VibrationEffect.createWaveform(new long[] {0, 10}, new int[] {0, 0}, 1);
	}

	public void testWaveformShapes() {
		VibrationEffect.Waveform waveform = (VibrationEffect.Waveform)VibrationEffect.createWaveform(new long[] {5, 10, 15, 20, 25}, -1);
		assertEquals("off, then on at the default amplitude, by turns", Arrays.toString(new int[] {0, D, 0, D, 0}),
		             Arrays.toString(waveform.getAmplitudes()));
		assertEquals(75, waveform.getDuration());
		assertEquals(Long.MAX_VALUE, VibrationEffect.createWaveform(new long[] {5, 10}, 0).getDuration());
	}

	public void testPrebakedEffects() {
		VibrationEffect.Prebaked click = (VibrationEffect.Prebaked)VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK);
		assertEquals(VibrationEffect.EFFECT_CLICK, click.getId());
		assertTrue(click.shouldFallback());
		assertEquals(VibrationEffect.EFFECT_STRENGTH_MEDIUM, click.getEffectStrength());
		assertEquals(-1, click.getDuration());
		assertFalse(((VibrationEffect.Prebaked)VibrationEffect.get(VibrationEffect.EFFECT_TICK, false)).shouldFallback());
		VibrationEffect.get(VibrationEffect.RINGTONES[14]);
		assertInvalid("an unknown effect", () -> VibrationEffect.createPredefined(99));
		assertInvalid("a strength of 3", () -> click.setEffectStrength(3));
	}
}
