/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from frameworks/base
 * services/core/java/com/android/server/location/GnssLocationProvider.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
#import <CoreLocation/CoreLocation.h>
#include <pthread.h>
#include <time.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

/* Both providers are one CLLocationManager on the main queue, at kCLLocationAccuracyBest while gps
 * runs; its updates run only while Dine may use location, so a start never brings up iOS's prompt.
 * Android threads read the switch and the last fix from mirrors. */

#define FIRST_STATUS_WAIT_S 2

enum { GPS, NETWORK, PROVIDERS };

static const struct device_location_provider providers[] = {
	/* Copyright (C) 2008 The Android Open Source Project: GnssLocationProvider's PROPERTIES */
	[GPS] = {.name = "gps", .accuracy = 1, .power = 3, // Criteria.ACCURACY_FINE, POWER_HIGH
	         .requires_network = true, .requires_satellite = true,
	         .supports_altitude = true, .supports_speed = true, .supports_bearing = true},
	[NETWORK] = {.name = "network", .accuracy = 2, .power = 1, // Criteria.ACCURACY_COARSE, POWER_LOW
	             .requires_network = true, .requires_cell = true},
};

@interface DineLocationDelegate : NSObject <CLLocationManagerDelegate>
@end

static dispatch_once_t once;
static struct timespec first_status_deadline; // CLOCK_REALTIME, Darwin condvars' clock
static dispatch_queue_t switch_queue;          // +locationServicesEnabled is an IPC: never on the main queue
// on the main queue
static CLLocationManager *manager;
static DineLocationDelegate *delegate; // the manager holds it weakly
static bool updating;

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t status_came = PTHREAD_COND_INITIALIZER;
static bool wanted[PROVIDERS];               // under lock
static bool have_switch, enabled;            // under lock
static bool have_last, has_last;             // under lock
static struct device_location_fix last;      // under lock

static struct device_location_fix fix_of(CLLocation *location)
{
	struct device_location_fix fix = {
		.latitude = location.coordinate.latitude,
		.longitude = location.coordinate.longitude,
		.time_ms = (int64_t)(location.timestamp.timeIntervalSince1970 * 1000),
	};
	// CoreLocation marks an unknown value negative, an unknown vertical accuracy also 0
	if (location.horizontalAccuracy >= 0) {
		fix.accuracy = location.horizontalAccuracy;
		fix.has |= DEVICE_FIX_ACCURACY;
	}
	if (location.verticalAccuracy > 0) {
		fix.altitude = location.ellipsoidalAltitude;
		fix.vertical_accuracy = location.verticalAccuracy;
		fix.has |= DEVICE_FIX_ALTITUDE | DEVICE_FIX_VERTICAL_ACCURACY;
	}
	if (location.speed >= 0) {
		fix.speed = location.speed;
		fix.has |= DEVICE_FIX_SPEED;
		if (location.speedAccuracy >= 0) {
			fix.speed_accuracy = location.speedAccuracy;
			fix.has |= DEVICE_FIX_SPEED_ACCURACY;
		}
	}
	if (location.course >= 0) {
		fix.bearing = location.course;
		fix.has |= DEVICE_FIX_BEARING;
		if (location.courseAccuracy >= 0) {
			fix.bearing_accuracy = location.courseAccuracy;
			fix.has |= DEVICE_FIX_BEARING_ACCURACY;
		}
	}
	int64_t age_ns = (int64_t)(-location.timestamp.timeIntervalSinceNow * 1e9);
	fix.elapsed_ns = atl_elapsed_ns() - (age_ns > 0 ? age_ns : 0);
	return fix;
}

// on the main queue
static void mirror_last(CLLocation *location)
{
	struct device_location_fix fix = location ? fix_of(location) : (struct device_location_fix){0};
	pthread_mutex_lock(&lock);
	has_last = location != nil && fix.elapsed_ns > 0; // a cached fix from before the boot has no elapsed time
	last = fix;
	have_last = true;
	pthread_cond_broadcast(&status_came);
	pthread_mutex_unlock(&lock);
}

static bool may_locate(void)
{
	CLAuthorizationStatus status = manager.authorizationStatus;
	return status == kCLAuthorizationStatusAuthorizedWhenInUse || status == kCLAuthorizationStatusAuthorizedAlways;
}

