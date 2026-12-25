// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;

public class IconTest extends android.test.InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	public void testAResourceIconLoads() {
		Icon icon = Icon.createWithResource(context().getPackageName(), R.drawable.photo);
		assertEquals(Icon.TYPE_RESOURCE, icon.getType());
		assertEquals(R.drawable.photo, icon.getResId());
		Drawable drawable = icon.loadDrawable(context());
		assertNotNull(drawable);
		assertEquals(64, drawable.getIntrinsicWidth());
	}

	public void testAContextResourceIconLoads() {
		Icon icon = Icon.createWithResource(context(), R.drawable.photo);
		assertEquals(context().getPackageName(), icon.getResPackage());
		assertNotNull(icon.loadDrawable(context()));
	}

	public void testABitmapIconLoadsThatBitmap() {
		Bitmap bitmap = Bitmap.createBitmap(3, 2, Bitmap.Config.ARGB_8888);
		Icon icon = Icon.createWithBitmap(bitmap);
		assertEquals(Icon.TYPE_BITMAP, icon.getType());
		Drawable drawable = icon.loadDrawable(context());
		assertTrue(drawable instanceof BitmapDrawable);
		assertSame(bitmap, ((BitmapDrawable)drawable).getBitmap());
	}

	public void testANullBitmapThrows() {
		try {
			Icon.createWithBitmap(null);
			fail();
		} catch (IllegalArgumentException e) {
		}
	}
}
