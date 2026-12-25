/* Portions Copyright (C) 2007 The Android Open Source Project, from location/java/android/location/Geocoder.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.location;

import android.content.Context;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/* No geocode provider (general-todo ATL-297): every lookup answers an empty list, as AOSP's
 * LocationManagerService does without one. */
public final class Geocoder {
	public static boolean isPresent() {
		return false;
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public Geocoder(Context context, Locale locale) {
		if (locale == null) {
			throw new NullPointerException("locale == null");
		}
	}

	public Geocoder(Context context) {
		this(context, Locale.getDefault());
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public List<Address> getFromLocation(double latitude, double longitude, int maxResults)
	    throws IOException {
		if (latitude < -90.0 || latitude > 90.0) {
			throw new IllegalArgumentException("latitude == " + latitude);
		}
		if (longitude < -180.0 || longitude > 180.0) {
			throw new IllegalArgumentException("longitude == " + longitude);
		}
		return new ArrayList<Address>();
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public List<Address> getFromLocationName(String locationName, int maxResults) throws IOException {
		if (locationName == null) {
			throw new IllegalArgumentException("locationName == null");
		}
		return new ArrayList<Address>();
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public List<Address> getFromLocationName(String locationName, int maxResults,
	                                         double lowerLeftLatitude, double lowerLeftLongitude,
	                                         double upperRightLatitude, double upperRightLongitude) throws IOException {
		if (locationName == null) {
			throw new IllegalArgumentException("locationName == null");
		}
		if (lowerLeftLatitude < -90.0 || lowerLeftLatitude > 90.0) {
			throw new IllegalArgumentException("lowerLeftLatitude == " + lowerLeftLatitude);
		}
		if (lowerLeftLongitude < -180.0 || lowerLeftLongitude > 180.0) {
			throw new IllegalArgumentException("lowerLeftLongitude == " + lowerLeftLongitude);
		}
		if (upperRightLatitude < -90.0 || upperRightLatitude > 90.0) {
			throw new IllegalArgumentException("upperRightLatitude == " + upperRightLatitude);
		}
		if (upperRightLongitude < -180.0 || upperRightLongitude > 180.0) {
			throw new IllegalArgumentException("upperRightLongitude == " + upperRightLongitude);
		}
		return new ArrayList<Address>();
	}
}
