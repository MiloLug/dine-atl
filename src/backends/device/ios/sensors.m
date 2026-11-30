/*
 * Portions Copyright (C) 2011 The Android Open Source Project, from frameworks/native
 * services/sensorservice/OrientationSensor.cpp at android-security-10.0.0_r75, Apache License 2.0;
 * see doc/AOSP.md.
 */
#import <CoreMotion/CoreMotion.h>
#include <math.h>
#include <pthread.h>
#include <stdatomic.h>
#include <time.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

#define STANDARD_GRAVITY 9.80665f // SensorManager.STANDARD_GRAVITY, m/s² per g
#define MIN_PERIOD_US    10000

// SensorManager.SENSOR_STATUS_*
#define UNRELIABLE 0
#define HIGH       3

enum kind {
	ACCELEROMETER,
	GYROSCOPE,
	MAGNETIC_FIELD,
	GRAVITY,
	LINEAR_ACCELERATION,
	ROTATION_VECTOR,
	GAME_ROTATION_VECTOR,
	ORIENTATION,
	KINDS,
};

// CoreMotion states no ranges: Android 10 CDD's minimums (7.3.1/C-1-4, 7.3.2/C-1-4, 7.3.4/H-3-2)
static const struct device_sensor all[KINDS] = {
	[ACCELEROMETER] = {1, "CoreMotion accelerometer", "Apple", 1, 4 * STANDARD_GRAVITY, 0, 0, MIN_PERIOD_US, 0},
	[GYROSCOPE] = {4, "CoreMotion gyroscope", "Apple", 1, 1000 * M_PI / 180, 0, 0, MIN_PERIOD_US, 0},
	[MAGNETIC_FIELD] = {2, "CoreMotion magnetic field", "Apple", 1, 900, 0, 0, MIN_PERIOD_US, 0},
	[GRAVITY] = {9, "CoreMotion gravity", "Apple", 1, STANDARD_GRAVITY, 0, 0, MIN_PERIOD_US, 0},
	[LINEAR_ACCELERATION] = {10, "CoreMotion user acceleration", "Apple", 1, 4 * STANDARD_GRAVITY, 0, 0, MIN_PERIOD_US, 0},
	[ROTATION_VECTOR] = {11, "CoreMotion attitude", "Apple", 1, 1, 0, 0, MIN_PERIOD_US, 0},
	[GAME_ROTATION_VECTOR] = {15, "CoreMotion attitude, arbitrary heading", "Apple", 1, 1, 0, 0, MIN_PERIOD_US, 0},
	[ORIENTATION] = {3, "CoreMotion orientation", "Apple", 1, 360, 0, 0, MIN_PERIOD_US, 0},
};

static dispatch_once_t once;
static CMMotionManager *manager; // Apple: one per app
static NSOperationQueue *queue;  // serial: the handlers' thread
static struct device_sensor sensors[KINDS];
static enum kind kinds[KINDS]; // by index
static int n_sensors;

// start and stop take lock, the handlers don't: a stop that waited for a handler can't deadlock
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static _Atomic int periods[KINDS]; // 0: stopped
static CMAttitudeReferenceFrame motion_frame; // under lock; 0: device motion stopped

static void find(void *data)
{
	manager = [CMMotionManager new];
	queue = [NSOperationQueue new];
	queue.maxConcurrentOperationCount = 1;
	bool north = [CMMotionManager availableAttitudeReferenceFrames] & CMAttitudeReferenceFrameXMagneticNorthZVertical;
	for (enum kind kind = 0; kind < KINDS; kind++) {
		bool present;
		switch (kind) {
			case ACCELEROMETER:
				present = manager.accelerometerAvailable;
				break;
			case MAGNETIC_FIELD:
			case ROTATION_VECTOR:
			case ORIENTATION:
				present = manager.deviceMotionAvailable && north;
				break;
			default:
				present = manager.deviceMotionAvailable;
		}
		if (present) {
			kinds[n_sensors] = kind;
			sensors[n_sensors++] = all[kind];
		}
	}
}

int device_sensors_list(const struct device_sensor **list)
{
	@autoreleasepool {
		dispatch_once_f(&once, NULL, find);
	}
	*list = sensors;
	return n_sensors;
}

