/* SPDX-License-Identifier: MIT */
#ifndef SHARED_DEVICE_HOOKS_H
#define SHARED_DEVICE_HOOKS_H

#include <stddef.h>

#include "src/slots/device.h"

/* The device slot as shared code reads and drives it. With test hooks (ATL_TEST_HOOKS), test
 * sensors and test location providers follow the machine's in their lists, which grow with them,
 * and a test network, a test vibrator, a test host's access and a test location switch replace the
 * machine's; else these are the backend's calls. */

#ifdef ATL_TEST_HOOKS
int atl_device_sensors_list(const struct device_sensor **sensors);
/* A test sensor's start and stop reach no backend. */
void atl_device_sensors_start(int index, int period_us);
void atl_device_sensors_stop(int index);
void atl_device_connectivity_get(struct device_network *out);
bool atl_device_vibrator_present(void);
bool atl_device_vibrator_amplitude_control(void);
void atl_device_vibrator_on(int ms);
void atl_device_vibrator_off(void);
void atl_device_vibrator_set_amplitude(int amplitude);
int atl_device_vibrator_perform(int effect, int strength);

/* A copy of sensor, its strings too, appended to the list: its index, or -1 when the list is full.
 * Any thread. */
int atl_test_device_add_sensor(const struct device_sensor *sensor);
/* The network atl_device_connectivity_get answers from now on; NULL: the machine's again. Any
 * thread. */
void atl_test_device_set_network(const struct device_network *network);
/* A present test vibrator from now on, with or without amplitude control, whose perform answers
 * perform_ms; NULL: the machine's again. Any thread. */
struct atl_test_vibrator {
	bool amplitude_control;
	int perform_ms;
};
void atl_test_device_set_vibrator(const struct atl_test_vibrator *vibrator);
/* The test vibrator's calls since the last take, a line each ("on 20", "amplitude 255", "off",
 * "perform 0 1"), cut to size; the log keeps the first ATL_TEST_VIBRATOR_LOG bytes, then
 * "overflow". Any thread. */
#define ATL_TEST_VIBRATOR_LOG 4096
void atl_test_device_take_vibrator_log(char *out, size_t size);

enum device_access atl_device_access_get(enum device_access_kind kind);
void atl_device_access_request(enum device_access_kind kind);
/* The test host's access for kind from now on, which asks as iOS does: a request while it is
 * UNDETERMINED and Dine is in the foreground waits until a set to a determined access or Dine
 * going to the background ends it. LOCATION's set and clear also call atl_upcall_location_changed,
 * as ios's location manager does at an authorization change. Any thread. */
void atl_test_device_set_access(enum device_access_kind kind, enum device_access access);
/* The machine's access for kind again; the test host's waiting requests end. Any thread. */
void atl_test_device_clear_access(enum device_access_kind kind);
/* Dine on the test host, in the foreground from the start. Any thread. */
void atl_test_device_set_foreground(bool foreground);
/* The requests the test host took for kind since the last take. Any thread. */
int atl_test_device_take_access_requests(enum device_access_kind kind);

int atl_device_location_providers(const struct device_location_provider **providers);
bool atl_device_location_enabled(void);
/* A test provider's start and stop reach no backend: they go to the location log. */
void atl_device_location_start(int index, int64_t interval_ms);
void atl_device_location_stop(int index);
bool atl_device_location_last(int index, struct device_location_fix *out);
/* A copy of provider, its name too, appended to the list: its index, or -1 when the list is full.
 * Any thread. */
int atl_test_device_add_location_provider(const struct device_location_provider *provider);
/* A test provider's fix: its last from now on, then atl_upcall_location_fix. 0, or -1 for an index
 * that isn't a test provider's. Any thread. */
int atl_test_device_location_fix(int index, const struct device_location_fix *fix);
/* The switch atl_device_location_enabled answers from now on (-1: the machine's again), then
 * atl_upcall_location_changed. Any thread. */
void atl_test_device_set_location_enabled(int enabled);
/* The test providers' starts and stops since the last take, a line each ("start 1 1000", "stop
 * 1"), cut to size, as the vibrator's log. Any thread. */
void atl_test_device_take_location_log(char *out, size_t size);
#else
static inline int atl_device_sensors_list(const struct device_sensor **sensors) { return device_sensors_list(sensors); }
static inline void atl_device_sensors_start(int index, int period_us) { device_sensors_start(index, period_us); }
static inline void atl_device_sensors_stop(int index) { device_sensors_stop(index); }
static inline void atl_device_connectivity_get(struct device_network *out) { device_connectivity_get(out); }
static inline bool atl_device_vibrator_present(void) { return device_vibrator_present(); }
static inline bool atl_device_vibrator_amplitude_control(void) { return device_vibrator_amplitude_control(); }
static inline void atl_device_vibrator_on(int ms) { device_vibrator_on(ms); }
static inline void atl_device_vibrator_off(void) { device_vibrator_off(); }
static inline void atl_device_vibrator_set_amplitude(int amplitude) { device_vibrator_set_amplitude(amplitude); }
static inline int atl_device_vibrator_perform(int effect, int strength) { return device_vibrator_perform(effect, strength); }
static inline enum device_access atl_device_access_get(enum device_access_kind kind) { return device_access_get(kind); }
static inline void atl_device_access_request(enum device_access_kind kind) { device_access_request(kind); }
static inline int atl_device_location_providers(const struct device_location_provider **providers) { return device_location_providers(providers); }
static inline bool atl_device_location_enabled(void) { return device_location_enabled(); }
static inline void atl_device_location_start(int index, int64_t interval_ms) { device_location_start(index, interval_ms); }
static inline void atl_device_location_stop(int index) { device_location_stop(index); }
static inline bool atl_device_location_last(int index, struct device_location_fix *out) { return device_location_last(index, out); }
#endif

#endif
