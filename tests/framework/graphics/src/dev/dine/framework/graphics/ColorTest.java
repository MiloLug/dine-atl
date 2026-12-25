// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.graphics.Color;
import junit.framework.TestCase;

public class ColorTest extends TestCase {
	private static void assertHsv(int color, float hue, float saturation, float value) {
		float[] hsv = new float[3];
		Color.colorToHSV(color, hsv);
		assertEquals("hue", hue, hsv[0], 0.5f);
		assertEquals("saturation", saturation, hsv[1], 0.005f);
		assertEquals("value", value, hsv[2], 0.005f);
	}

	public void testChannels() {
		int color = Color.argb(0x12, 0x34, 0x56, 0x78);
		assertEquals(0x12345678, color);
		assertEquals(0x12, Color.alpha(color));
		assertEquals(0x34, Color.red(color));
		assertEquals(0x56, Color.green(color));
		assertEquals(0x78, Color.blue(color));
		assertEquals(0xff345678, Color.rgb(0x34, 0x56, 0x78));
		assertEquals(0x80ff0000, Color.argb(0.5f, 1f, 0f, 0f));
	}

	public void testParseColor() {
		assertEquals(0xff123456, Color.parseColor("#123456"));
		assertEquals(0x80123456, Color.parseColor("#80123456"));
		assertEquals(Color.RED, Color.parseColor("RED"));
		assertEquals(0xff888888, Color.parseColor("grey"));
		for (String wrong : new String[] {"#123", "#1234567", "no color"}) {
			try {
				Color.parseColor(wrong);
				fail(wrong);
			} catch (IllegalArgumentException e) {
			}
		}
	}

	public void testColorToHsv() {
		assertHsv(Color.RED, 0, 1, 1);
		assertHsv(Color.GREEN, 120, 1, 1);
		assertHsv(Color.BLUE, 240, 1, 1);
		assertHsv(Color.MAGENTA, 300, 1, 1);
		assertHsv(0xff808080, 0, 0, 0.502f);
		assertHsv(Color.BLACK, 0, 0, 0);
	}

	public void testHsvToColor() {
		assertEquals(Color.YELLOW, Color.HSVToColor(new float[] {60, 1, 1}));
		assertEquals(0x40ff00ff, Color.HSVToColor(0x40, new float[] {300, 1, 1}));
		assertEquals(Color.RED, Color.HSVToColor(new float[] {360, 2, 2})); // out of range: pinned
		for (int color : new int[] {0xff123456, 0xfffedcba, 0xff40a020, 0xff7f7f7f}) {
			float[] hsv = new float[3];
			Color.colorToHSV(color, hsv);
			assertEquals(color, Color.HSVToColor(hsv));
		}
	}

	public void testColorInstance() {
		Color color = Color.valueOf(0x80ff0000);
		assertEquals(0x80ff0000, color.toArgb());
		assertEquals(1f, color.red());
		assertEquals(0f, color.green());
		assertEquals(0x80 / 255f, color.alpha(), 1e-6f);
		assertEquals(color, Color.valueOf(0x80ff0000));
		assertEquals(0x80ff0000, Color.toArgb(Color.pack(0x80ff0000)));
	}
}
