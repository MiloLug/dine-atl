// SPDX-License-Identifier: MIT
package dev.dine.framework.device;

import android.hardware.SensorManager;

// SensorManager's static math; the expected values are what AOSP's own SensorManager.java gives
// for these inputs on a host JDK
public class SensorMathTest extends junit.framework.TestCase {
	private static final float EPSILON = 1e-5f;
	private static final float[] GRAVITY = {0.5f, 1.2f, 9.6f}, GEOMAGNETIC = {22.5f, 5.1f, -40.3f};
	private static final float[] R = {0.3792897f, -0.9203581f, 0.0952901f, 0.92383736f, 0.37094104f, -0.09448416f, 0.051612258f, 0.12386943f, 0.9909554f};
	private static final float[] I = {1.0f, 0.0f, 0.0f, 0.0f, 0.57036686f, -0.82139f, 0.0f, 0.82139f, 0.57036686f};
	private static final float[] RV5 = {0.1f, -0.2f, 0.3f, 0.927362f, 0.05f}, RV3 = {0.1f, -0.2f, 0.3f}, RV4 = {0.1f, -0.2f, 0.3f, 0.927362f};
	private static final float[] FROM_RV = {0.74f, -0.59641725f, -0.31094483f, 0.5164172f, 0.8f, -0.30547243f, 0.43094483f, 0.06547241f, 0.90000004f};

	private static void assertFloats(float[] expected, float[] actual) {
		assertEquals("length", expected.length, actual.length);
		for (int i = 0; i < expected.length; i++)
			assertEquals("[" + i + "]", expected[i], actual[i], EPSILON);
	}

	private static float[] fourByFour(float[] m) {
		return new float[] {m[0], m[1], m[2], 0, m[3], m[4], m[5], 0, m[6], m[7], m[8], 0, 0, 0, 0, 1};
	}

	public void testRotationMatrix() {
		float[] r = new float[9], i = new float[9];
		assertTrue(SensorManager.getRotationMatrix(r, i, GRAVITY, GEOMAGNETIC));
		assertFloats(R, r);
		assertFloats(I, i);
		float[] r16 = new float[16], i16 = new float[16];
		assertTrue(SensorManager.getRotationMatrix(r16, i16, GRAVITY, GEOMAGNETIC));
		assertFloats(fourByFour(R), r16);
		assertFloats(fourByFour(I), i16);
	}

	public void testRotationMatrixInFreeFall() {
		assertFalse(SensorManager.getRotationMatrix(new float[9], null, new float[] {0, 0, 0.5f}, GEOMAGNETIC));
	}

	public void testInclination() {
		assertEquals(-0.9638439f, SensorManager.getInclination(I), EPSILON);
		assertEquals(-0.9638439f, SensorManager.getInclination(fourByFour(I)), EPSILON);
	}

	public void testRemapCoordinateSystem() {
		float[] out = new float[9];
		assertTrue(SensorManager.remapCoordinateSystem(R, SensorManager.AXIS_X, SensorManager.AXIS_Z, out));
		assertFloats(new float[] {0.3792897f, -0.0952901f, -0.9203581f, 0.92383736f, 0.09448416f, 0.37094104f, 0.051612258f, -0.9909554f, 0.12386943f}, out);
		assertTrue(SensorManager.remapCoordinateSystem(R, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, out));
		assertFloats(new float[] {-0.9203581f, -0.3792897f, 0.0952901f, 0.37094104f, -0.92383736f, -0.09448416f, 0.12386943f, -0.051612258f, 0.9909554f}, out);
		assertFalse("two axes the same", SensorManager.remapCoordinateSystem(R, SensorManager.AXIS_X, SensorManager.AXIS_X, out));
		float[] out16 = new float[16];
		assertTrue(SensorManager.remapCoordinateSystem(fourByFour(R), SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, out16));
		assertFloats(new float[] {0.9203581f, 0.3792897f, 0.0952901f, 0.0f, -0.37094104f, 0.92383736f, -0.09448416f, 0.0f, -0.12386943f, 0.051612258f, 0.9909554f, 0.0f, 0.0f, 0.0f, 0.0f, 1.0f}, out16);
	}

	public void testOrientation() {
		float[] expected = {-1.1876721f, -0.1241884f, -0.05203631f};
		assertFloats(expected, SensorManager.getOrientation(R, new float[3]));
		assertFloats(expected, SensorManager.getOrientation(fourByFour(R), new float[3]));
	}

	public void testAltitude() {
		assertEquals(988.6464f, SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, 900f), 1e-2f);
	}

	public void testRotationMatrixFromVector() {
		float[] r = new float[9];
		SensorManager.getRotationMatrixFromVector(r, RV5);
		assertFloats(FROM_RV, r);
		SensorManager.getRotationMatrixFromVector(r, RV4);
		assertFloats(FROM_RV, r);
		float[] r16 = new float[16];
		SensorManager.getRotationMatrixFromVector(r16, RV3);
		assertFloats(new float[] {0.74f, -0.5964171f, -0.31094474f, 0.0f, 0.5164171f, 0.8f, -0.30547237f, 0.0f, 0.43094474f, 0.065472364f, 0.90000004f, 0.0f, 0.0f, 0.0f, 0.0f, 1.0f}, r16);
	}

	public void testQuaternionFromVector() {
		float[] q = new float[4];
		SensorManager.getQuaternionFromVector(q, RV3);
		assertFloats(new float[] {0.92736185f, 0.1f, -0.2f, 0.3f}, q);
		SensorManager.getQuaternionFromVector(q, RV4);
		assertFloats(new float[] {0.927362f, 0.1f, -0.2f, 0.3f}, q);
	}

	public void testAngleChange() {
		float[] previous = new float[9], change = new float[3];
		SensorManager.getRotationMatrixFromVector(previous, new float[] {0.05f, 0.1f, -0.1f});
		SensorManager.getAngleChange(change, FROM_RV, previous);
		assertFloats(new float[] {-0.8390706f, 0.14372326f, -0.526946f}, change);
	}
}
