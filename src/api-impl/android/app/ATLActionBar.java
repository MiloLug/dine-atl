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
 * The tab and navigation logic of core/java/com/android/internal/app/WindowDecorActionBar.java at android-17.0.0_r2.
 */

package android.app;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.SpinnerAdapter;

import java.util.ArrayList;

/** Records what the app sets; nothing is drawn (:=general-todo::ATL-42=:). */
class ATLActionBar extends ActionBar {
    private final Activity mActivity;
    private Context mThemedContext;

    private CharSequence mTitle;
    private boolean mTitleSet; // else the window's
    private CharSequence mSubtitle;
    private int mDisplayOptions;
    private View mCustomView;
    private boolean mShowing = true;

    private int mNavigationMode = NAVIGATION_MODE_STANDARD;
    private final ArrayList<TabImpl> mTabs = new ArrayList<>();
    private TabImpl mSelectedTab;
    private int mSavedTabPosition = Tab.INVALID_POSITION;
    private SpinnerAdapter mListItems;
    private OnNavigationListener mListListener;
    private int mListPosition = -1;

    private final ArrayList<OnMenuVisibilityListener> mMenuVisibilityListeners = new ArrayList<>();
    private boolean mLastMenuVisibility;

    ATLActionBar(Activity activity) {
        mActivity = activity;
        mTitle = activity.getTitle();

        TypedArray a = activity.obtainStyledAttributes(null, com.android.internal.R.styleable.ActionBar,
                com.android.internal.R.attr.actionBarStyle, 0);
        CharSequence title = a.getText(com.android.internal.R.styleable.ActionBar_title);
        if (!TextUtils.isEmpty(title)) {
            setTitle(title);
        }
        CharSequence subtitle = a.getText(com.android.internal.R.styleable.ActionBar_subtitle);
        if (!TextUtils.isEmpty(subtitle)) {
            setSubtitle(subtitle);
        }
        setDisplayOptions(a.getInt(com.android.internal.R.styleable.ActionBar_displayOptions, 0));
        int customLayout = a.getResourceId(com.android.internal.R.styleable.ActionBar_customNavigationLayout, 0);
        a.recycle();
        if (customLayout != 0) {
            setCustomView(customLayout);
            setDisplayShowCustomEnabled(true);
        }
    }

    @Override
    public Context getThemedContext() {
        if (mThemedContext == null) {
            TypedValue outValue = new TypedValue();
            Resources.Theme currentTheme = mActivity.getTheme();
            currentTheme.resolveAttribute(com.android.internal.R.attr.actionBarWidgetTheme, outValue, true);
            int targetThemeRes = outValue.resourceId;
            mThemedContext = targetThemeRes != 0 ? new ContextThemeWrapper(mActivity, targetThemeRes) : mActivity;
        }
        return mThemedContext;
    }

    @Override
    public void setTitle(int resId) {
        setTitle(mActivity.getString(resId));
    }

    @Override
    public void setTitle(CharSequence title) {
        mTitleSet = true;
        mTitle = title;
    }

    @Override
    public void setWindowTitle(CharSequence title) {
        if (!mTitleSet) {
            mTitle = title;
        }
    }

    @Override
    public CharSequence getTitle() {
        return mTitle;
    }

    @Override
    public void setSubtitle(int resId) {
        setSubtitle(mActivity.getString(resId));
    }

    @Override
    public void setSubtitle(CharSequence subtitle) {
        mSubtitle = subtitle;
    }

    @Override
    public CharSequence getSubtitle() {
        return mSubtitle;
    }

    @Override
    public void setIcon(int resId) {}

    @Override
    public void setIcon(Drawable icon) {}

    @Override
    public void setLogo(int resId) {}

    @Override
    public void setLogo(Drawable logo) {}

    @Override
    public void setBackgroundDrawable(Drawable d) {}

    @Override
    public void setCustomView(int resId) {
        setCustomView(LayoutInflater.from(getThemedContext()).inflate(resId, null));
    }

    @Override
    public void setCustomView(View view) {
        mCustomView = view;
    }

    @Override
    public void setCustomView(View view, LayoutParams layoutParams) {
        view.setLayoutParams(layoutParams);
        setCustomView(view);
    }

    @Override
    public View getCustomView() {
        return mCustomView;
    }

    @Override
    public void setDisplayOptions(int options) {
        mDisplayOptions = options;
    }

    @Override
    public void setDisplayOptions(int options, int mask) {
        setDisplayOptions((options & mask) | (mDisplayOptions & ~mask));
    }

    @Override
    public void setDisplayUseLogoEnabled(boolean useLogo) {
        setDisplayOptions(useLogo ? DISPLAY_USE_LOGO : 0, DISPLAY_USE_LOGO);
    }

