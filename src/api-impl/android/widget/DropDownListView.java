/*
 * Copyright (C) 2015 The Android Open Source Project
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
 */

/* From core/java/android/widget/DropDownListView.java at android-17.0.0_r2, modified. */

package android.widget;

import android.annotation.NonNull;
import android.content.Context;
import android.view.View;

class DropDownListView extends ListView {
    /* Pretends touch mode while the user has moved the selection away from the list: a list attempts to
     * resurrect its selection before touch mode reaches the window. */
    private boolean mListSelectionHidden;

    private final boolean mHijackFocus;

    public DropDownListView(@NonNull Context context, boolean hijackFocus) {
        super(context, null, com.android.internal.R.attr.dropDownListViewStyle);
        mHijackFocus = hijackFocus;
    }

    public void setListSelectionHidden(boolean hideListSelection) {
        mListSelectionHidden = hideListSelection;
    }

    @Override
    View obtainView(int position, boolean[] isScrap) {
        View view = super.obtainView(position, isScrap);

        if (view instanceof TextView) {
            ((TextView) view).setHorizontallyScrolling(true);
        }

        return view;
    }

    @Override
    public boolean isInTouchMode() {
        return (mHijackFocus && mListSelectionHidden) || super.isInTouchMode();
    }

    @Override
    public boolean hasWindowFocus() {
        return mHijackFocus || super.hasWindowFocus();
    }

    @Override
    public boolean isFocused() {
        return mHijackFocus || super.isFocused();
    }

    @Override
    public boolean hasFocus() {
        return mHijackFocus || super.hasFocus();
    }
}
