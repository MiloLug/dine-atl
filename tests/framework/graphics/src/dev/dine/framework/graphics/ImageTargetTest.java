// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.ImageView;

// ImageView picks its pre-N behaviour by the target SDK of its own app: in a VM of several apps (test
// framework --one-vm, graphics targets 27 and permissions-legacy 22) an earlier app must not pick it.
public class ImageTargetTest extends android.test.InstrumentationTestCase {
	// before 24 an image's drawable is visible with the view's own visibility, later only in a shown window
	private boolean shownDetached(final Context context) {
		final ColorDrawable drawable = new ColorDrawable(0xff00ff00);
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				new ImageView(context).setImageDrawable(drawable);
			}
		});
		return drawable.isVisible();
	}

	private Context targeting(int version) {
		Context context = getInstrumentation().getTargetContext();
		final ApplicationInfo info = new ApplicationInfo(context.getApplicationInfo());
		info.targetSdkVersion = version;
		return new ContextWrapper(context) {
			@Override
			public ApplicationInfo getApplicationInfo() {
				return info;
			}
		};
	}

	// a 10x10 image in a view 200 high, its width free
	private int adjustedWidth(final Context context) {
		final int[] width = new int[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				ImageView image = new ImageView(context);
				image.setImageBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888));
				image.setAdjustViewBounds(true);
				image.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
						View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
				width[0] = image.getMeasuredWidth();
			}
		});
		return width[0];
	}

	public void testADetachedImageIsHiddenFromN() {
		assertFalse(shownDetached(getInstrumentation().getTargetContext()));
	}

	public void testVisibilityFollowsTheViewsTarget() {
		assertTrue(shownDetached(targeting(23)));
		assertFalse(shownDetached(targeting(24)));
	}

	public void testAdjustedBoundsFollowTheViewsTarget() {
		assertEquals(10, adjustedWidth(targeting(17)));
		assertEquals(200, adjustedWidth(targeting(18)));
	}
}
