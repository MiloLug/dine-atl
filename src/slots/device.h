/* SPDX-License-Identifier: MIT */
#ifndef SLOTS_DEVICE_H
#define SLOTS_DEVICE_H

#include <stdbool.h>
#include <stdint.h>

/* device slot: the machine itself, what it senses, actuates and links to; the same for every app,
 * so no call names one. Events come back through upcall.h's device part. */

struct device_sensor {
	int type; // Sensor.TYPE_*
	const char *name, *vendor;
	int version;
	float max_range, resolution, power_ma;
	int min_delay_us, max_delay_us;
};
/* The machine's sensors, fixed for the process: their count. Any thread. */
int device_sensors_list(const struct device_sensor **sensors);
/* Starts the sensor at that index of the list, or changes its period; its events come through
 * atl_upcall_sensor_event. Any thread. */
void device_sensors_start(int index, int period_us);
void device_sensors_stop(int index);

/* The vibrator, as AOSP's vibrator HAL (IVibrator). Any thread. */
#ifndef DEVICE_VIBRATOR_ON_MAX_MS
#define DEVICE_VIBRATOR_ON_MAX_MS 30000 // evdev's effects last at most 32767 ms (linux/input.h)
#endif
bool device_vibrator_present(void);
bool device_vibrator_amplitude_control(void);
/* Vibrates for ms, at most DEVICE_VIBRATOR_ON_MAX_MS, then stops by itself. */
void device_vibrator_on(int ms);
void device_vibrator_off(void);
/* 1 to 255; only with amplitude control. */
void device_vibrator_set_amplitude(int amplitude);
/* The vibrator HAL's Effect and EffectStrength values, which VibrationEffect.EFFECT_* and
 * EFFECT_STRENGTH_* take. */
enum {
	DEVICE_EFFECT_CLICK = 0,
	DEVICE_EFFECT_DOUBLE_CLICK = 1,
	DEVICE_EFFECT_TICK = 2,
	DEVICE_EFFECT_THUD = 3,
	DEVICE_EFFECT_POP = 4,
	DEVICE_EFFECT_HEAVY_CLICK = 5,
	DEVICE_EFFECT_TEXTURE_TICK = 21,
};
enum {
	DEVICE_EFFECT_STRENGTH_LIGHT = 0,
	DEVICE_EFFECT_STRENGTH_MEDIUM = 1,
	DEVICE_EFFECT_STRENGTH_STRONG = 2,
};
/* A predefined effect at a strength: its length in ms, or -1 when the machine has none, and the
 * caller plays a waveform instead. */
int device_vibrator_perform(int effect, int strength);

// the NetworkCapabilities.TRANSPORT_* values the backends report
enum {
	DEVICE_TRANSPORT_CELLULAR = 0,
	DEVICE_TRANSPORT_WIFI = 1,
	DEVICE_TRANSPORT_ETHERNET = 3,
};
#define DEVICE_FIRST_NETWORK_ID 100 // AOSP ConnectivityService's MIN_NET_ID
struct device_network {
	bool connected, validated, metered, restricted; // restricted: data saver, Low Data Mode
	unsigned transports; // a bit per NetworkCapabilities.TRANSPORT_*
	char interface[16];  // "" when the host doesn't say
	uint32_t id;         // changes when the default network is replaced
};
/* The default network; its changes come through atl_upcall_network_changed from the first call
 * on. May wait for the backend's first answer (ios: up to 2 s after the first call). Never on
 * UIKit's thread. */
void device_connectivity_get(struct device_network *out);

/* What the host lets Dine reach: its answer for Dine, which every app's runtime permission for the
 * kind also needs. */
enum device_access_kind {
	DEVICE_ACCESS_LOCATION,
	DEVICE_ACCESS_MOTION, // the host's motion and fitness data
	DEVICE_ACCESS_MICROPHONE,
	DEVICE_ACCESS_KINDS,
};
enum device_access {
	DEVICE_ACCESS_UNDETERMINED, // the host hasn't asked yet
	DEVICE_ACCESS_DENIED,
	DEVICE_ACCESS_REDUCED, // location: approximate only
	DEVICE_ACCESS_GRANTED,
};
/* May wait for the backend's first answer (ios: up to 2 s after the first call). Never on UIKit's
 * thread. */
enum device_access device_access_get(enum device_access_kind kind);
/* Asks the host: its prompt shows only while the access is UNDETERMINED and Dine is in the
 * foreground. Each call ends in exactly one atl_upcall_device_access_changed(kind), maybe on the
 * calling thread before it returns: at once when no prompt shows, else when the prompt is answered
 * or Dine goes to the background. No upcall comes otherwise. Never on UIKit's thread (ios reads
 * MOTION's status in the call, an IPC, and MICROPHONE's). */
void device_access_request(enum device_access_kind kind);

/* Location: the host's providers, each run at an interval while any app listens; fixes come through
 * atl_upcall_location_fix, the switch's changes through atl_upcall_location_changed. */
struct device_location_provider {
	const char *name; // LocationManager.*_PROVIDER
	int accuracy, power; // Criteria.ACCURACY_*, Criteria.POWER_*
	bool requires_network, requires_satellite, requires_cell, has_monetary_cost;
	bool supports_altitude, supports_speed, supports_bearing;
};
// the fields a fix has: AOSP Location's HAS_*_MASK values
enum {
	DEVICE_FIX_ALTITUDE = 1,
	DEVICE_FIX_SPEED = 2,
	DEVICE_FIX_BEARING = 4,
	DEVICE_FIX_ACCURACY = 8,
	DEVICE_FIX_VERTICAL_ACCURACY = 32,
	DEVICE_FIX_SPEED_ACCURACY = 64,
	DEVICE_FIX_BEARING_ACCURACY = 128,
};
struct device_location_fix {
	double latitude, longitude; // degrees
	double altitude;            // m above the WGS 84 ellipsoid where the host says, else above sea level
	float speed, bearing;       // m/s; degrees east of true north
	float accuracy, vertical_accuracy, speed_accuracy, bearing_accuracy; // m, m, m/s, degrees
	unsigned has;       // DEVICE_FIX_*
	int64_t time_ms;    // UTC
	int64_t elapsed_ns; // when the host got it, on atl_elapsed_ns's clock
};
/* The host's providers, fixed for the process: their count. Any thread. */
int device_location_providers(const struct device_location_provider **providers);
/* The host's location switch. May wait for the backend's first answer (ios: up to 2 s after the
 * first call). Never on UIKit's thread. */
bool device_location_enabled(void);
/* Runs the provider at that index of the list, or changes its interval: fixes about that often, as
 * far as the host can (ios has no interval). Any thread. */
void device_location_start(int index, int64_t interval_ms);
void device_location_stop(int index);
/* The host's last fix for the provider: false when it has none. May wait as
 * device_location_enabled; never on UIKit's thread. */
bool device_location_last(int index, struct device_location_fix *out);

#endif