// on the main queue
static void apply(void *context)
{
	pthread_mutex_lock(&lock);
	bool gps = wanted[GPS], run = wanted[GPS] || wanted[NETWORK];
	pthread_mutex_unlock(&lock);
	if (!manager)
		return; // start() applies once it has made the manager
	if (run && may_locate()) {
		manager.desiredAccuracy = gps ? kCLLocationAccuracyBest : kCLLocationAccuracyHundredMeters;
		if (!updating)
			[manager startUpdatingLocation];
		updating = true;
	} else if (updating) {
		[manager stopUpdatingLocation];
		updating = false;
	}
}

// the switch, then the upcall back on the main queue, after the fixes sent before it
static void read_switch(void)
{
	dispatch_async(switch_queue, ^{
		bool now = CLLocationManager.locationServicesEnabled;
		pthread_mutex_lock(&lock);
		enabled = now;
		have_switch = true;
		pthread_cond_broadcast(&status_came);
		pthread_mutex_unlock(&lock);
		dispatch_async(dispatch_get_main_queue(), ^{
			atl_upcall_location_changed();
		});
	});
}

@implementation DineLocationDelegate
- (void)locationManagerDidChangeAuthorization:(CLLocationManager *)changed
{
	mirror_last(manager.location);
	apply(NULL);
	read_switch();
}

- (void)locationManager:(CLLocationManager *)from didUpdateLocations:(NSArray<CLLocation *> *)locations
{
	mirror_last(locations.lastObject);
	pthread_mutex_lock(&lock);
	bool to[PROVIDERS] = {wanted[GPS], wanted[NETWORK]};
	pthread_mutex_unlock(&lock);
	for (CLLocation *location in locations) {
		struct device_location_fix fix = fix_of(location);
		for (int i = 0; i < PROVIDERS; i++) {
			if (to[i])
				atl_upcall_location_fix(i, &fix);
		}
	}
}

- (void)locationManager:(CLLocationManager *)from didFailWithError:(NSError *)error
{
	// kCLErrorLocationUnknown passes; a denial comes again as an authorization change
	if (error.code != kCLErrorLocationUnknown)
		NSLog(@"device: location: %@", error);
}
@end

// on the main queue
static void start(void *context)
{
	delegate = [DineLocationDelegate new];
	manager = [CLLocationManager new];
	manager.distanceFilter = kCLDistanceFilterNone;
	manager.pausesLocationUpdatesAutomatically = NO;
	manager.delegate = delegate;
	mirror_last(manager.location);
	apply(NULL);
	read_switch();
}

static void start_once(void)
{
	dispatch_once(&once, ^{
		clock_gettime(CLOCK_REALTIME, &first_status_deadline);
		first_status_deadline.tv_sec += FIRST_STATUS_WAIT_S;
		switch_queue = dispatch_queue_create("dine.location.switch", DISPATCH_QUEUE_SERIAL);
		dispatch_async_f(dispatch_get_main_queue(), NULL, start);
	});
}

int device_location_providers(const struct device_location_provider **list)
{
	*list = providers;
	return PROVIDERS;
}

bool device_location_enabled(void)
{
	@autoreleasepool {
		start_once();
		pthread_mutex_lock(&lock);
		while (!have_switch && pthread_cond_timedwait(&status_came, &lock, &first_status_deadline) == 0)
			;
		bool now = enabled;
		pthread_mutex_unlock(&lock);
		return now;
	}
}

static void want(int index, bool on)
{
	@autoreleasepool {
		start_once();
		pthread_mutex_lock(&lock);
		wanted[index] = on;
		pthread_mutex_unlock(&lock);
		dispatch_async_f(dispatch_get_main_queue(), NULL, apply);
	}
}

void device_location_start(int index, int64_t interval_ms)
{
	want(index, true);
}

void device_location_stop(int index)
{
	want(index, false);
}

bool device_location_last(int index, struct device_location_fix *out)
{
	@autoreleasepool {
		start_once();
		pthread_mutex_lock(&lock);
		while (!have_last && pthread_cond_timedwait(&status_came, &lock, &first_status_deadline) == 0)
			;
		bool has = has_last;
		if (has)
			*out = last;
		pthread_mutex_unlock(&lock);
		return has;
	}
}
