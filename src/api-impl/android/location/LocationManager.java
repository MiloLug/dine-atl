/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from frameworks/base
 * location/java/android/location/LocationManager.java,
 * services/core/java/com/android/server/LocationManagerService.java and
 * services/core/java/com/android/server/location/PassiveProvider.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. The rest is ours, MIT.
 */

package android.location;

import android.Manifest;
import android.atl.ATLLoadedApp;
import android.atl.ATLPermissions;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import com.android.internal.location.ProviderProperties;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One per app (ATLLoadedApp.locationManager). A listener's record per provider is a request of the
 * shared location service, withheld (AOSP's app op) while the app lacks the provider's permission.
 */
public class LocationManager {
	public static final String NETWORK_PROVIDER = "network";
	public static final String GPS_PROVIDER = "gps";
	public static final String PASSIVE_PROVIDER = "passive";
	/** @hide */
	public static final String FUSED_PROVIDER = "fused";
	public static final String KEY_PROXIMITY_ENTERING = "entering";
	public static final String KEY_STATUS_CHANGED = "status";
	public static final String KEY_PROVIDER_ENABLED = "providerEnabled";
	public static final String KEY_LOCATION_CHANGED = "location";
	public static final String PROVIDERS_CHANGED_ACTION = "android.location.PROVIDERS_CHANGED";
	public static final String EXTRA_PROVIDER_NAME = "android.location.extra.PROVIDER_NAME";
	public static final String MODE_CHANGED_ACTION = "android.location.MODE_CHANGED";

	/* Copyright (C) 2007 The Android Open Source Project: LocationManagerService's levels */
	private static final int RESOLUTION_LEVEL_NONE = 0;
	private static final int RESOLUTION_LEVEL_COARSE = 1;
	private static final int RESOLUTION_LEVEL_FINE = 2;
	// LocationFudger.FASTEST_INTERVAL_MS: the fastest a coarse-only app gets fixes
	private static final long FASTEST_COARSE_INTERVAL_MS = 10 * 60 * 1000;

	/* Copyright (C) 2007 The Android Open Source Project: PassiveProvider.PROPERTIES */
	private static final ProviderProperties PASSIVE_PROPERTIES = new ProviderProperties(
	    false, false, false, false, false, false, false, Criteria.POWER_LOW, Criteria.ACCURACY_COARSE);

	// src/shared/location_service.h's
	private static final int PASSIVE_MASK = 0;
	private static final int TAKE_FIX = 1;
	private static final int TAKE_CHANGED = 2;
	// src/slots/device.h's DEVICE_FIX_*, Location's HAS_* masks
	private static final int HAS_ALTITUDE = 1, HAS_SPEED = 2, HAS_BEARING = 4, HAS_ACCURACY = 8,
	                         HAS_VERTICAL_ACCURACY = 32, HAS_SPEED_ACCURACY = 64, HAS_BEARING_ACCURACY = 128;

	private final ATLLoadedApp app;
	// taken before this; held while the app's permissions are read and the records' withheld flags set
	private final Object gate = new Object();
	private final HashMap<LocationListener, Transport> listeners = new HashMap<>(); // under this
	private final HashSet<GnssStatus.Callback> gnss_callbacks = new HashSet<>();     // under this

	/** @hide */
	public LocationManager(ATLLoadedApp app) {
		this.app = app;
	}

	private static final class Provider {
		final String name;
		final int index;
		final ProviderProperties properties;

		Provider(String name, int index, ProviderProperties properties) {
			this.name = name;
			this.index = index;
			this.properties = properties;
		}
	}

	/* The device slot's providers by name, read at each call: the test hooks' list grows. A later
	 * provider of a name (a test provider) takes the earlier one's place, as AOSP's addTestProvider
	 * removes a real provider of its name and adds itself last. */
	private static LinkedHashMap<String, Provider> slotProviders() {
		LinkedHashMap<String, Provider> providers = new LinkedHashMap<>();
		int[] ints = new int[2];
		boolean[] flags = new boolean[7];
		int n = nativeProviderCount();
		for (int i = 0; i < n; i++) {
			String name = nativeProvider(i, ints, flags);
			providers.remove(name);
			providers.put(name, new Provider(name, i, new ProviderProperties(flags[0], flags[1], flags[2], flags[3], flags[4], flags[5], flags[6], ints[1], ints[0])));
		}
		return providers;
	}

	private static List<String> allProviderNames() {
		List<String> names = new ArrayList<>();
		names.add(PASSIVE_PROVIDER);
		names.addAll(slotProviders().keySet());
		return names;
	}

	private static ProviderProperties propertiesOf(String name) {
		if (PASSIVE_PROVIDER.equals(name))
			return PASSIVE_PROPERTIES;
		Provider provider = slotProviders().get(name);
		return provider != null ? provider.properties : null;
	}

	/* Copyright (C) 2007 The Android Open Source Project: getMinimumResolutionLevelForProviderUseLocked */
	private static int getMinimumResolutionLevelForProviderUse(String provider) {
		if (GPS_PROVIDER.equals(provider) || PASSIVE_PROVIDER.equals(provider)) {
			// gps and passive providers require FINE permission
			return RESOLUTION_LEVEL_FINE;
		} else if (NETWORK_PROVIDER.equals(provider) || FUSED_PROVIDER.equals(provider)) {
			// network and fused providers are ok with COARSE or FINE
			return RESOLUTION_LEVEL_COARSE;
		} else {
			ProviderProperties properties = propertiesOf(provider);
			if (properties != null) {
				if (properties.mRequiresSatellite) {
					// provider requiring satellites require FINE permissions
					return RESOLUTION_LEVEL_FINE;
				} else if (properties.mRequiresNetwork || properties.mRequiresCell) {
					// provider requiring network and or cell require COARSE or FINE
					return RESOLUTION_LEVEL_COARSE;
				}
			}
		}
		return RESOLUTION_LEVEL_FINE; // if in doubt, require FINE
	}

	/* Copyright (C) 2007 The Android Open Source Project: checkResolutionLevelIsSufficientForProviderUseLocked */
	private static void checkResolutionLevelIsSufficientForProviderUse(int allowedResolutionLevel, String providerName) {
		int requiredResolutionLevel = getMinimumResolutionLevelForProviderUse(providerName);
		if (allowedResolutionLevel < requiredResolutionLevel) {
			switch (requiredResolutionLevel) {
				case RESOLUTION_LEVEL_FINE:
					throw new SecurityException("\"" + providerName + "\" location provider " +
					                            "requires ACCESS_FINE_LOCATION permission.");
				case RESOLUTION_LEVEL_COARSE:
					throw new SecurityException("\"" + providerName + "\" location provider " +
					                            "requires ACCESS_COARSE_LOCATION or " +
					                            "ACCESS_FINE_LOCATION permission.");
				default:
					throw new SecurityException("Insufficient permission for \"" + providerName +
					                            "\" location provider.");
			}
		}
	}

	// getAllowedResolutionLevel's, by the app's permissions now: stored answers and the host's access
	private int currentResolutionLevel() {
		if (app.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
			return RESOLUTION_LEVEL_FINE;
		if (app.checkPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
			return RESOLUTION_LEVEL_COARSE;
		return RESOLUTION_LEVEL_NONE;
	}

	/* The level the API checks: a legacy app (targetSdk < 23) holds its manifest's permissions as
	 * Android grants them at install, and only the app op (currentResolutionLevel) withholds. */
	private int allowedResolutionLevel() {
		if (app.pkg.applicationInfo.targetSdkVersion >= Build.VERSION_CODES.M)
			return currentResolutionLevel();
		if (app.pkg.requestedPermissions.contains(Manifest.permission.ACCESS_FINE_LOCATION))
			return RESOLUTION_LEVEL_FINE;
		if (app.pkg.requestedPermissions.contains(Manifest.permission.ACCESS_COARSE_LOCATION))
			return RESOLUTION_LEVEL_COARSE;
		return RESOLUTION_LEVEL_NONE;
	}

	/* AOSP's app op: against the provider's minimum level rather than the record's level at its
	 * registration, so iOS's Precise switch turned off keeps network and fused records running. */
	private static boolean opAllowed(int currentLevel, String provider) {
		return currentLevel >= getMinimumResolutionLevelForProviderUse(provider);
	}

	/* AOSP's useable, and Dine's host access not denied: a revoke in iOS Settings ends no app
	 * here. */
	private static boolean usable(String provider) {
		return nativeEnabled() && ATLPermissions.hostAccess(ATLPermissions.KIND_LOCATION) != ATLPermissions.ACCESS_DENIED;
	}

	private static boolean exists(String provider) {
		return PASSIVE_PROVIDER.equals(provider) || slotProviders().containsKey(provider);
	}

	/* Copyright (C) 2007 The Android Open Source Project: LocationManager's argument checks */
	private static void checkProvider(String provider) {
		if (provider == null) {
			throw new IllegalArgumentException("invalid provider: " + provider);
		}
	}

	private static void checkCriteria(Criteria criteria) {
		if (criteria == null) {
			throw new IllegalArgumentException("invalid criteria: " + criteria);
		}
	}

	private static void checkListener(LocationListener listener) {
		if (listener == null) {
			throw new IllegalArgumentException("invalid listener: " + listener);
		}
	}

	public List<String> getAllProviders() {
		return allProviderNames();
	}

	public List<String> getProviders(boolean enabledOnly) {
		return providers(null, enabledOnly);
	}

	public LocationProvider getProvider(String name) {
		checkProvider(name);
		checkResolutionLevelIsSufficientForProviderUse(allowedResolutionLevel(), name);
		ProviderProperties properties = propertiesOf(name);
		return properties != null ? new LocationProvider(name, properties) : null;
	}

	public List<String> getProviders(Criteria criteria, boolean enabledOnly) {
		checkCriteria(criteria);
		return providers(criteria, enabledOnly);
	}

	/* Copyright (C) 2007 The Android Open Source Project: LocationManagerService.getProviders */
	private List<String> providers(Criteria criteria, boolean enabledOnly) {
		int allowedResolutionLevel = allowedResolutionLevel();
		ArrayList<String> providers = new ArrayList<>();
		for (String name : allProviderNames()) {
			if (allowedResolutionLevel < getMinimumResolutionLevelForProviderUse(name)) {
				continue;
			}
			if (enabledOnly && !usable(name)) {
				continue;
			}
			if (criteria != null && !LocationProvider.propertiesMeetCriteria(name, propertiesOf(name), criteria)) {
				continue;
			}
			providers.add(name);
		}
		return providers;
	}

	/* Copyright (C) 2007 The Android Open Source Project: LocationManagerService.getBestProvider */
	public String getBestProvider(Criteria criteria, boolean enabledOnly) {
		checkCriteria(criteria);
		List<String> providers = providers(criteria, enabledOnly);
		if (providers.isEmpty()) {
			providers = providers(null, enabledOnly);
		}

		if (!providers.isEmpty()) {
			if (providers.contains(GPS_PROVIDER)) {
				return GPS_PROVIDER;
			} else if (providers.contains(NETWORK_PROVIDER)) {
				return NETWORK_PROVIDER;
			} else {
				return providers.get(0);
			}
		}

		return null;
	}

	public boolean isLocationEnabled() {
		return nativeEnabled();
	}

	public boolean isProviderEnabled(String provider) {
		checkProvider(provider);
		// Fused provider is accessed indirectly via criteria rather than the provider-based APIs,
		// so we just always pretend that it's disabled.
		if (FUSED_PROVIDER.equals(provider))
			return false;
		return exists(provider) && usable(provider);
	}

	public void requestLocationUpdates(String provider, long minTime, float minDistance, LocationListener listener) {
		checkProvider(provider);
		checkListener(listener);
		requestLocationUpdates(LocationRequest.createFromDeprecatedProvider(provider, minTime, minDistance, false), listener, null);
	}

	public void requestLocationUpdates(String provider, long minTime, float minDistance, LocationListener listener, Looper looper) {
		checkProvider(provider);
		checkListener(listener);
		requestLocationUpdates(LocationRequest.createFromDeprecatedProvider(provider, minTime, minDistance, false), listener, looper);
	}

	public void requestLocationUpdates(long minTime, float minDistance, Criteria criteria, LocationListener listener, Looper looper) {
		checkCriteria(criteria);
		checkListener(listener);
		requestLocationUpdates(LocationRequest.createFromDeprecatedCriteria(criteria, minTime, minDistance, false), listener, looper);
	}

	public void requestSingleUpdate(String provider, LocationListener listener, Looper looper) {
		checkProvider(provider);
		checkListener(listener);
		requestLocationUpdates(LocationRequest.createFromDeprecatedProvider(provider, 0, 0, true), listener, looper);
	}

	public void requestSingleUpdate(Criteria criteria, LocationListener listener, Looper looper) {
		checkCriteria(criteria);
		checkListener(listener);
		requestLocationUpdates(LocationRequest.createFromDeprecatedCriteria(criteria, 0, 0, true), listener, looper);
	}

	/** @hide (@SystemApi in AOSP) */
	public void requestLocationUpdates(LocationRequest locationRequest, LocationListener listener, Looper looper) {
		checkListener(listener);
		Transport transport;
		synchronized (this) {
			// AOSP's wrapListener comes before the service: no Looper throws here first
			transport = listeners.get(listener);
			if (transport == null) {
				transport = new Transport(listener, looper);
				listeners.put(listener, transport);
			}
		}
		String name = locationRequest.getProvider();
		int allowedResolutionLevel = allowedResolutionLevel();
		checkResolutionLevelIsSufficientForProviderUse(allowedResolutionLevel, name);
		LocationRequest request = createSanitizedRequest(locationRequest, allowedResolutionLevel);
		int mask;
		if (PASSIVE_PROVIDER.equals(name)) {
			mask = PASSIVE_MASK;
		} else if (FUSED_PROVIDER.equals(name)) {
			mask = fusedMask(request.getQuality());
		} else {
			Provider provider = slotProviders().get(name);
			if (provider == null)
				throw new IllegalArgumentException("provider doesn't exist: " + name);
			mask = 1 << provider.index;
		}
		Record record = new Record(transport, name, mask, request.getFastestInterval(), request.getSmallestDisplacement(),
		                           request.getNumUpdates() == 1);
		synchronized (gate) {
			boolean allowed = opAllowed(currentResolutionLevel(), name);
			synchronized (this) {
				// AOSP's onProviderDisabled at a registration on an unusable provider: the first drain's
				record.reported_usable = true;
				record.check_usable = true;
				record.start(!allowed);
			}
		}
		transport.handler.post(record.drain);
	}

	/* Copyright (C) 2007 The Android Open Source Project: createSanitizedRequest without the fudger:
	 * a coarse app's fixes are exact, at LocationFudger's fastest interval */
	private static LocationRequest createSanitizedRequest(LocationRequest request, int resolutionLevel) {
		LocationRequest sanitizedRequest = new LocationRequest(request);
		if (resolutionLevel < RESOLUTION_LEVEL_FINE) {
			switch (sanitizedRequest.getQuality()) {
				case LocationRequest.ACCURACY_FINE:
					sanitizedRequest.setQuality(LocationRequest.ACCURACY_BLOCK);
					break;
				case LocationRequest.POWER_HIGH:
					sanitizedRequest.setQuality(LocationRequest.POWER_LOW);
					break;
			}
			// throttle
			if (sanitizedRequest.getInterval() < FASTEST_COARSE_INTERVAL_MS) {
				sanitizedRequest.setInterval(FASTEST_COARSE_INTERVAL_MS);
			}
			if (sanitizedRequest.getFastestInterval() < FASTEST_COARSE_INTERVAL_MS) {
				sanitizedRequest.setFastestInterval(FASTEST_COARSE_INTERVAL_MS);
			}
		}
		// make getFastestInterval() the minimum of interval and fastest interval
		if (sanitizedRequest.getFastestInterval() > sanitizedRequest.getInterval()) {
			sanitizedRequest.setFastestInterval(request.getInterval());
		}
		return sanitizedRequest;
	}

	// 0 is the service's PASSIVE: a fused record without network makes no request
	private static int fusedMask(int quality) {
		Map<String, Provider> providers = slotProviders();
		int mask = 0;
		Provider network = providers.get(NETWORK_PROVIDER), gps = providers.get(GPS_PROVIDER);
		if (network != null)
			mask |= 1 << network.index;
		if (gps != null && (quality == LocationRequest.ACCURACY_FINE || quality == LocationRequest.POWER_HIGH))
			mask |= 1 << gps.index;
		return mask;
	}

	public void removeUpdates(LocationListener listener) {
		checkListener(listener);
		synchronized (this) {
			Transport transport = listeners.remove(listener);
			if (transport == null)
				return;
			for (Record record : transport.records.values())
				record.free();
			transport.records.clear();
		}
	}

	/** @hide The app's permissions may have changed in this process (ATLPermissions' question or review). */
	public void permissionsChanged() {
		synchronized (gate) {
			int level = currentResolutionLevel();
			synchronized (this) {
				for (Transport transport : listeners.values())
					for (Record record : transport.records.values())
						record.withhold(!opAllowed(level, record.provider));
			}
		}
	}

	public Location getLastKnownLocation(String provider) {
		checkProvider(provider);
		int allowedResolutionLevel = allowedResolutionLevel();
		checkResolutionLevelIsSufficientForProviderUse(allowedResolutionLevel, provider);
		if (!exists(provider) && !FUSED_PROVIDER.equals(provider))
			return null;
		if (!usable(provider))
			return null;
		Location location;
		if (PASSIVE_PROVIDER.equals(provider))
			location = newestLast(slotProviders().values(), -1);
		else if (FUSED_PROVIDER.equals(provider))
			location = newestLast(slotProviders().values(), fusedMask(LocationRequest.ACCURACY_FINE));
		else
			location = newestLast(java.util.Collections.singletonList(slotProviders().get(provider)), -1);
		if (location == null || !opAllowed(currentResolutionLevel(), provider))
			return null;
		if (FUSED_PROVIDER.equals(provider))
			location.setProvider(FUSED_PROVIDER);
		return location;
	}

	// the newest of the providers' last fixes (of the mask's indexes, -1: all), named by its provider
	private static Location newestLast(Iterable<Provider> providers, int mask) {
		Location newest = null;
		Fix fix = new Fix();
		for (Provider provider : providers) {
			if ((mask & 1 << provider.index) == 0 || !nativeLast(provider.index, fix.ints, fix.doubles, fix.floats, fix.longs))
				continue;
			Location location = fix.location(provider.name);
			if (newest == null || location.getElapsedRealtimeNanos() > newest.getElapsedRealtimeNanos())
				newest = location;
		}
		return newest;
	}

	public boolean sendExtraCommand(String provider, String command, Bundle extras) {
		return true;
	}

	public GpsStatus getGpsStatus(GpsStatus status) {
		if (status == null) {
			status = new GpsStatus();
		}
		return status;
	}

	/* AOSP's hasGnssPermissions: the gps provider's level, else SecurityException; the app op */
	private boolean hasGnssPermissions() {
		checkResolutionLevelIsSufficientForProviderUse(allowedResolutionLevel(), GPS_PROVIDER);
		return opAllowed(currentResolutionLevel(), GPS_PROVIDER);
	}

	public boolean addGpsStatusListener(GpsStatus.Listener listener) {
		return hasGnssPermissions();
	}

	public void removeGpsStatusListener(GpsStatus.Listener listener) {
	}

	public boolean registerGnssStatusCallback(GnssStatus.Callback callback) {
		return registerGnssStatusCallback(callback, null);
	}

	public boolean registerGnssStatusCallback(GnssStatus.Callback callback, Handler handler) {
		synchronized (this) {
			if (gnss_callbacks.contains(callback))
				return true;
		}
		if (!hasGnssPermissions())
			return false;
		synchronized (this) {
			gnss_callbacks.add(callback);
		}
		new Handler(handler != null ? handler.getLooper() : app.main_looper).post(() -> callback.onSatelliteStatusChanged(new GnssStatus()));
		return true;
	}

	public void unregisterGnssStatusCallback(GnssStatus.Callback callback) {
		synchronized (this) {
			gnss_callbacks.remove(callback);
		}
	}

	/* A fix as the glue hands it over: ints {index, has}, doubles {latitude, longitude, altitude},
	 * floats {speed, bearing, accuracy, vertical, speed and bearing accuracy}, longs {time, elapsed}. */
	private static final class Fix {
		final int[] ints = new int[2];
		final double[] doubles = new double[3];
		final float[] floats = new float[6];
		final long[] longs = new long[2];

		Location location(String provider) {
			Location location = new Location(provider);
			int has = ints[1];
			location.setLatitude(doubles[0]);
			location.setLongitude(doubles[1]);
			if ((has & HAS_ALTITUDE) != 0)
				location.setAltitude(doubles[2]);
			if ((has & HAS_SPEED) != 0)
				location.setSpeed(floats[0]);
			if ((has & HAS_BEARING) != 0)
				location.setBearing(floats[1]);
			if ((has & HAS_ACCURACY) != 0)
				location.setAccuracy(floats[2]);
			if ((has & HAS_VERTICAL_ACCURACY) != 0)
				location.setVerticalAccuracyMeters(floats[3]);
			if ((has & HAS_SPEED_ACCURACY) != 0)
				location.setSpeedAccuracyMetersPerSecond(floats[4]);
			if ((has & HAS_BEARING_ACCURACY) != 0)
				location.setBearingAccuracyDegrees(floats[5]);
			location.setTime(longs[0]);
			location.setElapsedRealtimeNanos(longs[1]);
			return location;
		}
	}

	/* AOSP's ListenerTransport: one per listener, its Handler on the first request's Looper. */
	private final class Transport {
		final LocationListener listener;
		final Handler handler;
		final HashMap<String, Record> records = new HashMap<>(); // under LocationManager.this

		Transport(LocationListener listener, Looper looper) {
			this.listener = listener;
			handler = looper == null ? new Handler() : new Handler(looper);
		}
	}

	/* A listener's request on one provider: a request of the shared service while its handle isn't
	 * 0 (a fused one with no provider to run has none). The glue calls post and released on the
	 * delivery thread. */
	private final class Record {
		final Transport transport;
		final String provider;
		final int mask;
		final long interval_ms;
		final float distance_m;
		final boolean single;
		long request; // under LocationManager.this
		boolean freed; // under LocationManager.this
		boolean withheld; // under LocationManager.this
		boolean reported_usable; // under gate
		boolean check_usable; // under gate: the next drain compares usable as a change's would
		private final Fix fix = new Fix();
		private final Runnable drain = this::drain;

		Record(Transport transport, String provider, int mask, long interval_ms, float distance_m, boolean single) {
			this.transport = transport;
			this.provider = provider;
			this.mask = mask;
			this.interval_ms = interval_ms;
			this.distance_m = distance_m;
			this.single = single;
		}

		// under LocationManager.this: takes the place of the transport's record for its provider
		void start(boolean withheld) {
			Record old = transport.records.put(provider, this);
			this.withheld = withheld;
			if (mask != PASSIVE_MASK || PASSIVE_PROVIDER.equals(provider))
				request = nativeRequest(app, this, mask, interval_ms, distance_m, single, withheld);
			if (old != null)
				old.free();
		}

		// under LocationManager.this
		void withhold(boolean withheld) {
			if (request != 0 && this.withheld != withheld)
				nativeWithhold(request, withheld);
			this.withheld = withheld;
		}

		// under LocationManager.this
		void free() {
			if (request != 0)
				nativeFree(request);
			request = 0;
			freed = true;
		}

		/* From the glue: the request got a fix or a change. */
		void post() {
			if (!transport.handler.post(drain)) {
				synchronized (LocationManager.this) {
					if (request != 0)
						nativePostFailed(request);
				}
			}
		}

		/* From the glue: the request ended (freed, or its app ended). */
		void released() {
			synchronized (LocationManager.this) {
				free();
				transport.records.remove(provider, this);
				if (transport.records.isEmpty() && listeners.get(transport.listener) == transport)
					listeners.remove(transport.listener);
			}
		}

		private void drain() {
			int got = 0;
			synchronized (LocationManager.this) {
				if (freed)
					return;
				if (request != 0)
					got = nativeTake(request, fix.ints, fix.doubles, fix.floats, fix.longs);
			}
			// AOSP's app op at each delivery too: a grant gone with no change upcall (the reset marker)
			boolean allowed, usable, changed = false;
			Record again = null;
			synchronized (gate) {
				allowed = opAllowed(currentResolutionLevel(), provider);
				usable = usable(provider);
				synchronized (LocationManager.this) {
					if (freed)
						return;
					withhold(!allowed);
					if (((got & TAKE_CHANGED) != 0 || check_usable) && usable != reported_usable) {
						reported_usable = usable;
						changed = true;
					}
					check_usable = false;
					if ((got & TAKE_FIX) != 0 && single) {
						if (allowed && usable) {
							transport.records.remove(provider, this);
							free();
						} else {
							/* AOSP skips the record and spends nothing, but this take spent the request:
							 * a new one waits, and its own drain catches a change that came before it */
							again = new Record(transport, provider, mask, interval_ms, distance_m, true);
							again.reported_usable = reported_usable;
							again.check_usable = true;
							again.start(!allowed);
						}
					}
				}
			}
			if (again != null)
				transport.handler.post(again.drain);
			if (changed) {
				if (usable)
					transport.listener.onProviderEnabled(provider);
				else
					transport.listener.onProviderDisabled(provider);
			}
			if ((got & TAKE_FIX) == 0 || !allowed || !usable)
				return;
			String name = mask == PASSIVE_MASK ? nameOf(fix.ints[0]) : provider;
			transport.listener.onLocationChanged(fix.location(name));
		}
	}

	private static String nameOf(int index) {
		int[] ints = new int[2];
		boolean[] flags = new boolean[7];
		return nativeProvider(index, ints, flags);
	}

	private static native int nativeProviderCount();
	/* The provider at index's name; ints get {accuracy, power}, flags its ProviderProperties
	 * booleans in their constructor's order. */
	private static native String nativeProvider(int index, int[] ints, boolean[] flags);
	private static native boolean nativeEnabled();
	private static native boolean nativeLast(int index, int[] ints, double[] doubles, float[] floats, long[] longs);
	/* 0 for a mask bit outside the list, and once the app has ended */
	private static native long nativeRequest(ATLLoadedApp app, Record record, int mask, long interval_ms, float distance_m,
	                                         boolean single, boolean withheld);
	private static native void nativeWithhold(long request, boolean withheld);
	private static native int nativeTake(long request, int[] ints, double[] doubles, float[] floats, long[] longs);
	private static native void nativePostFailed(long request);
	private static native void nativeFree(long request);
}
