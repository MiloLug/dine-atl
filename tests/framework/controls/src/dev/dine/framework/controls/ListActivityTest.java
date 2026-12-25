// SPDX-License-Identifier: MIT
package dev.dine.framework.controls;

import android.content.Intent;
import android.widget.ListView;

public class ListActivityTest extends android.test.InstrumentationTestCase {
	public void testARowClickReachesOnListItemClick() {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), RowsActivity.class);
		RowsActivity activity = (RowsActivity)getInstrumentation().startActivitySync(intent);
		getInstrumentation().runOnMainSync(() -> {
			ListView list = activity.getListView();
			list.performItemClick(list.getChildAt(1), 1, 1);
		});
		assertEquals("[1 two true]", activity.clicks.toString());
	}
}