// a CoreMotion timestamp (mach_absolute_time, in s) on atl_elapsed_ns's clock
static int64_t stamp(NSTimeInterval timestamp)
{
	int64_t age = (int64_t)clock_gettime_nsec_np(CLOCK_UPTIME_RAW) - (int64_t)(timestamp * 1e9);
	return atl_elapsed_ns() - age;
}

static void send(enum kind kind, int64_t timestamp, int accuracy, const float *values, int n)
{
	for (int index = 0; index < n_sensors; index++) {
		if (kinds[index] == kind)
			atl_upcall_sensor_event(index, timestamp, accuracy, values, n);
	}
}

// CoreMotion's g as Android's m/s², negated
static void reaction(float *out, double x, double y, double z)
{
	out[0] = -x * STANDARD_GRAVITY;
	out[1] = -y * STANDARD_GRAVITY;
	out[2] = -z * STANDARD_GRAVITY;
}

// R, row-major, from the device's axes to the world's east, north, up; the attitude's matrix
// is taken as from the reference frame to the device's, and the reference frame's x as north and
// y as west
static void world_rotation(float *r, const CMRotationMatrix *m)
{
	const double t[9] = {m->m11, m->m21, m->m31, m->m12, m->m22, m->m32, m->m13, m->m23, m->m33};
	for (int column = 0; column < 3; column++) {
		r[column] = -t[3 + column]; // east = -west
		r[3 + column] = t[column];  // north
		r[6 + column] = t[6 + column];
	}
}

// Android's rotation vector of R: x, y, z, w, w >= 0
static void quaternion(float *q, const float *r)
{
	float w, x, y, z;
	float trace = r[0] + r[4] + r[8];
	if (trace > 0) {
		float s = sqrtf(trace + 1) * 2;
		w = s / 4;
		x = (r[7] - r[5]) / s;
		y = (r[2] - r[6]) / s;
		z = (r[3] - r[1]) / s;
	} else if (r[0] > r[4] && r[0] > r[8]) {
		float s = sqrtf(1 + r[0] - r[4] - r[8]) * 2;
		w = (r[7] - r[5]) / s;
		x = s / 4;
		y = (r[1] + r[3]) / s;
		z = (r[2] + r[6]) / s;
	} else if (r[4] > r[8]) {
		float s = sqrtf(1 + r[4] - r[0] - r[8]) * 2;
		w = (r[2] - r[6]) / s;
		x = (r[1] + r[3]) / s;
		y = s / 4;
		z = (r[5] + r[7]) / s;
	} else {
		float s = sqrtf(1 + r[8] - r[0] - r[4]) * 2;
		w = (r[3] - r[1]) / s;
		x = (r[2] + r[6]) / s;
		y = (r[5] + r[7]) / s;
		z = s / 4;
	}
	float sign = w < 0 ? -1 : 1;
	q[0] = sign * x;
	q[1] = sign * y;
	q[2] = sign * z;
	q[3] = sign * w;
}

/* Copyright (C) 2011 The Android Open Source Project: OrientationSensor::process's azimuth, pitch
 * and roll in degrees, from R as its quatToMatrix gives it. */
static void orientation(float *out, const float *r)
{
	const float rad2deg = 180 / M_PI;
	out[0] = atan2f(-r[3], r[0]) * rad2deg;
	out[1] = atan2f(-r[7], r[8]) * rad2deg;
	out[2] = asinf(r[6]) * rad2deg;
	if (out[0] < 0)
		out[0] += 360;
}

static int magnetic_accuracy(CMMagneticFieldCalibrationAccuracy accuracy)
{
	return accuracy == CMMagneticFieldCalibrationAccuracyUncalibrated ? UNRELIABLE : accuracy + 1;
}