    @Override
    public void setDisplayShowHomeEnabled(boolean showHome) {
        setDisplayOptions(showHome ? DISPLAY_SHOW_HOME : 0, DISPLAY_SHOW_HOME);
    }

    @Override
    public void setDisplayHomeAsUpEnabled(boolean showHomeAsUp) {
        setDisplayOptions(showHomeAsUp ? DISPLAY_HOME_AS_UP : 0, DISPLAY_HOME_AS_UP);
    }

    @Override
    public void setDisplayShowTitleEnabled(boolean showTitle) {
        setDisplayOptions(showTitle ? DISPLAY_SHOW_TITLE : 0, DISPLAY_SHOW_TITLE);
    }

    @Override
    public void setDisplayShowCustomEnabled(boolean showCustom) {
        setDisplayOptions(showCustom ? DISPLAY_SHOW_CUSTOM : 0, DISPLAY_SHOW_CUSTOM);
    }

    @Override
    public int getDisplayOptions() {
        return mDisplayOptions;
    }

    @Override
    public int getHeight() {
        return 0;
    }

    @Override
    public void show() {
        mShowing = true;
    }

    @Override
    public void hide() {
        mShowing = false;
    }

    @Override
    public boolean isShowing() {
        return mShowing;
    }

    @Override
    public void addOnMenuVisibilityListener(OnMenuVisibilityListener listener) {
        mMenuVisibilityListeners.add(listener);
    }

    @Override
    public void removeOnMenuVisibilityListener(OnMenuVisibilityListener listener) {
        mMenuVisibilityListeners.remove(listener);
    }

    @Override
    public void dispatchMenuVisibilityChanged(boolean isVisible) {
        if (isVisible == mLastMenuVisibility) {
            return;
        }
        mLastMenuVisibility = isVisible;
        for (OnMenuVisibilityListener listener : new ArrayList<>(mMenuVisibilityListeners)) {
            listener.onMenuVisibilityChanged(isVisible);
        }
    }

    @Override
    public int getNavigationMode() {
        return mNavigationMode;
    }

    @Override
    public void setNavigationMode(int mode) {
        if (mNavigationMode == NAVIGATION_MODE_TABS) {
            mSavedTabPosition = getSelectedNavigationIndex();
            selectTab(null);
        }
        mNavigationMode = mode;
        if (mode == NAVIGATION_MODE_TABS && mSavedTabPosition != Tab.INVALID_POSITION) {
            setSelectedNavigationItem(mSavedTabPosition);
            mSavedTabPosition = Tab.INVALID_POSITION;
        }
        selectFirstListItem();
    }

    @Override
    public void setListNavigationCallbacks(SpinnerAdapter adapter, OnNavigationListener callback) {
        mListItems = adapter;
        mListListener = callback;
        mListPosition = -1;
        selectFirstListItem();
    }

    private void selectFirstListItem() {
        if (mNavigationMode == NAVIGATION_MODE_LIST && mListPosition < 0 && mListItems != null
                && mListItems.getCount() > 0) {
            selectListItem(0);
        }
    }

    private void selectListItem(int position) {
        if (position == mListPosition) {
            return;
        }
        mListPosition = position;
        if (mListListener != null) {
            mListListener.onNavigationItemSelected(position, mListItems.getItemId(position));
        }
    }

    @Override
    public void setSelectedNavigationItem(int position) {
        switch (mNavigationMode) {
        case NAVIGATION_MODE_TABS:
            selectTab(mTabs.get(position));
            break;
        case NAVIGATION_MODE_LIST:
            if (mListItems == null) {
                throw new IllegalStateException("Can't set dropdown selected position without an adapter");
            }
            selectListItem(position);
            break;
        default:
            throw new IllegalStateException("setSelectedNavigationIndex not valid for current navigation mode");
        }
    }

    @Override
    public int getSelectedNavigationIndex() {
        switch (mNavigationMode) {
        case NAVIGATION_MODE_TABS:
            return mSelectedTab != null ? mSelectedTab.getPosition() : -1;
        case NAVIGATION_MODE_LIST:
            return mListPosition;
        default:
            return -1;
        }
    }

    @Override
    public int getNavigationItemCount() {
        switch (mNavigationMode) {
        case NAVIGATION_MODE_TABS:
            return mTabs.size();
        case NAVIGATION_MODE_LIST:
            return mListItems != null ? mListItems.getCount() : 0;
        default:
            return 0;
        }
    }

    @Override
    public Tab newTab() {
        return new TabImpl();
    }

    @Override
    public void addTab(Tab tab) {
        addTab(tab, mTabs.isEmpty());
    }

