#ifndef SHARED_DEVICE_HOOKS_H
#define SHARED_DEVICE_HOOKS_H

#include "src/slots/device.h"

/* The device slot's sensors and network as shared code reads them; the vibrator has no hook, so
 * shared code calls device_vibrator_*. With test hooks (ATL_TEST_HOOKS), test sensors follow the
 * machine's in the list, which grows with them, and a test network replaces the machine's; else
 * these are the backend's calls. */

#ifdef ATL_TEST_HOOKS
int atl_device_sensors_list(const struct device_sensor **sensors);
/* A test sensor's start and stop reach no backend. */
void atl_device_sensors_start(int index, int period_us);
void atl_device_sensors_stop(int index);
void atl_device_connectivity_get(struct device_network *out);

/* A copy of sensor, its strings too, appended to the list: its index, or -1 when the list is full.
 * Any thread. */
int atl_test_device_add_sensor(const struct device_sensor *sensor);
/* The network atl_device_connectivity_get answers from now on; NULL: the machine's again. Any
 * thread. */
void atl_test_device_set_network(const struct device_network *network);
#else
static inline int atl_device_sensors_list(const struct device_sensor **sensors) { return device_sensors_list(sensors); }
static inline void atl_device_sensors_start(int index, int period_us) { device_sensors_start(index, period_us); }
static inline void atl_device_sensors_stop(int index) { device_sensors_stop(index); }
static inline void atl_device_connectivity_get(struct device_network *out) { device_connectivity_get(out); }
#endif

#endif
