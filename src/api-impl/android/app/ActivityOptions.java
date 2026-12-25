/*
 * Portions Copyright (C) 2012 The Android Open Source Project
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
 * The API of core/java/android/app/ActivityOptions.java at android-17.0.0_r2.
 */

package android.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.Pair;
import android.view.View;

/** Context.startActivity ignores options (:=general-todo::ATL-277=:): only what has a getter is kept. */
public class ActivityOptions {
    private static final String KEY_LAUNCH_BOUNDS = "android:activity.launchBounds";
    private static final String KEY_LAUNCH_DISPLAY_ID = "android.activity.launchDisplayId";

    private Rect mLaunchBounds;
    private int mLaunchDisplayId = -1; // Display.INVALID_DISPLAY

    public ActivityOptions() {
    }

    public static ActivityOptions makeBasic() {
        return new ActivityOptions();
    }

    public static ActivityOptions makeCustomAnimation(Context context, int enterResId, int exitResId) {
        return new ActivityOptions();
    }

    public static ActivityOptions makeScaleUpAnimation(View source, int startX, int startY, int width, int height) {
        return new ActivityOptions();
    }

    public static ActivityOptions makeClipRevealAnimation(View source, int startX, int startY, int width, int height) {
        return new ActivityOptions();
    }

    public static ActivityOptions makeThumbnailScaleUpAnimation(View source, Bitmap thumbnail, int startX, int startY) {
        return new ActivityOptions();
    }

    public static ActivityOptions makeSceneTransitionAnimation(Activity activity, View sharedElement,
            String sharedElementName) {
        return new ActivityOptions();
    }

    @SafeVarargs
    public static ActivityOptions makeSceneTransitionAnimation(Activity activity,
            Pair<View, String>... sharedElements) {
        return new ActivityOptions();
    }

    public static ActivityOptions makeTaskLaunchBehind() {
        return new ActivityOptions();
    }

    public ActivityOptions setLaunchBounds(Rect screenSpacePixelRect) {
        mLaunchBounds = screenSpacePixelRect != null ? new Rect(screenSpacePixelRect) : null;
        return this;
    }

    public Rect getLaunchBounds() {
        return mLaunchBounds;
    }

    public ActivityOptions setLaunchDisplayId(int launchDisplayId) {
        mLaunchDisplayId = launchDisplayId;
        return this;
    }

    public int getLaunchDisplayId() {
        return mLaunchDisplayId;
    }

    public void update(ActivityOptions otherOptions) {
        if (otherOptions.mLaunchBounds != null) {
            mLaunchBounds = otherOptions.mLaunchBounds;
        }
        if (otherOptions.mLaunchDisplayId != -1) {
            mLaunchDisplayId = otherOptions.mLaunchDisplayId;
        }
    }

    public Bundle toBundle() {
        Bundle b = new Bundle();
        if (mLaunchBounds != null) {
            b.putParcelable(KEY_LAUNCH_BOUNDS, mLaunchBounds);
        }
        if (mLaunchDisplayId != -1) {
            b.putInt(KEY_LAUNCH_DISPLAY_ID, mLaunchDisplayId);
        }
        return b;
    }
}