    @Override
    public void addTab(Tab tab, int position) {
        addTab(tab, position, mTabs.isEmpty());
    }

    @Override
    public void addTab(Tab tab, boolean setSelected) {
        addTab(tab, mTabs.size(), setSelected);
    }

    @Override
    public void addTab(Tab tab, int position, boolean setSelected) {
        TabImpl tabi = (TabImpl) tab;
        if (tabi.mCallback == null) {
            throw new IllegalStateException("Action Bar Tab must have a Callback");
        }
        mTabs.add(position, tabi);
        numberTabs(position);
        if (setSelected) {
            selectTab(tab);
        }
    }

    private void numberTabs(int from) {
        for (int i = from; i < mTabs.size(); i++) {
            mTabs.get(i).mPosition = i;
        }
    }

    @Override
    public void removeTab(Tab tab) {
        removeTabAt(tab.getPosition());
    }

    @Override
    public void removeTabAt(int position) {
        if (mTabs.isEmpty()) {
            return;
        }
        int selectedTabPosition = mSelectedTab != null ? mSelectedTab.getPosition() : mSavedTabPosition;
        mTabs.remove(position).mPosition = Tab.INVALID_POSITION;
        numberTabs(position);
        if (selectedTabPosition == position) {
            selectTab(mTabs.isEmpty() ? null : mTabs.get(Math.max(0, position - 1)));
        }
    }

    @Override
    public void removeAllTabs() {
        if (mSelectedTab != null) {
            selectTab(null);
        }
        mTabs.clear();
        mSavedTabPosition = Tab.INVALID_POSITION;
    }

    @Override
    public void selectTab(Tab tab) {
        if (mNavigationMode != NAVIGATION_MODE_TABS) {
            mSavedTabPosition = tab != null ? tab.getPosition() : Tab.INVALID_POSITION;
            return;
        }

        FragmentTransaction trans = mActivity.getFragmentManager().beginTransaction().disallowAddToBackStack();
        if (mSelectedTab == tab) {
            if (mSelectedTab != null) {
                mSelectedTab.mCallback.onTabReselected(mSelectedTab, trans);
            }
        } else {
            if (mSelectedTab != null) {
                mSelectedTab.mCallback.onTabUnselected(mSelectedTab, trans);
            }
            mSelectedTab = (TabImpl) tab;
            if (mSelectedTab != null) {
                mSelectedTab.mCallback.onTabSelected(mSelectedTab, trans);
            }
        }
        if (!trans.isEmpty()) {
            trans.commit();
        }
    }

    @Override
    public Tab getSelectedTab() {
        return mSelectedTab;
    }

    @Override
    public Tab getTabAt(int index) {
        return mTabs.get(index);
    }

    @Override
    public int getTabCount() {
        return mTabs.size();
    }

    private final class TabImpl extends Tab {
        private TabListener mCallback;
        private Object mTag;
        private Drawable mIcon;
        private CharSequence mText;
        private CharSequence mContentDesc;
        private int mPosition = INVALID_POSITION;
        private View mCustomView;

        @Override
        public Object getTag() {
            return mTag;
        }

        @Override
        public Tab setTag(Object tag) {
            mTag = tag;
            return this;
        }

        @Override
        public Tab setTabListener(TabListener callback) {
            mCallback = callback;
            return this;
        }

        @Override
        public View getCustomView() {
            return mCustomView;
        }

        @Override
        public Tab setCustomView(View view) {
            mCustomView = view;
            return this;
        }

        @Override
        public Tab setCustomView(int layoutResId) {
            return setCustomView(LayoutInflater.from(getThemedContext()).inflate(layoutResId, null));
        }

        @Override
        public Drawable getIcon() {
            return mIcon;
        }

        @Override
        public Tab setIcon(Drawable icon) {
            mIcon = icon;
            return this;
        }

        @Override
        public Tab setIcon(int resId) {
            return setIcon(mActivity.getDrawable(resId));
        }

        @Override
        public int getPosition() {
            return mPosition;
        }

        @Override
        public CharSequence getText() {
            return mText;
        }

        @Override
        public Tab setText(CharSequence text) {
            mText = text;
            return this;
        }

        @Override
        public Tab setText(int resId) {
            return setText(mActivity.getResources().getText(resId));
        }

        @Override
        public void select() {
            selectTab(this);
        }

        @Override
        public Tab setContentDescription(int resId) {
            return setContentDescription(mActivity.getResources().getText(resId));
        }

        @Override
        public Tab setContentDescription(CharSequence contentDesc) {
            mContentDesc = contentDesc;
            return this;
        }

        @Override
        public CharSequence getContentDescription() {
            return mContentDesc;
        }
    }
}