// on queue
static void motion(CMDeviceMotion *data, CMAttitudeReferenceFrame frame)
{
	int active[KINDS];
	for (enum kind kind = 0; kind < KINDS; kind++)
		active[kind] = atomic_load(&periods[kind]);
	int64_t timestamp = stamp(data.timestamp);
	float values[5];
	if (active[GYROSCOPE]) {
		CMRotationRate rate = data.rotationRate;
		send(GYROSCOPE, timestamp, HIGH, (float[]){rate.x, rate.y, rate.z}, 3);
	}
	if (active[GRAVITY]) {
		reaction(values, data.gravity.x, data.gravity.y, data.gravity.z);
		send(GRAVITY, timestamp, HIGH, values, 3);
	}
	if (active[LINEAR_ACCELERATION]) {
		reaction(values, data.userAcceleration.x, data.userAcceleration.y, data.userAcceleration.z);
		send(LINEAR_ACCELERATION, timestamp, HIGH, values, 3);
	}
	bool north = frame == CMAttitudeReferenceFrameXMagneticNorthZVertical;
	if (north && active[MAGNETIC_FIELD]) {
		CMCalibratedMagneticField field = data.magneticField;
		send(MAGNETIC_FIELD, timestamp, magnetic_accuracy(field.accuracy), (float[]){field.field.x, field.field.y, field.field.z}, 3);
	}
	if (active[ROTATION_VECTOR] || active[GAME_ROTATION_VECTOR] || active[ORIENTATION]) {
		CMRotationMatrix matrix = data.attitude.rotationMatrix;
		float r[9];
		world_rotation(r, &matrix);
		quaternion(values, r);
		values[4] = -1; // heading accuracy: unknown
		if (active[GAME_ROTATION_VECTOR])
			send(GAME_ROTATION_VECTOR, timestamp, HIGH, values, 4);
		if (north && active[ROTATION_VECTOR])
			send(ROTATION_VECTOR, timestamp, HIGH, values, 5);
		if (north && active[ORIENTATION]) {
			orientation(values, r);
			send(ORIENTATION, timestamp, HIGH, values, 3);
		}
	}
}

// under lock: device motion's frame and interval for the derived sensors now active
static void update_motion(void)
{
	int period = 0;
	bool north = false;
	for (enum kind kind = GYROSCOPE; kind < KINDS; kind++) {
		int kind_period = atomic_load(&periods[kind]);
		if (!kind_period)
			continue;
		if (!period || kind_period < period)
			period = kind_period;
		north |= kind == MAGNETIC_FIELD || kind == ROTATION_VECTOR || kind == ORIENTATION;
	}
	CMAttitudeReferenceFrame frame = !period ? 0 : north ? CMAttitudeReferenceFrameXMagneticNorthZVertical : CMAttitudeReferenceFrameXArbitraryCorrectedZVertical;
	if (period)
		manager.deviceMotionUpdateInterval = period / 1e6;
	if (frame == motion_frame)
		return;
	if (motion_frame)
		[manager stopDeviceMotionUpdates];
	motion_frame = frame;
	if (frame) {
		[manager startDeviceMotionUpdatesUsingReferenceFrame:frame toQueue:queue withHandler:^(CMDeviceMotion *data, NSError *error) {
			if (data)
				motion(data, frame);
		}];
	}
}

void device_sensors_start(int index, int period_us)
{
	@autoreleasepool {
		enum kind kind = kinds[index];
		pthread_mutex_lock(&lock);
		atomic_store(&periods[kind], period_us);
		if (kind == ACCELEROMETER) {
			manager.accelerometerUpdateInterval = period_us / 1e6;
			if (!manager.accelerometerActive) {
				[manager startAccelerometerUpdatesToQueue:queue withHandler:^(CMAccelerometerData *data, NSError *error) {
					if (!data)
						return;
					float values[3];
					reaction(values, data.acceleration.x, data.acceleration.y, data.acceleration.z);
					send(ACCELEROMETER, stamp(data.timestamp), HIGH, values, 3);
				}];
			}
		} else {
			update_motion();
		}
		pthread_mutex_unlock(&lock);
	}
}

void device_sensors_stop(int index)
{
	@autoreleasepool {
		enum kind kind = kinds[index];
		pthread_mutex_lock(&lock);
		atomic_store(&periods[kind], 0);
		if (kind == ACCELEROMETER)
			[manager stopAccelerometerUpdates];
		else
			update_motion();
		pthread_mutex_unlock(&lock);
	}
}
