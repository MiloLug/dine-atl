// SPDX-License-Identifier: MIT
package dev.dine.framework.device;

import android.atl.ATLTestHooks;
import android.hardware.Sensor;
import android.hardware.SensorManager;

// The test hooks' sensors are the process's and can't be removed: each name is added once, and
// ATLTestHooks' lock keeps two apps of one VM from adding it twice.
final class TestSensors {
	static Sensor find(SensorManager manager, String name, int type, int minDelayUs) {
		synchronized (ATLTestHooks.class) {
			for (Sensor sensor : manager.getSensorList(Sensor.TYPE_ALL)) {
				if (sensor.getName().equals(name))
					return sensor;
			}
			if (ATLTestHooks.addSensor(type, name, "dine", 1, 100, 0.01f, 0.5f, minDelayUs, 0) < 0)
				throw new IllegalStateException("the test hooks' sensor list is full");
			for (Sensor sensor : manager.getSensorList(Sensor.TYPE_ALL)) {
				if (sensor.getName().equals(name))
					return sensor;
			}
			throw new IllegalStateException("the manager's list misses the added " + name);
		}
	}

	static void event(Sensor sensor, long timestamp, int accuracy, float... values) {
		ATLTestHooks.sensorEvent(sensor.getHandle(), timestamp, accuracy, values);
	}
}
