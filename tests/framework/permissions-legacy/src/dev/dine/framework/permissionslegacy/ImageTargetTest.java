// SPDX-License-Identifier: MIT
package dev.dine.framework.permissionslegacy;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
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

	public void testADetachedImageIsVisibleBeforeN() {
		assertTrue(shownDetached(getInstrumentation().getTargetContext()));
	}
}
