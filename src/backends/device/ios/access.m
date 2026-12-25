/* SPDX-License-Identifier: MIT */
#import <AVFAudio/AVFAudio.h>
#import <CoreLocation/CoreLocation.h>
#import <CoreMotion/CoreMotion.h>
#import <UIKit/UIKit.h>
#include <pthread.h>
#include <time.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

/* The location manager, its delegate and each request's decision run on the main queue; Android
 * threads read location from the delegate's mirror. */

#define FIRST_STATUS_WAIT_S 2

@interface DineAccessDelegate : NSObject <CLLocationManagerDelegate>
@end

static dispatch_once_t once;
static struct timespec first_status_deadline; // CLOCK_REALTIME, Darwin condvars' clock
// on the main queue
static CLLocationManager *manager;
static DineAccessDelegate *delegate; // the manager holds it weakly
static int waiting[DEVICE_ACCESS_KINDS]; // requests the prompt's end or the background ends
static CMPedometer *pedometer;
static unsigned motion_query; // the latest query: only its answer ends the waiting requests

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t status_came = PTHREAD_COND_INITIALIZER;
static bool have_status;            // under lock
static enum device_access location; // under lock

static enum device_access location_access(void)
{
	switch (manager.authorizationStatus) {
		case kCLAuthorizationStatusNotDetermined:
			return DEVICE_ACCESS_UNDETERMINED;
		case kCLAuthorizationStatusAuthorizedWhenInUse:
		case kCLAuthorizationStatusAuthorizedAlways:
			return manager.accuracyAuthorization == CLAccuracyAuthorizationFullAccuracy ? DEVICE_ACCESS_GRANTED
			                                                                            : DEVICE_ACCESS_REDUCED;
		default: // restricted, denied
			return DEVICE_ACCESS_DENIED;
	}
}

// an IPC to tccd at each call: never on UIKit's thread
static enum device_access motion_access(void)
{
	switch (CMPedometer.authorizationStatus) {
		case CMAuthorizationStatusNotDetermined:
			return DEVICE_ACCESS_UNDETERMINED;
		case CMAuthorizationStatusAuthorized:
			return DEVICE_ACCESS_GRANTED;
		default:
			return DEVICE_ACCESS_DENIED;
	}
}

static enum device_access microphone_access(void)
{
	switch (AVAudioApplication.sharedInstance.recordPermission) {
		case AVAudioApplicationRecordPermissionUndetermined:
			return DEVICE_ACCESS_UNDETERMINED;
		case AVAudioApplicationRecordPermissionGranted:
			return DEVICE_ACCESS_GRANTED;
		default:
			return DEVICE_ACCESS_DENIED;
	}
}

// on the main queue
static void end_waiting(enum device_access_kind kind)
{
	int n = waiting[kind];
	waiting[kind] = 0;
	while (n--)
		atl_upcall_device_access_changed(kind);
}

// on the main queue
static enum device_access mirror(void)
{
	enum device_access now = location_access();
	pthread_mutex_lock(&lock);
	location = now;
	have_status = true;
	pthread_cond_broadcast(&status_came);
	pthread_mutex_unlock(&lock);
	if (now != DEVICE_ACCESS_UNDETERMINED)
		end_waiting(DEVICE_ACCESS_LOCATION);
	return now;
}

@implementation DineAccessDelegate
- (void)locationManagerDidChangeAuthorization:(CLLocationManager *)changed
{
	mirror();
}
@end

static void start(void *context)
{
	delegate = [DineAccessDelegate new];
	manager = [CLLocationManager new];
	manager.delegate = delegate;
	void (^background)(NSNotification *) = ^(NSNotification *note) {
		for (int kind = 0; kind < DEVICE_ACCESS_KINDS; kind++)
			end_waiting(kind);
	};
	[NSNotificationCenter.defaultCenter addObserverForName:UIApplicationDidEnterBackgroundNotification
	                                                object:nil
	                                                 queue:NSOperationQueue.mainQueue
	                                            usingBlock:background];
	mirror();
}

static void start_once(void)
{
	dispatch_once(&once, ^{
		clock_gettime(CLOCK_REALTIME, &first_status_deadline);
		first_status_deadline.tv_sec += FIRST_STATUS_WAIT_S;
		dispatch_async_f(dispatch_get_main_queue(), NULL, start);
	});
}

// on the main queue
static void ask_microphone(void)
{
	[AVAudioApplication requestRecordPermissionWithCompletionHandler:^(BOOL granted) {
		dispatch_async(dispatch_get_main_queue(), ^{
			end_waiting(DEVICE_ACCESS_MICROPHONE);
		});
	}];
}

// on the main queue
static void ask_motion(void)
{
	if (!pedometer)
		pedometer = [CMPedometer new];
	unsigned query = ++motion_query;
	NSDate *now = [NSDate date];
	void (^answered)(CMPedometerData *, NSError *) = ^(CMPedometerData *data, NSError *error) {
		dispatch_async(dispatch_get_main_queue(), ^{
			if (query == motion_query)
				end_waiting(DEVICE_ACCESS_MOTION);
		});
	};
	// CoreMotion has no request call of its own
	[pedometer queryPedometerDataFromDate:[now dateByAddingTimeInterval:-1] toDate:now withHandler:answered];
}

enum device_access device_access_get(enum device_access_kind kind)
{
	@autoreleasepool {
		if (kind == DEVICE_ACCESS_MOTION)
			return motion_access();
		if (kind == DEVICE_ACCESS_MICROPHONE)
			return microphone_access();
		start_once();
		pthread_mutex_lock(&lock);
		while (!have_status && pthread_cond_timedwait(&status_came, &lock, &first_status_deadline) == 0)
			;
		enum device_access now = location;
		pthread_mutex_unlock(&lock);
		return now;
	}
}

void device_access_request(enum device_access_kind kind)
{
	@autoreleasepool {
		start_once();
		bool location_kind = kind == DEVICE_ACCESS_LOCATION;
		enum device_access other = location_kind ? DEVICE_ACCESS_UNDETERMINED : device_access_get(kind);
		dispatch_async(dispatch_get_main_queue(), ^{
			// location's live status goes into the mirror before any upcall, so a read after it agrees
			enum device_access now = location_kind ? mirror() : other;
			if (now != DEVICE_ACCESS_UNDETERMINED
			    || UIApplication.sharedApplication.applicationState == UIApplicationStateBackground) {
				atl_upcall_device_access_changed(kind);
				return;
			}
			if (waiting[kind]++)
				return;
			if (location_kind)
				[manager requestWhenInUseAuthorization];
			else if (kind == DEVICE_ACCESS_MICROPHONE)
				ask_microphone();
			else
				ask_motion();
		});
	}
}
