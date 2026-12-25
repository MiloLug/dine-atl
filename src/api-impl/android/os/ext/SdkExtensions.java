/* SPDX-License-Identifier: MIT */

package android.os.ext;

import java.util.Collections;
import java.util.Map;

/** The device has no extension of its API level. */
public class SdkExtensions {
    public static final int AD_SERVICES = 1_000_000;

    private SdkExtensions() {}

    public static int getExtensionVersion(int extension) {
        return 0;
    }

    public static Map<Integer, Integer> getAllExtensionVersions() {
        return Collections.emptyMap();
    }
}
