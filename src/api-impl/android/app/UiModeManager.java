/*
 * Portions Copyright (C) 2010 The Android Open Source Project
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
 * The API of core/java/android/app/UiModeManager.java at android-security-10.0.0_r75.
 */

package android.app;

import android.content.Context;
import android.content.res.Configuration;

/** Reads the app's configuration; an app can't change it here. */
public class UiModeManager {
    public static final int MODE_NIGHT_AUTO = Configuration.UI_MODE_NIGHT_UNDEFINED >> 4;
    public static final int MODE_NIGHT_NO = Configuration.UI_MODE_NIGHT_NO >> 4;
    public static final int MODE_NIGHT_YES = Configuration.UI_MODE_NIGHT_YES >> 4;
    public static final int ENABLE_CAR_MODE_GO_CAR_HOME = 0x0001;
    public static final int ENABLE_CAR_MODE_ALLOW_SLEEP = 0x0002;
    public static final int DISABLE_CAR_MODE_GO_HOME = 0x0001;

    private final Configuration mConfiguration;

    public UiModeManager(Context context) {
        mConfiguration = context.atl_process_app().config;
    }

    public int getCurrentModeType() {
        return mConfiguration.uiMode & Configuration.UI_MODE_TYPE_MASK;
    }

    public int getNightMode() {
        return (mConfiguration.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                ? MODE_NIGHT_YES : MODE_NIGHT_NO;
    }

    public void setNightMode(int mode) {
    }

    public void enableCarMode(int flags) {
    }

    public void disableCarMode(int flags) {
    }
}
