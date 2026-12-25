// SPDX-License-Identifier: MIT
package dev.dine.framework.device;

import android.content.Context;
import android.location.Geocoder;
import java.util.Locale;

// No geocode provider (general-todo ATL-297): lookups answer nothing, as AOSP's without one
public class GeocoderTest extends android.test.InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	public void testLookupsFindNothing() throws Exception {
		Geocoder geocoder = new Geocoder(context(), Locale.US);
		assertFalse(Geocoder.isPresent());
		assertTrue(geocoder.getFromLocation(52.52, 13.405, 1).isEmpty());
		assertTrue(geocoder.getFromLocationName("Berlin", 1).isEmpty());
	}

	public void testBadArgumentsThrow() throws Exception {
		try {
			new Geocoder(context(), null);
			fail();
		} catch (NullPointerException e) {
		}
		Geocoder geocoder = new Geocoder(context());
		try {
			geocoder.getFromLocation(91, 0, 1);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("latitude == 91.0", e.getMessage());
		}
		try {
			geocoder.getFromLocationName(null, 1);
			fail();
		} catch (IllegalArgumentException e) {
		}
	}
}
