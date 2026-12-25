// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.content.Context;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

public class InflaterTest extends android.test.InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	public void testAFactoryIsAskedForEachView() {
		final List<String> asked = new ArrayList<>();
		final TextView own = new TextView(context());
		LayoutInflater inflater = LayoutInflater.from(context()).cloneInContext(context());
		inflater.setFactory(new LayoutInflater.Factory() {
			public View onCreateView(String name, Context context, AttributeSet attrs) {
				asked.add(name);
				return name.equals("TextView") ? own : null;
			}
		});
		View row = inflater.inflate(android.R.layout.simple_list_item_1, null);
		assertEquals("[TextView]", asked.toString());
		assertSame(own, row);
		try {
			inflater.setFactory(inflater.getFactory());
			fail("a second factory");
		} catch (IllegalStateException expected) {
		}
	}

	public void testAMissingClassThrows() throws Exception {
		LayoutInflater inflater = LayoutInflater.from(context()).cloneInContext(context());
		assertTrue(inflater.createView("TextView", "android.widget.", null) instanceof TextView);
		try {
			inflater.createView("Missing", "dev.dine.", null);
			fail("a missing class");
		} catch (ClassNotFoundException expected) {
		}
	}
}
