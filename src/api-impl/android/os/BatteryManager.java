/*
 * Copyright (C) 2008 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * From core/java/android/os/BatteryManager.java at android-17.0.0_r2, modified: the constants; no battery service.
 */

package android.os;

import android.Manifest.permission;
import android.annotation.Hide;
import android.annotation.SystemApi;
import android.app.Application;
import android.atl.ATLLoadedApp;
import android.compat.annotation.UnsupportedAppUsage;
import android.content.Intent;

/**
 * The BatteryManager class contains strings and constants used for values
 * in the {@link android.content.Intent#ACTION_BATTERY_CHANGED} Intent, and
 * provides a method for querying battery and charging properties.
 */
public class BatteryManager {
    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the current status constant.
     */
    public static final String EXTRA_STATUS = "status";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the current health constant.
     */
    public static final String EXTRA_HEALTH = "health";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * boolean indicating whether a battery is present.
     */
    public static final String EXTRA_PRESENT = "present";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer field containing the current battery level, from 0 to
     * {@link #EXTRA_SCALE}.
     */
    public static final String EXTRA_LEVEL = "level";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Boolean field indicating whether the battery is currently considered to be
     * low, that is whether a {@link Intent#ACTION_BATTERY_LOW} broadcast
     * has been sent.
     */
    public static final String EXTRA_BATTERY_LOW = "battery_low";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the maximum battery level.
     */
    public static final String EXTRA_SCALE = "scale";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the resource ID of a small status bar icon
     * indicating the current battery state.
     */
    public static final String EXTRA_ICON_SMALL = "icon-small";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer indicating whether the device is plugged in to a power
     * source; 0 means it is on battery, other constants are different
     * types of power sources.
     */
    public static final String EXTRA_PLUGGED = "plugged";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the current battery voltage level.
     */
    public static final String EXTRA_VOLTAGE = "voltage";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the current battery temperature.
     */
    public static final String EXTRA_TEMPERATURE = "temperature";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * String describing the technology of the current battery.
     */
    public static final String EXTRA_TECHNOLOGY = "technology";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value set to nonzero if an unsupported charger is attached
     * to the device.
     */
    @Hide
    @UnsupportedAppUsage
    public static final String EXTRA_INVALID_CHARGER = "invalid_charger";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value set to the maximum charging current supported by the charger in micro amperes.
     */
    @Hide
    @UnsupportedAppUsage(maxTargetSdk = Build.VERSION_CODES.R, trackingBug = 170729553)
    public static final String EXTRA_MAX_CHARGING_CURRENT = "max_charging_current";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value set to the maximum charging voltage supported by the charger in micro volts.
     */
    @Hide
    @UnsupportedAppUsage(maxTargetSdk = Build.VERSION_CODES.R, trackingBug = 170729553)
    public static final String EXTRA_MAX_CHARGING_VOLTAGE = "max_charging_voltage";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * integer containing the charge counter present in the battery.
     * It shows the available battery power in µAh
     */
    @Hide
     @UnsupportedAppUsage(maxTargetSdk = Build.VERSION_CODES.R, trackingBug = 170729553)
     public static final String EXTRA_CHARGE_COUNTER = "charge_counter";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Current int sequence number of the update.
     */
    @Hide
    public static final String EXTRA_SEQUENCE = "seq";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value representing the battery charging cycle count.
     */
    public static final String EXTRA_CYCLE_COUNT = "android.os.extra.CYCLE_COUNT";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value representing the battery charging status.
     */
    public static final String EXTRA_CHARGING_STATUS = "android.os.extra.CHARGING_STATUS";
    // TODO: b/461917615 - add EXTRA_CHARGING_STATUS API constants with clear definitions

    /**
     * Battery capacity level is unsupported.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    public static final int BATTERY_CAPACITY_LEVEL_UNSUPPORTED = -1;

    /**
     * Battery capacity level is unknown.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    public static final int BATTERY_CAPACITY_LEVEL_UNKNOWN = 0;

    /**
     * Battery capacity level is critical. The Android framework has been notified to schedule
     * a shutdown by this value.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    public static final int BATTERY_CAPACITY_LEVEL_CRITICAL = 1;

    /**
     * Battery capacity level is low. The Android framework must limit background jobs to avoid
     * impacting charging speed.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    public static final int BATTERY_CAPACITY_LEVEL_LOW = 2;

    /**
     * Battery capacity level is normal. Battery level and charging rates are normal, battery
     * temperature is within the normal range, and adapter power is enough to charge the battery
     * at an acceptable rate. The Android framework can run light background tasks without
     * affecting charging performance severely.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    public static final int BATTERY_CAPACITY_LEVEL_NORMAL = 3;

    /**
     * Battery capacity level is high. Battery level is high, battery temperature is within the
     * normal range, and adapter power is enough to charge the battery at an acceptable rate
     * while running background loads. The Android framework can run background tasks without
     * affecting charging or battery performance.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    public static final int BATTERY_CAPACITY_LEVEL_HIGH = 4;

    /**
     * Battery capacity level is full. The battery is full, the battery temperature is within the
     * normal range, and adapter power is enough to sustain running background loads. The Android
     * framework can run background tasks without affecting the battery level or battery
     * performance.
     *
     * @see #EXTRA_CAPACITY_LEVEL
     */
    public static final int BATTERY_CAPACITY_LEVEL_FULL = 5;

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_CHANGED}:
     * Int value representing the battery's capacity level. These constants are key indicators of
     * battery status and system capabilities, guiding power management decisions for both the
     * system and apps.
     *
     * @see #BATTERY_CAPACITY_LEVEL_UNSUPPORTED
     * @see #BATTERY_CAPACITY_LEVEL_UNKNOWN
     * @see #BATTERY_CAPACITY_LEVEL_CRITICAL
     * @see #BATTERY_CAPACITY_LEVEL_LOW
     * @see #BATTERY_CAPACITY_LEVEL_NORMAL
     * @see #BATTERY_CAPACITY_LEVEL_HIGH
     * @see #BATTERY_CAPACITY_LEVEL_FULL
     */
    public static final String EXTRA_CAPACITY_LEVEL = "android.os.extra.CAPACITY_LEVEL";

    /**
     * Extra for {@link android.content.Intent#ACTION_BATTERY_LEVEL_CHANGED}:
     * Contains list of Bundles representing battery events
     */
    @SystemApi
    public static final String EXTRA_EVENTS = "android.os.extra.EVENTS";

    /**
     * Extra for event in {@link android.content.Intent#ACTION_BATTERY_LEVEL_CHANGED}:
     * Long value representing time when event occurred as returned by
     * {@link android.os.SystemClock#elapsedRealtime()}
     */
    @SystemApi
    public static final String EXTRA_EVENT_TIMESTAMP = "android.os.extra.EVENT_TIMESTAMP";

    // values for "status" field in the ACTION_BATTERY_CHANGED Intent
    public static final int BATTERY_STATUS_UNKNOWN = 1;
    public static final int BATTERY_STATUS_CHARGING = 2;
    public static final int BATTERY_STATUS_DISCHARGING = 3;
    public static final int BATTERY_STATUS_NOT_CHARGING = 4;
    public static final int BATTERY_STATUS_FULL = 5;

    // values for "health" field in the ACTION_BATTERY_CHANGED Intent
    public static final int BATTERY_HEALTH_UNKNOWN = 1;
    public static final int BATTERY_HEALTH_GOOD = 2;
    public static final int BATTERY_HEALTH_OVERHEAT = 3;
    public static final int BATTERY_HEALTH_DEAD = 4;
    public static final int BATTERY_HEALTH_OVER_VOLTAGE = 5;
    public static final int BATTERY_HEALTH_COLD = 7;

    // values of the "plugged" field in the ACTION_BATTERY_CHANGED intent.
    // These must be powers of 2.
    /** Power source is an AC charger. */
    public static final int BATTERY_PLUGGED_AC = 1;
    /** Power source is a USB port. */
    public static final int BATTERY_PLUGGED_USB = 2;
    /** Power source is wireless. */
    public static final int BATTERY_PLUGGED_WIRELESS = 4;
    /** Power source is dock. */
    public static final int BATTERY_PLUGGED_DOCK = 8;

    @Hide
    public static final int BATTERY_PLUGGED_NONE = 0;

    // values for "charge policy" property

    /**
     * Default policy (e.g. normal).
     */
    @SystemApi
    public static final int CHARGING_POLICY_DEFAULT = 1;

    // values for "battery part status" property

    /**
     * Battery part status is not supported.
     */
    @SystemApi
    public static final int PART_STATUS_UNSUPPORTED = 0;

    /**
     * Battery is the original device battery.
     */
    @SystemApi
    public static final int PART_STATUS_ORIGINAL = 1;

    /**
     * Battery has been replaced.
     */
    @SystemApi
    public static final int PART_STATUS_REPLACED = 2;

    /**
     * Sent when the device's battery has started charging (or has reached full charge
     * and the device is on power).  This is a good time to do work that you would like to
     * avoid doing while on battery (that is to avoid draining the user's battery due to
     * things they don't care enough about).
     *
     * This is paired with {@link #ACTION_DISCHARGING}.  The current state can always
     * be retrieved with {@link #isCharging()}.
     */
    public static final String ACTION_CHARGING = "android.os.action.CHARGING";

    /**
     * Sent when the device's battery may be discharging, so apps should avoid doing
     * extraneous work that would cause it to discharge faster.
     *
     * This is paired with {@link #ACTION_CHARGING}.  The current state can always
     * be retrieved with {@link #isCharging()}.
     */
    public static final String ACTION_DISCHARGING = "android.os.action.DISCHARGING";

    /*
     * Battery property identifiers.  These must match the values in
     * frameworks/native/include/batteryservice/BatteryService.h
     */
    /** Battery capacity in microampere-hours, as an integer. */
    public static final int BATTERY_PROPERTY_CHARGE_COUNTER = 1;

    /**
     * Instantaneous battery current in microamperes, as an integer.  Positive
     * values indicate net current entering the battery from a charge source,
     * negative values indicate net current discharging from the battery.
     */
    public static final int BATTERY_PROPERTY_CURRENT_NOW = 2;

    /**
     * Average battery current in microamperes, as an integer.  Positive
     * values indicate net current entering the battery from a charge source,
     * negative values indicate net current discharging from the battery.
     * The time period over which the average is computed may depend on the
     * fuel gauge hardware and its configuration.
     */
    public static final int BATTERY_PROPERTY_CURRENT_AVERAGE = 3;

    /**
     * Remaining battery capacity as an integer percentage of total capacity
     * (with no fractional part).
     */
    public static final int BATTERY_PROPERTY_CAPACITY = 4;

    /**
     * Battery remaining energy in nanowatt-hours, as a long integer.
     */
    public static final int BATTERY_PROPERTY_ENERGY_COUNTER = 5;

    /**
     * Battery charge status, from a BATTERY_STATUS_* value.
     */
    public static final int BATTERY_PROPERTY_STATUS = 6;

    /**
     * Battery manufacturing date is reported in epoch. The 0 timepoint
     * begins at midnight Coordinated Universal Time (UTC) on January 1, 1970.
     * It is a long integer in seconds.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     *
     * Example: <code>
     *  // The value returned from the API can be used to create a Date, used
     *  // to set the time on a calendar and coverted to a string.
     *  import java.util.Date;
     *
     *  mBatteryManager = mContext.getSystemService(BatteryManager.class);
     *  final long manufacturingDate =
     *      mBatteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_MANUFACTURING_DATE);
     *  Date date = new Date(manufacturingDate);
     *  Calendar calendar = Calendar.getInstance();
     *  calendar.setTime(date);
     * // Convert to yyyy-MM-dd HH:mm:ss format string
     *  SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
     *  String dateString = sdf.format(date);
     * </code>
     */
    @SystemApi
    public static final int BATTERY_PROPERTY_MANUFACTURING_DATE = 7;

    /**
     * The date of first usage is reported in epoch. The 0 timepoint
     * begins at midnight Coordinated Universal Time (UTC) on January 1, 1970.
     * It is a long integer in seconds.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     *
     * {@link BATTERY_PROPERTY_MANUFACTURING_DATE for sample code}
     */
    @SystemApi
    public static final int BATTERY_PROPERTY_FIRST_USAGE_DATE = 8;

    /**
     * Battery charging policy from a CHARGING_POLICY_* value..
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @SystemApi
    public static final int BATTERY_PROPERTY_CHARGING_POLICY = 9;

    /**
     * Percentage representing the measured battery state of health.
     * This is the remaining estimated full charge capacity relative
     * to the rated capacity in %.
     */
    public static final int BATTERY_PROPERTY_STATE_OF_HEALTH = 10;

    /**
     * Battery part serial number.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @SystemApi
    public static final int BATTERY_PROPERTY_SERIAL_NUMBER = 11;

    /**
     * Battery part status from a BATTERY_PART_STATUS_* value.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @SystemApi
    public static final int BATTERY_PROPERTY_PART_STATUS = 12;

    /**
     * Battery part manufacturer name, as a string.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @SystemApi
    public static final int BATTERY_PROPERTY_MANUFACTURER = 13;

    /**
     * Battery part model name, assigned by its manufacturer, as a string.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @SystemApi
    public static final int BATTERY_PROPERTY_MODEL_NAME = 14;

    /**
     * The minimum expected value for the battery's design voltage, as a long integer in
     * micro-Volts.
     *
     * This is usually the same as the battery's actual design voltage, but may be different if the
     * actual design voltage is not known. This represents a nominal battery voltage that has no
     * particular relationship to absolute thresholds: the battery voltage may safely fall below or
     * rise above this voltage with no particular battery behavior guaranteed to occur.
     *
     * Users should take care not to confuse this value with an absolute minimum allowed battery
     * voltage, despite its name. 'Minimum' here allows for uncertainty in what the battery's design
     * parameters are, allowing a system to report its design voltage when only a range of nominal
     * values are known. A related 'maximum design voltage' property would provide the upper bound
     * to this property's lower bound, and they would be equal if a precise design voltage were
     * known.
     *
     * This value should be treated as advisory only, reflecting design goals of the battery
     * subsystem without making any statements about the absolute limits or its guarantees.
     *
     * <p class="note">
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @SystemApi
    public static final int BATTERY_PROPERTY_VOLTAGE_MIN_DESIGN = 15;

    /**
     * Return whether the device is plugged in.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @Hide
    public static final int BATTERY_PROPERTY_PLUGGED_IN = 16;

    /**
     * Return whether the battery defender is active.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @Hide
    public static final int BATTERY_PROPERTY_BATTERY_DEFENDER_ACTIVE = 17;

    /**
     * Return whether incompatible charging is active.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @Hide
    public static final int BATTERY_PROPERTY_INCOMPATIBLE_CHARGING = 18;

    /**
     * Return whether power save mode is active.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @Hide
    public static final int BATTERY_PROPERTY_POWER_SAVE = 19;

    /**
     * Return whether extreme power save mode is enabled.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @Hide
    public static final int BATTERY_PROPERTY_EXTREME_POWER_SAVE = 20;

    /**
     * Return whether the battery state is unknown (meaning that the battery cannot be detected).
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @Hide
    public static final int BATTERY_PROPERTY_STATE_UNKNOWN = 21;

    /**
     * Return whether the show battery percent setting is enabled.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @Hide
    public static final int BATTERY_PROPERTY_SHOW_BATTERY_PERCENT_SETTING = 22;

    /**
     * Return the battery time remaining estimate.
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @Hide
    public static final int BATTERY_PROPERTY_BATTERY_TIME_REMAINING_ESTIMATE = 23;

    /**
     * Return how the device is plugged in (wired, wireless, dock).
     * <p>
     * The sender must hold the {@link android.Manifest.permission#BATTERY_STATS} permission.
     */
    @Hide
    public static final int BATTERY_PROPERTY_PLUGGED_TYPE = 24;

    /** @hide */
    public BatteryManager() {}

    /** Nothing watches the battery. */
    public boolean isCharging() {
        return false;
    }

    /** No property is known: {@link Integer#MIN_VALUE}, or 0 for an app that targets less than API 28. */
    public int getIntProperty(int id) {
        final ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
        final Application application = app != null ? app.getApplication() : null;
        final int target = application != null ? application.getApplicationInfo().targetSdkVersion : Build.VERSION.SDK_INT;
        return target >= Build.VERSION_CODES.P ? Integer.MIN_VALUE : 0;
    }

    public long getLongProperty(int id) {
        return Long.MIN_VALUE;
    }

    /** @hide */
    public static boolean isPlugWired(int plugType) {
        return plugType == BATTERY_PLUGGED_USB || plugType == BATTERY_PLUGGED_AC;
    }

    public long computeChargeTimeRemaining() {
        return -1;
    }
}
