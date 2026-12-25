/*
 * Copyright (C) 2006 The Android Open Source Project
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
 * From core/java/android/os/SystemProperties.java at android-17.0.0_r2, modified: a fixed set of properties; no
 * handles or change callbacks.
 */

package android.os;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.compat.annotation.UnsupportedAppUsage;

import java.util.HashMap;
import java.util.Map;

import dalvik.system.VMRuntime;

/**
 * Gives access to the system properties store.  The system properties
 * store contains a list of string key-value pairs.
 *
 * <p>Use this class only for the system properties that are local. e.g., within
 * an app, a partition, or a module. For system properties used across the
 * boundaries, formally define them in <code>*.sysprop</code> files and use the
 * auto-generated methods. For more information, see <a href=
 * "https://source.android.com/devices/architecture/sysprops-apis">Implementing
 * System Properties as APIs</a>.</p>
 */
@SystemApi
public class SystemProperties {

    /**
     * Android O removed the property name length limit, but com.amazon.kindle 7.8.1.5
     * uses reflection to read this whenever text is selected (http://b/36095274).
     */
    @Hide
    @UnsupportedAppUsage(trackingBug = 172649311)
    public static final int PROP_NAME_MAX = Integer.MAX_VALUE;

    @Hide
    public static final int PROP_VALUE_MAX = 91;

    /**
     * Get the String value for the given {@code key}.
     *
     * @param key the key to lookup
     * @return an empty string if the {@code key} isn't found
     */
    @NonNull
    @SystemApi
    public static String get(@NonNull String key) {
        return get(key, "");
    }

    /**
     * Get the String value for the given {@code key}.
     *
     * @param key the key to lookup
     * @param def the default value in case the property is not set or empty
     * @return if the {@code key} isn't found, return {@code def} if it isn't null, or an empty
     * string otherwise
     */
    @NonNull
    @SystemApi
    public static String get(@NonNull String key, @Nullable String def) {
        final String value = PROPERTIES.get(key);
        return value != null ? value : def != null ? def : "";
    }

    /**
     * Get the value for the given {@code key}, and return as an integer.
     *
     * @param key the key to lookup
     * @param def a default value to return
     * @return the key parsed as an integer, or def if the key isn't found or
     *         cannot be parsed
     */
    @SystemApi
    public static int getInt(@NonNull String key, int def) {
        try {
            return Integer.decode(get(key));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /**
     * Get the value for the given {@code key}, and return as a long.
     *
     * @param key the key to lookup
     * @param def a default value to return
     * @return the key parsed as a long, or def if the key isn't found or
     *         cannot be parsed
     */
    @SystemApi
    public static long getLong(@NonNull String key, long def) {
        try {
            return Long.decode(get(key));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /**
     * Get the value for the given {@code key}, returned as a boolean.
     * Values 'n', 'no', '0', 'false' or 'off' are considered false.
     * Values 'y', 'yes', '1', 'true' or 'on' are considered true.
     * (case sensitive).
     * If the key does not exist, or has any other value, then the default
     * result is returned.
     *
     * @param key the key to lookup
     * @param def a default value to return
     * @return the key parsed as a boolean, or def if the key isn't found or is
     *         not able to be parsed as a boolean.
     */
    @SystemApi
    public static boolean getBoolean(@NonNull String key, boolean def) {
        switch (get(key)) {
            case "0":
            case "n":
            case "no":
            case "off":
            case "false":
                return false;
            case "1":
            case "y":
            case "yes":
            case "on":
            case "true":
                return true;
            default:
                return def;
        }
    }

    /**
     * Set the value for the given {@code key} to {@code val}.
     *
     * @throws IllegalArgumentException for non read-only properties if the {@code val} exceeds
     * 91 characters
     * @throws RuntimeException if the property cannot be set, for example, if it was blocked by
     * SELinux. libc will log the underlying reason.
     */
    @Hide
    @UnsupportedAppUsage
    public static void set(@NonNull String key, @Nullable String val) {
        // an app may not
        throw new RuntimeException("failed to set system property");
    }

    @UnsupportedAppUsage
    private SystemProperties() {
    }

    // one device, the same for every app
    private static final Map<String, String> PROPERTIES = new HashMap<>();

    static {
        final String abi = "arm64".equals(VMRuntime.getRuntime().vmInstructionSet()) ? "arm64-v8a" : "x86_64";
        PROPERTIES.put("ro.build.version.sdk", "29");
        PROPERTIES.put("ro.build.version.release", "10");
        PROPERTIES.put("ro.build.version.codename", "REL");
        PROPERTIES.put("ro.build.type", "user");
        PROPERTIES.put("ro.build.tags", "release-keys");
        PROPERTIES.put("ro.product.manufacturer", "HTC");
        PROPERTIES.put("ro.product.brand", "google");
        PROPERTIES.put("ro.product.cpu.abilist", abi);
        PROPERTIES.put("ro.product.cpu.abilist64", abi);
    }
}
