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
 */

/*
 * AOSP's ViewGroup.java from android-security-10.0.0_r75, without its documentation,
 * accessibility, autofill, drag and drop, hover targets, layout animations and transient views;
 * modified for ATL: the children's toolkit nodes follow mChildren, and LayoutParams carry ATL's
 * gravity and weight.
 */

package android.view;

import android.animation.LayoutTransition;
import android.atl.ATLCanvas;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.animation.Transformation;

import com.android.internal.R;

import java.util.ArrayList;
import java.util.Collection;
import java.util.function.Predicate;

public abstract class ViewGroup extends View implements ViewParent, ViewManager {
	private static final String TAG = "ViewGroup";

	private static final boolean DBG = false;

	protected ArrayList<View> mDisappearingChildren;

	protected OnHierarchyChangeListener mOnHierarchyChangeListener;

	private View mFocused;

	private View mDefaultFocus;

	View mFocusedInCluster;

	private float[] mTempPoint;

	private TouchTarget mFirstTouchTarget;

	private long mLastTouchDownTime;

	private int mLastTouchDownIndex = -1;

	private float mLastTouchDownX;

	private float mLastTouchDownY;

	protected int mGroupFlags;

	private int mLayoutMode = LAYOUT_MODE_UNDEFINED;

	static final int FLAG_CLIP_CHILDREN = 0x1;

	private static final int FLAG_CLIP_TO_PADDING = 0x2;

	private static final int FLAG_RUN_ANIMATION = 0x8;

	static final int FLAG_ANIMATION_DONE = 0x10;

	private static final int FLAG_PADDING_NOT_NULL = 0x20;

	@Deprecated
	private static final int FLAG_ANIMATION_CACHE = 0x40;

	protected static final int FLAG_USE_CHILD_DRAWING_ORDER = 0x400;

	protected static final int FLAG_SUPPORT_STATIC_TRANSFORMATIONS = 0x800;

	private static final int FLAG_ADD_STATES_FROM_CHILDREN = 0x2000;

	@Deprecated
	private static final int FLAG_ALWAYS_DRAWN_WITH_CACHE = 0x4000;

	private static final int FLAG_NOTIFY_CHILDREN_ON_DRAWABLE_STATE_CHANGE = 0x10000;

	private static final int FLAG_MASK_FOCUSABILITY = 0x60000;

	public static final int FOCUS_BEFORE_DESCENDANTS = 0x20000;

	public static final int FOCUS_AFTER_DESCENDANTS = 0x40000;

	public static final int FOCUS_BLOCK_DESCENDANTS = 0x60000;

	private static final int[] DESCENDANT_FOCUSABILITY_FLAGS =
			{FOCUS_BEFORE_DESCENDANTS, FOCUS_AFTER_DESCENDANTS,
					FOCUS_BLOCK_DESCENDANTS};

	protected static final int FLAG_DISALLOW_INTERCEPT = 0x80000;

	private static final int FLAG_SPLIT_MOTION_EVENTS = 0x200000;

	private static final int FLAG_PREVENT_DISPATCH_ATTACHED_TO_WINDOW = 0x400000;

	private static final int FLAG_LAYOUT_MODE_WAS_EXPLICITLY_SET = 0x800000;

	static final int FLAG_IS_TRANSITION_GROUP = 0x1000000;

	static final int FLAG_IS_TRANSITION_GROUP_SET = 0x2000000;

	static final int FLAG_TOUCHSCREEN_BLOCKS_FOCUS = 0x4000000;

	protected int mPersistentDrawingCache;

	@Deprecated
	public static final int PERSISTENT_SCROLLING_CACHE = 0x2;

	@Deprecated
	public static final int PERSISTENT_ALL_CACHES = 0x3;

	private static final int LAYOUT_MODE_UNDEFINED = -1;

	public static final int LAYOUT_MODE_OPTICAL_BOUNDS = 1;

	protected static final int CLIP_TO_PADDING_MASK = FLAG_CLIP_TO_PADDING | FLAG_PADDING_NOT_NULL;

	private View[] mChildren;
	/** The children in order, kept with mChildren; a change to the list itself changes no child. */
	public ArrayList<View> children = new ArrayList<View>();

	private int mChildrenCount;

	boolean mSuppressLayout = false;

	private boolean mLayoutCalledWhileSuppressed = false;

	private static final int ARRAY_INITIAL_CAPACITY = 12;

	private static final int ARRAY_CAPACITY_INCREMENT = 12;

	private static float[] sDebugLines;

	private LayoutTransition mTransition;

	private ArrayList<View> mTransitioningViews;

	private ArrayList<View> mVisibilityChangingChildren;

	private ArrayList<View> mPreSortedChildren;

	private int mChildCountWithTransientState = 0;

	private int mNestedScrollAxes;

	int mChildUnhandledKeyListeners = 0;

	public ViewGroup(Context context) {
		this(context, null);
	}

	public ViewGroup(Context context, AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public ViewGroup(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, 0);
	}

	public ViewGroup(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);

		initViewGroup();
		initFromAttributes(context, attrs, defStyleAttr, defStyleRes);
	}

	private void initViewGroup() {
		if (!debugDraw()) {
			setFlags(WILL_NOT_DRAW, DRAW_MASK);
		}
		mGroupFlags |= FLAG_CLIP_CHILDREN;
		mGroupFlags |= FLAG_CLIP_TO_PADDING;
		mGroupFlags |= FLAG_ANIMATION_DONE;
		mGroupFlags |= FLAG_ANIMATION_CACHE;
		mGroupFlags |= FLAG_ALWAYS_DRAWN_WITH_CACHE;

		if (mContext.getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.HONEYCOMB) {
			mGroupFlags |= FLAG_SPLIT_MOTION_EVENTS;
		}

		setDescendantFocusability(FOCUS_BEFORE_DESCENDANTS);

		mChildren = new View[ARRAY_INITIAL_CAPACITY];
		mChildrenCount = 0;

		mPersistentDrawingCache = PERSISTENT_SCROLLING_CACHE;
	}

	private void initFromAttributes(
			Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		final TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.ViewGroup,
				defStyleAttr, defStyleRes);
		saveAttributeDataForStyleable(context, R.styleable.ViewGroup, attrs, a, defStyleAttr,
				defStyleRes);

		final int N = a.getIndexCount();
		for (int i = 0; i < N; i++) {
			int attr = a.getIndex(i);
			switch (attr) {
				case R.styleable.ViewGroup_clipChildren:
					setClipChildren(a.getBoolean(attr, true));
					break;
				case R.styleable.ViewGroup_clipToPadding:
					setClipToPadding(a.getBoolean(attr, true));
					break;
				case R.styleable.ViewGroup_animationCache:
					setAnimationCacheEnabled(a.getBoolean(attr, true));
					break;
				case R.styleable.ViewGroup_persistentDrawingCache:
					setPersistentDrawingCache(a.getInt(attr, PERSISTENT_SCROLLING_CACHE));
					break;
				case R.styleable.ViewGroup_addStatesFromChildren:
					setAddStatesFromChildren(a.getBoolean(attr, false));
					break;
				case R.styleable.ViewGroup_alwaysDrawnWithCache:
					setAlwaysDrawnWithCacheEnabled(a.getBoolean(attr, true));
					break;
				case R.styleable.ViewGroup_descendantFocusability:
					setDescendantFocusability(DESCENDANT_FOCUSABILITY_FLAGS[a.getInt(attr, 0)]);
					break;
				case R.styleable.ViewGroup_splitMotionEvents:
					setMotionEventSplittingEnabled(a.getBoolean(attr, false));
					break;
				case R.styleable.ViewGroup_animateLayoutChanges:
					boolean animateLayoutChanges = a.getBoolean(attr, false);
					if (animateLayoutChanges) {
						setLayoutTransition(new LayoutTransition());
					}
					break;
				case R.styleable.ViewGroup_layoutMode:
					setLayoutMode(a.getInt(attr, LAYOUT_MODE_UNDEFINED));
					break;
				case R.styleable.ViewGroup_transitionGroup:
					setTransitionGroup(a.getBoolean(attr, false));
					break;
				case R.styleable.ViewGroup_touchscreenBlocksFocus:
					setTouchscreenBlocksFocus(a.getBoolean(attr, false));
					break;
			}
		}

		a.recycle();
	}

	public int getDescendantFocusability() {
		return mGroupFlags & FLAG_MASK_FOCUSABILITY;
	}

	public void setDescendantFocusability(int focusability) {
		switch (focusability) {
			case FOCUS_BEFORE_DESCENDANTS:
			case FOCUS_AFTER_DESCENDANTS:
			case FOCUS_BLOCK_DESCENDANTS:
				break;
			default:
				throw new IllegalArgumentException("must be one of FOCUS_BEFORE_DESCENDANTS, "
						+ "FOCUS_AFTER_DESCENDANTS, FOCUS_BLOCK_DESCENDANTS");
		}
		mGroupFlags &= ~FLAG_MASK_FOCUSABILITY;
		mGroupFlags |= (focusability & FLAG_MASK_FOCUSABILITY);
	}

	@Override
	void handleFocusGainInternal(int direction, Rect previouslyFocusedRect) {
		if (mFocused != null) {
			mFocused.unFocus(this);
			mFocused = null;
			mFocusedInCluster = null;
		}
		super.handleFocusGainInternal(direction, previouslyFocusedRect);
	}

	@Override
	public void requestChildFocus(View child, View focused) {
		if (DBG) {
			System.out.println(this + " requestChildFocus()");
		}
		if (getDescendantFocusability() == FOCUS_BLOCK_DESCENDANTS) {
			return;
		}

		super.unFocus(focused);

		if (mFocused != child) {
			if (mFocused != null) {
				mFocused.unFocus(focused);
			}

			mFocused = child;
		}
		if (parent != null) {
			parent.requestChildFocus(this, focused);
		}
	}

	void setDefaultFocus(View child) {
		if (mDefaultFocus != null && mDefaultFocus.isFocusedByDefault()) {
			return;
		}

		mDefaultFocus = child;

		if (parent instanceof ViewGroup) {
			((ViewGroup) parent).setDefaultFocus(this);
		}
	}

	void clearDefaultFocus(View child) {
		if (mDefaultFocus != child && mDefaultFocus != null
				&& mDefaultFocus.isFocusedByDefault()) {
			return;
		}

		mDefaultFocus = null;

		for (int i = 0; i < mChildrenCount; ++i) {
			View sibling = mChildren[i];
			if (sibling.isFocusedByDefault()) {
				mDefaultFocus = sibling;
				return;
			} else if (mDefaultFocus == null && sibling.hasDefaultFocus()) {
				mDefaultFocus = sibling;
			}
		}

		if (parent instanceof ViewGroup) {
			((ViewGroup) parent).clearDefaultFocus(this);
		}
	}

	@Override
	boolean hasDefaultFocus() {
		return mDefaultFocus != null || super.hasDefaultFocus();
	}

	void clearFocusedInCluster(View child) {
		if (mFocusedInCluster != child) {
			return;
		}
		clearFocusedInCluster();
	}

	void clearFocusedInCluster() {
		View top = findKeyboardNavigationCluster();
		ViewParent parent = this;
		do {
			((ViewGroup) parent).mFocusedInCluster = null;
			if (parent == top) {
				break;
			}
			parent = parent.getParent();
		} while (parent instanceof ViewGroup);
	}

	@Override
	public void focusableViewAvailable(View v) {
		if (parent != null

				&& (getDescendantFocusability() != FOCUS_BLOCK_DESCENDANTS)
				&& ((mViewFlags & VISIBILITY_MASK) == VISIBLE)
				&& (isFocusableInTouchMode() || !shouldBlockFocusForTouchscreen())

				&& !(isFocused() && getDescendantFocusability() != FOCUS_AFTER_DESCENDANTS)) {
			parent.focusableViewAvailable(v);
		}
	}

	@Override
	public View focusSearch(View focused, int direction) {
		if (isRootNamespace() || !(parent instanceof ViewGroup)) {
			return FocusFinder.getInstance().findNextFocus(this, focused, direction);
		} else if (parent != null) {
			return parent.focusSearch(focused, direction);
		}
		return null;
	}

	@Override
	public boolean requestChildRectangleOnScreen(View child, Rect rectangle, boolean immediate) {
		return false;
	}

	public void childHasTransientStateChanged(View child, boolean childHasTransientState) {
		final boolean oldHasTransientState = hasTransientState();
		if (childHasTransientState) {
			mChildCountWithTransientState++;
		} else {
			mChildCountWithTransientState--;
		}

		final boolean newHasTransientState = hasTransientState();
		if (parent instanceof ViewGroup && oldHasTransientState != newHasTransientState) {
			try {
				((ViewGroup) parent).childHasTransientStateChanged(this, newHasTransientState);
			} catch (AbstractMethodError e) {
				Log.e(TAG, parent.getClass().getSimpleName() +
						" does not fully implement ViewParent", e);
			}
		}
	}

	@Override
	public boolean hasTransientState() {
		return mChildCountWithTransientState > 0 || super.hasTransientState();
	}

	@Override
	public void clearChildFocus(View child) {
		if (DBG) {
			System.out.println(this + " clearChildFocus()");
		}

		mFocused = null;
		if (parent != null) {
			parent.clearChildFocus(this);
		}
	}

	@Override
	public void clearFocus() {
		if (DBG) {
			System.out.println(this + " clearFocus()");
		}
		if (mFocused == null) {
			super.clearFocus();
		} else {
			View focused = mFocused;
			mFocused = null;
			focused.clearFocus();
		}
	}

	@Override
	void unFocus(View focused) {
		if (DBG) {
			System.out.println(this + " unFocus()");
		}
		if (mFocused == null) {
			super.unFocus(focused);
		} else {
			mFocused.unFocus(focused);
			mFocused = null;
		}
	}

	public View getFocusedChild() {
		return mFocused;
	}

	View getDeepestFocusedChild() {
		View v = this;
		while (v != null) {
			if (v.isFocused()) {
				return v;
			}
			v = v instanceof ViewGroup ? ((ViewGroup) v).getFocusedChild() : null;
		}
		return null;
	}

	@Override
	public boolean hasFocus() {
		return (mPrivateFlags & PFLAG_FOCUSED) != 0 || mFocused != null;
	}

	@Override
	public View findFocus() {
		if (DBG) {
			System.out.println("Find focus in " + this + ": flags="
					+ isFocused() + ", child=" + mFocused);
		}

		if (isFocused()) {
			return this;
		}

		if (mFocused != null) {
			return mFocused.findFocus();
		}
		return null;
	}

	@Override
	boolean hasFocusable(boolean allowAutoFocus, boolean dispatchExplicit) {
		if ((mViewFlags & VISIBILITY_MASK) != VISIBLE) {
			return false;
		}

		if ((allowAutoFocus || getFocusable() != FOCUSABLE_AUTO) && isFocusable()) {
			return true;
		}

		final int descendantFocusability = getDescendantFocusability();
		if (descendantFocusability != FOCUS_BLOCK_DESCENDANTS) {
			return hasFocusableChild(dispatchExplicit);
		}

		return false;
	}

	boolean hasFocusableChild(boolean dispatchExplicit) {
		final int count = mChildrenCount;
		final View[] children = mChildren;

		for (int i = 0; i < count; i++) {
			final View child = children[i];

			if ((dispatchExplicit && child.hasExplicitFocusable())
					|| (!dispatchExplicit && child.hasFocusable())) {
				return true;
			}
		}

		return false;
	}

	@Override
	public void addFocusables(ArrayList<View> views, int direction, int focusableMode) {
		final int focusableCount = views.size();

		final int descendantFocusability = getDescendantFocusability();
		final boolean blockFocusForTouchscreen = shouldBlockFocusForTouchscreen();
		final boolean focusSelf = (isFocusableInTouchMode() || !blockFocusForTouchscreen);

		if (descendantFocusability == FOCUS_BLOCK_DESCENDANTS) {
			if (focusSelf) {
				super.addFocusables(views, direction, focusableMode);
			}
			return;
		}

		if (blockFocusForTouchscreen) {
			focusableMode |= FOCUSABLES_TOUCH_MODE;
		}

		if ((descendantFocusability == FOCUS_BEFORE_DESCENDANTS) && focusSelf) {
			super.addFocusables(views, direction, focusableMode);
		}

		int count = 0;
		final View[] children = new View[mChildrenCount];
		for (int i = 0; i < mChildrenCount; ++i) {
			View child = mChildren[i];
			if ((child.mViewFlags & VISIBILITY_MASK) == VISIBLE) {
				children[count++] = child;
			}
		}
		FocusFinder.sort(children, 0, count, this, isLayoutRtl());
		for (int i = 0; i < count; ++i) {
			children[i].addFocusables(views, direction, focusableMode);
		}

		if ((descendantFocusability == FOCUS_AFTER_DESCENDANTS) && focusSelf
				&& focusableCount == views.size()) {
			super.addFocusables(views, direction, focusableMode);
		}
	}

	@Override
	public void addKeyboardNavigationClusters(Collection<View> views, int direction) {
		final int focusableCount = views.size();

		if (isKeyboardNavigationCluster()) {
			final boolean blockedFocus = getTouchscreenBlocksFocus();
			try {
				setTouchscreenBlocksFocusNoRefocus(false);
				super.addKeyboardNavigationClusters(views, direction);
			} finally {
				setTouchscreenBlocksFocusNoRefocus(blockedFocus);
			}
		} else {
			super.addKeyboardNavigationClusters(views, direction);
		}

		if (focusableCount != views.size()) {
			return;
		}

		if (getDescendantFocusability() == FOCUS_BLOCK_DESCENDANTS) {
			return;
		}

		int count = 0;
		final View[] visibleChildren = new View[mChildrenCount];
		for (int i = 0; i < mChildrenCount; ++i) {
			final View child = mChildren[i];
			if ((child.mViewFlags & VISIBILITY_MASK) == VISIBLE) {
				visibleChildren[count++] = child;
			}
		}
		FocusFinder.sort(visibleChildren, 0, count, this, isLayoutRtl());
		for (int i = 0; i < count; ++i) {
			visibleChildren[i].addKeyboardNavigationClusters(views, direction);
		}
	}

	public void setTouchscreenBlocksFocus(boolean touchscreenBlocksFocus) {
		if (touchscreenBlocksFocus) {
			mGroupFlags |= FLAG_TOUCHSCREEN_BLOCKS_FOCUS;
			if (hasFocus() && !isKeyboardNavigationCluster()) {
				final View focusedChild = getDeepestFocusedChild();
				if (!focusedChild.isFocusableInTouchMode()) {
					final View newFocus = focusSearch(FOCUS_FORWARD);
					if (newFocus != null) {
						newFocus.requestFocus();
					}
				}
			}
		} else {
			mGroupFlags &= ~FLAG_TOUCHSCREEN_BLOCKS_FOCUS;
		}
	}

	private void setTouchscreenBlocksFocusNoRefocus(boolean touchscreenBlocksFocus) {
		if (touchscreenBlocksFocus) {
			mGroupFlags |= FLAG_TOUCHSCREEN_BLOCKS_FOCUS;
		} else {
			mGroupFlags &= ~FLAG_TOUCHSCREEN_BLOCKS_FOCUS;
		}
	}

	public boolean getTouchscreenBlocksFocus() {
		return (mGroupFlags & FLAG_TOUCHSCREEN_BLOCKS_FOCUS) != 0;
	}

	boolean shouldBlockFocusForTouchscreen() {
		return getTouchscreenBlocksFocus() &&
				mContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
				&& !(isKeyboardNavigationCluster()
						&& (hasFocus() || (findKeyboardNavigationCluster() != this)));
	}

	@Override
	public void addTouchables(ArrayList<View> views) {
		super.addTouchables(views);

		final int count = mChildrenCount;
		final View[] children = mChildren;

		for (int i = 0; i < count; i++) {
			final View child = children[i];
			if ((child.mViewFlags & VISIBILITY_MASK) == VISIBLE) {
				child.addTouchables(views);
			}
		}
	}

	protected void onChildVisibilityChanged(View child, int oldVisibility, int newVisibility) {
		if (mTransition != null) {
			if (newVisibility == VISIBLE) {
				mTransition.showChild(this, child, oldVisibility);
			} else {
				mTransition.hideChild(this, child, newVisibility);
				if (mTransitioningViews != null && mTransitioningViews.contains(child)) {
					if (mVisibilityChangingChildren == null) {
						mVisibilityChangingChildren = new ArrayList<View>();
					}
					mVisibilityChangingChildren.add(child);
					addDisappearingView(child);
				}
			}
		}
	}

	@Override
	protected void dispatchVisibilityChanged(View changedView, int visibility) {
		super.dispatchVisibilityChanged(changedView, visibility);
		final int count = mChildrenCount;
		final View[] children = mChildren;
		for (int i = 0; i < count; i++) {
			children[i].dispatchVisibilityChanged(changedView, visibility);
		}
	}

	@Override
	public void dispatchWindowVisibilityChanged(int visibility) {
		super.dispatchWindowVisibilityChanged(visibility);
		final int count = mChildrenCount;
		final View[] children = mChildren;
		for (int i = 0; i < count; i++) {
			children[i].dispatchWindowVisibilityChanged(visibility);
		}
	}

	@Override
	boolean dispatchVisibilityAggregated(boolean isVisible) {
		isVisible = super.dispatchVisibilityAggregated(isVisible);
		final int count = mChildrenCount;
		final View[] children = mChildren;
		for (int i = 0; i < count; i++) {
			if (children[i].getVisibility() == VISIBLE) {
				children[i].dispatchVisibilityAggregated(isVisible);
			}
		}
		return isVisible;
	}

	@Override
	public void dispatchConfigurationChanged(Configuration newConfig) {
		super.dispatchConfigurationChanged(newConfig);
		final int count = mChildrenCount;
		final View[] children = mChildren;
		for (int i = 0; i < count; i++) {
			children[i].dispatchConfigurationChanged(newConfig);
		}
	}

	public void bringChildToFront(View child) {
		final int index = indexOfChild(child);
		if (index >= 0) {
			removeFromArray(index);
			addInArray(child, mChildrenCount);
			child.parent = this;
			requestLayout();
			invalidate();
		}
	}

	@Override
	public void dispatchSystemUiVisibilityChanged(int visible) {
		super.dispatchSystemUiVisibilityChanged(visible);

		final int count = mChildrenCount;
		final View[] children = mChildren;
		for (int i=0; i <count; i++) {
			final View child = children[i];
			child.dispatchSystemUiVisibilityChanged(visible);
		}
	}

	// AOSP's focused-event dispatch also wants the focused view laid out; the toolkit lays out after
	// the pass that added a view, so a key may come first
	@Override
	public boolean dispatchKeyEventPreIme(KeyEvent event) {
		if ((mPrivateFlags & PFLAG_FOCUSED) != 0) {
			return super.dispatchKeyEventPreIme(event);
		} else if (mFocused != null) {
			return mFocused.dispatchKeyEventPreIme(event);
		}
		return false;
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		if ((mPrivateFlags & PFLAG_FOCUSED) != 0) {
			if (super.dispatchKeyEvent(event)) {
				return true;
			}
		} else if (mFocused != null) {
			if (mFocused.dispatchKeyEvent(event)) {
				return true;
			}
		}

		return false;
	}

	private int getAndVerifyPreorderedIndex(int childrenCount, int i, boolean customOrder) {
		final int childIndex;
		if (customOrder) {
			final int childIndex1 = getChildDrawingOrder(childrenCount, i);
			if (childIndex1 >= childrenCount) {
				throw new IndexOutOfBoundsException("getChildDrawingOrder() "
						+ "returned invalid index " + childIndex1
						+ " (child count is " + childrenCount + ")");
			}
			childIndex = childIndex1;
		} else {
			childIndex = i;
		}
		return childIndex;
	}

	@Override
	protected boolean dispatchGenericPointerEvent(MotionEvent event) {
		final int childrenCount = mChildrenCount;
		if (childrenCount != 0) {
			final float x = event.getX();
			final float y = event.getY();

			final ArrayList<View> preorderedList = buildOrderedChildList();
			final boolean customOrder = preorderedList == null
					&& isChildrenDrawingOrderEnabled();
			final View[] children = mChildren;
			for (int i = childrenCount - 1; i >= 0; i--) {
				final int childIndex = getAndVerifyPreorderedIndex(childrenCount, i, customOrder);
				final View child = getAndVerifyPreorderedView(preorderedList, children, childIndex);
				if (!child.canReceivePointerEvents()
						|| !isTransformedTouchPointInView(x, y, child, null)) {
					continue;
				}

				if (dispatchTransformedGenericPointerEvent(event, child)) {
					if (preorderedList != null) preorderedList.clear();
					return true;
				}
			}
			if (preorderedList != null) preorderedList.clear();
		}

		return super.dispatchGenericPointerEvent(event);
	}

	@Override
	protected boolean dispatchGenericFocusedEvent(MotionEvent event) {
		if ((mPrivateFlags & PFLAG_FOCUSED) != 0) {
			return super.dispatchGenericFocusedEvent(event);
		} else if (mFocused != null) {
			return mFocused.dispatchGenericMotionEvent(event);
		}
		return false;
	}

	private boolean dispatchTransformedGenericPointerEvent(MotionEvent event, View child) {
		boolean handled;
		if (!child.hasIdentityMatrix()) {
			MotionEvent transformedEvent = getTransformedMotionEvent(event, child);
			handled = child.dispatchGenericMotionEvent(transformedEvent);
			transformedEvent.recycle();
		} else {
			final float offsetX = mScrollX - child.mLeft;
			final float offsetY = mScrollY - child.mTop;
			event.offsetLocation(offsetX, offsetY);
			handled = child.dispatchGenericMotionEvent(event);
			event.offsetLocation(-offsetX, -offsetY);
		}
		return handled;
	}

	private MotionEvent getTransformedMotionEvent(MotionEvent event, View child) {
		final float offsetX = mScrollX - child.mLeft;
		final float offsetY = mScrollY - child.mTop;
		final MotionEvent transformedEvent = MotionEvent.obtain(event);
		transformedEvent.offsetLocation(offsetX, offsetY);
		if (!child.hasIdentityMatrix()) {
			transformedEvent.transform(child.getInverseMatrix());
		}
		return transformedEvent;
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent ev) {
		boolean handled = false;
		if (onFilterTouchEventForSecurity(ev)) {
			final int action = ev.getAction();
			final int actionMasked = action & MotionEvent.ACTION_MASK;

			if (actionMasked == MotionEvent.ACTION_DOWN) {
				cancelAndClearTouchTargets(ev);
				resetTouchState();
			}

			final boolean intercepted;
			if (actionMasked == MotionEvent.ACTION_DOWN
					|| mFirstTouchTarget != null) {
				final boolean disallowIntercept = (mGroupFlags & FLAG_DISALLOW_INTERCEPT) != 0;
				if (!disallowIntercept) {
					intercepted = onInterceptTouchEvent(ev);
					ev.setAction(action);
				} else {
					intercepted = false;
				}
			} else {
				intercepted = true;
			}

			if (intercepted || mFirstTouchTarget != null) {
				ev.setTargetAccessibilityFocus(false);
			}

			final boolean canceled = resetCancelNextUpFlag(this)
					|| actionMasked == MotionEvent.ACTION_CANCEL;

			final boolean split = (mGroupFlags & FLAG_SPLIT_MOTION_EVENTS) != 0;
			TouchTarget newTouchTarget = null;
			boolean alreadyDispatchedToNewTouchTarget = false;
			if (!canceled && !intercepted) {
				View childWithAccessibilityFocus = null;

				if (actionMasked == MotionEvent.ACTION_DOWN
						|| (split && actionMasked == MotionEvent.ACTION_POINTER_DOWN)
						|| actionMasked == MotionEvent.ACTION_HOVER_MOVE) {
					final int actionIndex = ev.getActionIndex();
					final int idBitsToAssign = split ? 1 << ev.getPointerId(actionIndex)
							: TouchTarget.ALL_POINTER_IDS;

					removePointersFromTouchTargets(idBitsToAssign);

					final int childrenCount = mChildrenCount;
					if (newTouchTarget == null && childrenCount != 0) {
						final float x = ev.getX(actionIndex);
						final float y = ev.getY(actionIndex);

						final ArrayList<View> preorderedList = buildTouchDispatchChildList();
						final boolean customOrder = preorderedList == null
								&& isChildrenDrawingOrderEnabled();
						final View[] children = mChildren;
						for (int i = childrenCount - 1; i >= 0; i--) {
							final int childIndex = getAndVerifyPreorderedIndex(
									childrenCount, i, customOrder);
							final View child = getAndVerifyPreorderedView(
									preorderedList, children, childIndex);

							if (childWithAccessibilityFocus != null) {
								if (childWithAccessibilityFocus != child) {
									continue;
								}
								childWithAccessibilityFocus = null;
								i = childrenCount - 1;
							}

							if (!child.canReceivePointerEvents()
									|| !isTransformedTouchPointInView(x, y, child, null)) {
								ev.setTargetAccessibilityFocus(false);
								continue;
							}

							newTouchTarget = getTouchTarget(child);
							if (newTouchTarget != null) {
								newTouchTarget.pointerIdBits |= idBitsToAssign;
								break;
							}

							resetCancelNextUpFlag(child);
							if (dispatchTransformedTouchEvent(ev, false, child, idBitsToAssign)) {
								mLastTouchDownTime = ev.getDownTime();
								if (preorderedList != null) {
									for (int j = 0; j < childrenCount; j++) {
										if (children[childIndex] == mChildren[j]) {
											mLastTouchDownIndex = j;
											break;
										}
									}
								} else {
									mLastTouchDownIndex = childIndex;
								}
								mLastTouchDownX = ev.getX();
								mLastTouchDownY = ev.getY();
								newTouchTarget = addTouchTarget(child, idBitsToAssign);
								alreadyDispatchedToNewTouchTarget = true;
								break;
							}

							ev.setTargetAccessibilityFocus(false);
						}
						if (preorderedList != null) preorderedList.clear();
					}

					if (newTouchTarget == null && mFirstTouchTarget != null) {
						newTouchTarget = mFirstTouchTarget;
						while (newTouchTarget.next != null) {
							newTouchTarget = newTouchTarget.next;
						}
						newTouchTarget.pointerIdBits |= idBitsToAssign;
					}
				}
			}

			if (mFirstTouchTarget == null) {
				handled = dispatchTransformedTouchEvent(ev, canceled, null,
						TouchTarget.ALL_POINTER_IDS);
			} else {
				TouchTarget predecessor = null;
				TouchTarget target = mFirstTouchTarget;
				while (target != null) {
					final TouchTarget next = target.next;
					if (alreadyDispatchedToNewTouchTarget && target == newTouchTarget) {
						handled = true;
					} else {
						final boolean cancelChild = resetCancelNextUpFlag(target.child)
								|| intercepted;
						if (dispatchTransformedTouchEvent(ev, cancelChild,
								target.child, target.pointerIdBits)) {
							handled = true;
						}
						if (cancelChild) {
							if (predecessor == null) {
								mFirstTouchTarget = next;
							} else {
								predecessor.next = next;
							}
							target.recycle();
							target = next;
							continue;
						}
					}
					predecessor = target;
					target = next;
				}
			}

			if (canceled
					|| actionMasked == MotionEvent.ACTION_UP
					|| actionMasked == MotionEvent.ACTION_HOVER_MOVE) {
				resetTouchState();
			} else if (split && actionMasked == MotionEvent.ACTION_POINTER_UP) {
				final int actionIndex = ev.getActionIndex();
				final int idBitsToRemove = 1 << ev.getPointerId(actionIndex);
				removePointersFromTouchTargets(idBitsToRemove);
			}
		}

		return handled;
	}

	public ArrayList<View> buildTouchDispatchChildList() {
		return buildOrderedChildList();
	}

	private void resetTouchState() {
		clearTouchTargets();
		resetCancelNextUpFlag(this);
		mGroupFlags &= ~FLAG_DISALLOW_INTERCEPT;
		mNestedScrollAxes = SCROLL_AXIS_NONE;
	}

	private static boolean resetCancelNextUpFlag(View view) {
		if ((view.mPrivateFlags & PFLAG_CANCEL_NEXT_UP_EVENT) != 0) {
			view.mPrivateFlags &= ~PFLAG_CANCEL_NEXT_UP_EVENT;
			return true;
		}
		return false;
	}

	private void clearTouchTargets() {
		TouchTarget target = mFirstTouchTarget;
		if (target != null) {
			do {
				TouchTarget next = target.next;
				target.recycle();
				target = next;
			} while (target != null);
			mFirstTouchTarget = null;
		}
	}

	private void cancelAndClearTouchTargets(MotionEvent event) {
		if (mFirstTouchTarget != null) {
			boolean syntheticEvent = false;
			if (event == null) {
				final long now = SystemClock.uptimeMillis();
				event = MotionEvent.obtain(now, now,
						MotionEvent.ACTION_CANCEL, 0.0f, 0.0f, 0);
				event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
				syntheticEvent = true;
			}

			for (TouchTarget target = mFirstTouchTarget; target != null; target = target.next) {
				resetCancelNextUpFlag(target.child);
				dispatchTransformedTouchEvent(event, true, target.child, target.pointerIdBits);
			}
			clearTouchTargets();

			if (syntheticEvent) {
				event.recycle();
			}
		}
	}

	private TouchTarget getTouchTarget(View child) {
		for (TouchTarget target = mFirstTouchTarget; target != null; target = target.next) {
			if (target.child == child) {
				return target;
			}
		}
		return null;
	}

	private TouchTarget addTouchTarget(View child, int pointerIdBits) {
		final TouchTarget target = TouchTarget.obtain(child, pointerIdBits);
		target.next = mFirstTouchTarget;
		mFirstTouchTarget = target;
		return target;
	}

	private void removePointersFromTouchTargets(int pointerIdBits) {
		TouchTarget predecessor = null;
		TouchTarget target = mFirstTouchTarget;
		while (target != null) {
			final TouchTarget next = target.next;
			if ((target.pointerIdBits & pointerIdBits) != 0) {
				target.pointerIdBits &= ~pointerIdBits;
				if (target.pointerIdBits == 0) {
					if (predecessor == null) {
						mFirstTouchTarget = next;
					} else {
						predecessor.next = next;
					}
					target.recycle();
					target = next;
					continue;
				}
			}
			predecessor = target;
			target = next;
		}
	}

	private void cancelTouchTarget(View view) {
		TouchTarget predecessor = null;
		TouchTarget target = mFirstTouchTarget;
		while (target != null) {
			final TouchTarget next = target.next;
			if (target.child == view) {
				if (predecessor == null) {
					mFirstTouchTarget = next;
				} else {
					predecessor.next = next;
				}
				target.recycle();

				final long now = SystemClock.uptimeMillis();
				MotionEvent event = MotionEvent.obtain(now, now,
						MotionEvent.ACTION_CANCEL, 0.0f, 0.0f, 0);
				event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
				view.dispatchTouchEvent(event);
				event.recycle();
				return;
			}
			predecessor = target;
			target = next;
		}
	}

	private float[] getTempPoint() {
		if (mTempPoint == null) {
			mTempPoint = new float[2];
		}
		return mTempPoint;
	}

	protected boolean isTransformedTouchPointInView(float x, float y, View child,
			PointF outLocalPoint) {
		final float[] point = getTempPoint();
		point[0] = x;
		point[1] = y;
		transformPointToViewLocal(point, child);
		final boolean isInView = child.pointInView(point[0], point[1]);
		if (isInView && outLocalPoint != null) {
			outLocalPoint.set(point[0], point[1]);
		}
		return isInView;
	}

	public void transformPointToViewLocal(float[] point, View child) {
		point[0] += mScrollX - child.mLeft;
		point[1] += mScrollY - child.mTop;

		if (!child.hasIdentityMatrix()) {
			child.getInverseMatrix().mapPoints(point);
		}
	}

	private boolean dispatchTransformedTouchEvent(MotionEvent event, boolean cancel,
			View child, int desiredPointerIdBits) {
		final boolean handled;

		final int oldAction = event.getAction();
		if (cancel || oldAction == MotionEvent.ACTION_CANCEL) {
			event.setAction(MotionEvent.ACTION_CANCEL);
			if (child == null) {
				handled = super.dispatchTouchEvent(event);
			} else {
				handled = child.dispatchTouchEvent(event);
			}
			event.setAction(oldAction);
			return handled;
		}

		final int oldPointerIdBits = event.getPointerIdBits();
		final int newPointerIdBits = oldPointerIdBits & desiredPointerIdBits;

		if (newPointerIdBits == 0) {
			return false;
		}

		final MotionEvent transformedEvent;
		if (newPointerIdBits == oldPointerIdBits) {
			if (child == null || child.hasIdentityMatrix()) {
				if (child == null) {
					handled = super.dispatchTouchEvent(event);
				} else {
					final float offsetX = mScrollX - child.mLeft;
					final float offsetY = mScrollY - child.mTop;
					event.offsetLocation(offsetX, offsetY);

					handled = child.dispatchTouchEvent(event);

					event.offsetLocation(-offsetX, -offsetY);
				}
				return handled;
			}
			transformedEvent = MotionEvent.obtain(event);
		} else {
			transformedEvent = event.split(newPointerIdBits);
		}

		if (child == null) {
			handled = super.dispatchTouchEvent(transformedEvent);
		} else {
			final float offsetX = mScrollX - child.mLeft;
			final float offsetY = mScrollY - child.mTop;
			transformedEvent.offsetLocation(offsetX, offsetY);
			if (! child.hasIdentityMatrix()) {
				transformedEvent.transform(child.getInverseMatrix());
			}

			handled = child.dispatchTouchEvent(transformedEvent);
		}

		transformedEvent.recycle();
		return handled;
	}

	public void setMotionEventSplittingEnabled(boolean split) {
		if (split) {
			mGroupFlags |= FLAG_SPLIT_MOTION_EVENTS;
		} else {
			mGroupFlags &= ~FLAG_SPLIT_MOTION_EVENTS;
		}
	}

	public boolean isMotionEventSplittingEnabled() {
		return (mGroupFlags & FLAG_SPLIT_MOTION_EVENTS) == FLAG_SPLIT_MOTION_EVENTS;
	}

	public boolean isTransitionGroup() {
		if ((mGroupFlags & FLAG_IS_TRANSITION_GROUP_SET) != 0) {
			return ((mGroupFlags & FLAG_IS_TRANSITION_GROUP) != 0);
		} else {
			final ViewOutlineProvider outlineProvider = getOutlineProvider();
			return getBackground() != null || getTransitionName() != null ||
					(outlineProvider != null && outlineProvider != ViewOutlineProvider.BACKGROUND);
		}
	}

	public void setTransitionGroup(boolean isTransitionGroup) {
		mGroupFlags |= FLAG_IS_TRANSITION_GROUP_SET;
		if (isTransitionGroup) {
			mGroupFlags |= FLAG_IS_TRANSITION_GROUP;
		} else {
			mGroupFlags &= ~FLAG_IS_TRANSITION_GROUP;
		}
	}

	@Override
	public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
		if (disallowIntercept == ((mGroupFlags & FLAG_DISALLOW_INTERCEPT) != 0)) {
			return;
		}

		if (disallowIntercept) {
			mGroupFlags |= FLAG_DISALLOW_INTERCEPT;
		} else {
			mGroupFlags &= ~FLAG_DISALLOW_INTERCEPT;
		}

		if (parent != null) {
			parent.requestDisallowInterceptTouchEvent(disallowIntercept);
		}
	}

	public boolean onInterceptTouchEvent(MotionEvent ev) {
		return false;
	}

	@Override
	public boolean requestFocus(int direction, Rect previouslyFocusedRect) {
		if (DBG) {
			System.out.println(this + " ViewGroup.requestFocus direction="
					+ direction);
		}
		int descendantFocusability = getDescendantFocusability();

		boolean result;
		switch (descendantFocusability) {
			case FOCUS_BLOCK_DESCENDANTS:
				result = super.requestFocus(direction, previouslyFocusedRect);
				break;
			case FOCUS_BEFORE_DESCENDANTS: {
				final boolean took = super.requestFocus(direction, previouslyFocusedRect);
				result = took ? took : onRequestFocusInDescendants(direction,
						previouslyFocusedRect);
				break;
			}
			case FOCUS_AFTER_DESCENDANTS: {
				final boolean took = onRequestFocusInDescendants(direction, previouslyFocusedRect);
				result = took ? took : super.requestFocus(direction, previouslyFocusedRect);
				break;
			}
			default:
				throw new IllegalStateException("descendant focusability must be "
						+ "one of FOCUS_BEFORE_DESCENDANTS, FOCUS_AFTER_DESCENDANTS, FOCUS_BLOCK_DESCENDANTS "
						+ "but is " + descendantFocusability);
		}
		if (result && !isLayoutValid() && ((mPrivateFlags & PFLAG_WANTS_FOCUS) == 0)) {
			mPrivateFlags |= PFLAG_WANTS_FOCUS;
		}
		return result;
	}

	protected boolean onRequestFocusInDescendants(int direction,
			Rect previouslyFocusedRect) {
		int index;
		int increment;
		int end;
		int count = mChildrenCount;
		if ((direction & FOCUS_FORWARD) != 0) {
			index = 0;
			increment = 1;
			end = count;
		} else {
			index = count - 1;
			increment = -1;
			end = -1;
		}
		final View[] children = mChildren;
		for (int i = index; i != end; i += increment) {
			View child = children[i];
			if ((child.mViewFlags & VISIBILITY_MASK) == VISIBLE) {
				if (child.requestFocus(direction, previouslyFocusedRect)) {
					return true;
				}
			}
		}
		return false;
	}

	@Override
	public boolean restoreDefaultFocus() {
		if (mDefaultFocus != null
				&& getDescendantFocusability() != FOCUS_BLOCK_DESCENDANTS
				&& (mDefaultFocus.mViewFlags & VISIBILITY_MASK) == VISIBLE
				&& mDefaultFocus.restoreDefaultFocus()) {
			return true;
		}
		return super.restoreDefaultFocus();
	}

	private static View getAndVerifyPreorderedView(ArrayList<View> preorderedList, View[] children,
			int childIndex) {
		final View child;
		if (preorderedList != null) {
			child = preorderedList.get(childIndex);
			if (child == null) {
				throw new RuntimeException("Invalid preorderedList contained null child at index "
						+ childIndex);
			}
		} else {
			child = children[childIndex];
		}
		return child;
	}

	@Override
	public CharSequence getAccessibilityClassName() {
		return ViewGroup.class.getName();
	}

	@Override
	protected void internalSetPadding(int left, int top, int right, int bottom) {
		super.internalSetPadding(left, top, right, bottom);

		if ((paddingLeft | paddingTop | paddingRight | paddingBottom) != 0) {
			mGroupFlags |= FLAG_PADDING_NOT_NULL;
		} else {
			mGroupFlags &= ~FLAG_PADDING_NOT_NULL;
		}
	}

	boolean isLayoutModeOptical() {
		return mLayoutMode == LAYOUT_MODE_OPTICAL_BOUNDS;
	}

	@Override
	Insets computeOpticalInsets() {
		if (isLayoutModeOptical()) {
			int left = 0;
			int top = 0;
			int right = 0;
			int bottom = 0;
			for (int i = 0; i < mChildrenCount; i++) {
				View child = getChildAt(i);
				if (child.getVisibility() == VISIBLE) {
					Insets insets = child.getOpticalInsets();
					left =   Math.max(left,   insets.left);
					top =    Math.max(top,    insets.top);
					right =  Math.max(right,  insets.right);
					bottom = Math.max(bottom, insets.bottom);
				}
			}
			return Insets.of(left, top, right, bottom);
		} else {
			return Insets.NONE;
		}
	}

	private static void fillRect(Canvas canvas, Paint paint, int x1, int y1, int x2, int y2) {
		if (x1 != x2 && y1 != y2) {
			if (x1 > x2) {
				int tmp = x1; x1 = x2; x2 = tmp;
			}
			if (y1 > y2) {
				int tmp = y1; y1 = y2; y2 = tmp;
			}
			canvas.drawRect(x1, y1, x2, y2, paint);
		}
	}

	private static int sign(int x) {
		return (x >= 0) ? 1 : -1;
	}

	private static void drawCorner(Canvas c, Paint paint, int x1, int y1, int dx, int dy, int lw) {
		fillRect(c, paint, x1, y1, x1 + dx, y1 + lw * sign(dy));
		fillRect(c, paint, x1, y1, x1 + lw * sign(dx), y1 + dy);
	}

	private static void drawRectCorners(Canvas canvas, int x1, int y1, int x2, int y2, Paint paint,
			int lineLength, int lineWidth) {
		drawCorner(canvas, paint, x1, y1, lineLength, lineLength, lineWidth);
		drawCorner(canvas, paint, x1, y2, lineLength, -lineLength, lineWidth);
		drawCorner(canvas, paint, x2, y1, -lineLength, lineLength, lineWidth);
		drawCorner(canvas, paint, x2, y2, -lineLength, -lineLength, lineWidth);
	}

	private static void fillDifference(Canvas canvas,
			int x2, int y2, int x3, int y3,
			int dx1, int dy1, int dx2, int dy2, Paint paint) {
		int x1 = x2 - dx1;
		int y1 = y2 - dy1;

		int x4 = x3 + dx2;
		int y4 = y3 + dy2;

		fillRect(canvas, paint, x1, y1, x4, y2);
		fillRect(canvas, paint, x1, y2, x2, y3);
		fillRect(canvas, paint, x3, y2, x4, y3);
		fillRect(canvas, paint, x1, y3, x4, y4);
	}

	protected void onDebugDrawMargins(Canvas canvas, Paint paint) {
		for (int i = 0; i < getChildCount(); i++) {
			View c = getChildAt(i);
			c.getLayoutParams().onDebugDraw(c, canvas, paint);
		}
	}

	protected void onDebugDraw(Canvas canvas) {
		Paint paint = getDebugPaint();

		{
			paint.setColor(Color.RED);
			paint.setStyle(Paint.Style.STROKE);

			for (int i = 0; i < getChildCount(); i++) {
				View c = getChildAt(i);
				if (c.getVisibility() != View.GONE) {
					Insets insets = c.getOpticalInsets();

					drawRect(canvas, paint,
							c.getLeft() + insets.left,
							c.getTop() + insets.top,
							c.getRight() - insets.right - 1,
							c.getBottom() - insets.bottom - 1);
				}
			}
		}

		{
			paint.setColor(Color.argb(63, 255, 0, 255));
			paint.setStyle(Paint.Style.FILL);

			onDebugDrawMargins(canvas, paint);
		}

		{
			paint.setColor(DEBUG_CORNERS_COLOR);
			paint.setStyle(Paint.Style.FILL);

			int lineLength = dipsToPixels(DEBUG_CORNERS_SIZE_DIP);
			int lineWidth = dipsToPixels(1);
			for (int i = 0; i < getChildCount(); i++) {
				View c = getChildAt(i);
				if (c.getVisibility() != View.GONE) {
					drawRectCorners(canvas, c.getLeft(), c.getTop(), c.getRight(), c.getBottom(),
							paint, lineLength, lineWidth);
				}
			}
		}
	}

	protected int getChildDrawingOrder(int childCount, int drawingPosition) {
		return drawingPosition;
	}

	public final int getChildDrawingOrder(int drawingPosition) {
		return getChildDrawingOrder(getChildCount(), drawingPosition);
	}

	private boolean hasChildWithZ() {
		for (int i = 0; i < mChildrenCount; i++) {
			if (mChildren[i].getZ() != 0) return true;
		}
		return false;
	}

	ArrayList<View> buildOrderedChildList() {
		final int childrenCount = mChildrenCount;
		if (childrenCount <= 1 || !hasChildWithZ()) return null;

		if (mPreSortedChildren == null) {
			mPreSortedChildren = new ArrayList<>(childrenCount);
		} else {
			mPreSortedChildren.clear();
			mPreSortedChildren.ensureCapacity(childrenCount);
		}

		final boolean customOrder = isChildrenDrawingOrderEnabled();
		for (int i = 0; i < childrenCount; i++) {
			final int childIndex = getAndVerifyPreorderedIndex(childrenCount, i, customOrder);
			final View nextChild = mChildren[childIndex];
			final float currentZ = nextChild.getZ();

			int insertIndex = i;
			while (insertIndex > 0 && mPreSortedChildren.get(insertIndex - 1).getZ() > currentZ) {
				insertIndex--;
			}
			mPreSortedChildren.add(insertIndex, nextChild);
		}
		return mPreSortedChildren;
	}

	public boolean getClipChildren() {
		return ((mGroupFlags & FLAG_CLIP_CHILDREN) != 0);
	}

	public void setClipChildren(boolean clipChildren) {
		boolean previousValue = (mGroupFlags & FLAG_CLIP_CHILDREN) == FLAG_CLIP_CHILDREN;
		if (clipChildren != previousValue) {
			setBooleanFlag(FLAG_CLIP_CHILDREN, clipChildren);
			invalidate(true);
		}
	}

	public void setClipToPadding(boolean clipToPadding) {
		if (hasBooleanFlag(FLAG_CLIP_TO_PADDING) != clipToPadding) {
			setBooleanFlag(FLAG_CLIP_TO_PADDING, clipToPadding);
			invalidate(true);
		}
	}

	public boolean getClipToPadding() {
		return hasBooleanFlag(FLAG_CLIP_TO_PADDING);
	}

	@Override
	public void dispatchSetSelected(boolean selected) {
		final View[] children = mChildren;
		final int count = mChildrenCount;
		for (int i = 0; i < count; i++) {
			children[i].setSelected(selected);
		}
	}

	@Override
	public void dispatchSetActivated(boolean activated) {
		final View[] children = mChildren;
		final int count = mChildrenCount;
		for (int i = 0; i < count; i++) {
			children[i].setActivated(activated);
		}
	}

	@Override
	protected void dispatchSetPressed(boolean pressed) {
		final View[] children = mChildren;
		final int count = mChildrenCount;
		for (int i = 0; i < count; i++) {
			final View child = children[i];

			if (!pressed || (!child.isClickable() && !child.isLongClickable())) {
				child.setPressed(pressed);
			}
		}
	}

	@Override
	public void dispatchDrawableHotspotChanged(float x, float y) {
		final int count = mChildrenCount;
		if (count == 0) {
			return;
		}

		final View[] children = mChildren;
		for (int i = 0; i < count; i++) {
			final View child = children[i];

			final boolean nonActionable = !child.isClickable() && !child.isLongClickable();
			final boolean duplicatesState = (child.mViewFlags & DUPLICATE_PARENT_STATE) != 0;
			if (nonActionable || duplicatesState) {
				final float[] point = getTempPoint();
				point[0] = x;
				point[1] = y;
				transformPointToViewLocal(point, child);
				child.drawableHotspotChanged(point[0], point[1]);
			}
		}
	}

	@Override
	protected <T extends View> T findViewTraversal(int id) {
		if (id == this.id) {
			return (T) this;
		}

		final View[] where = mChildren;
		final int len = mChildrenCount;

		for (int i = 0; i < len; i++) {
			View v = where[i];

			if ((v.mPrivateFlags & PFLAG_IS_ROOT_NAMESPACE) == 0) {
				v = v.findViewById(id);

				if (v != null) {
					return (T) v;
				}
			}
		}

		return null;
	}

	@Override
	protected <T extends View> T findViewWithTagTraversal(Object tag) {
		if (tag != null && tag.equals(mTag)) {
			return (T) this;
		}

		final View[] where = mChildren;
		final int len = mChildrenCount;

		for (int i = 0; i < len; i++) {
			View v = where[i];

			if ((v.mPrivateFlags & PFLAG_IS_ROOT_NAMESPACE) == 0) {
				v = v.findViewWithTag(tag);

				if (v != null) {
					return (T) v;
				}
			}
		}

		return null;
	}

	@Override
	protected <T extends View> T findViewByPredicateTraversal(Predicate<View> predicate,
			View childToSkip) {
		if (predicate.test(this)) {
			return (T) this;
		}

		final View[] where = mChildren;
		final int len = mChildrenCount;

		for (int i = 0; i < len; i++) {
			View v = where[i];

			if (v != childToSkip && (v.mPrivateFlags & PFLAG_IS_ROOT_NAMESPACE) == 0) {
				v = v.findViewByPredicate(predicate);

				if (v != null) {
					return (T) v;
				}
			}
		}

		return null;
	}

	public void addView(View child) {
		addView(child, -1);
	}

	public void addView(View child, int index) {
		if (child == null) {
			throw new IllegalArgumentException("Cannot add a null child view to a ViewGroup");
		}
		LayoutParams params = child.getLayoutParams();
		if (params == null) {
			params = generateDefaultLayoutParams();
			if (params == null) {
				throw new IllegalArgumentException("generateDefaultLayoutParams() cannot return null");
			}
		}
		addView(child, index, params);
	}

	public void addView(View child, int width, int height) {
		final LayoutParams params = generateDefaultLayoutParams();
		params.width = width;
		params.height = height;
		addView(child, -1, params);
	}

	@Override
	public void addView(View child, LayoutParams params) {
		addView(child, -1, params);
	}

	public void addView(View child, int index, LayoutParams params) {
		if (DBG) {
			System.out.println(this + " addView");
		}

		if (child == null) {
			throw new IllegalArgumentException("Cannot add a null child view to a ViewGroup");
		}

		requestLayout();
		invalidate(true);
		addViewInternal(child, index, params, false);
	}

	@Override
	public void updateViewLayout(View view, ViewGroup.LayoutParams params) {
		if (!checkLayoutParams(params)) {
			throw new IllegalArgumentException("Invalid LayoutParams supplied to " + this);
		}
		if (view.parent != this) {
			throw new IllegalArgumentException("Given view not a child of " + this);
		}
		view.setLayoutParams(params);
	}

	protected boolean checkLayoutParams(ViewGroup.LayoutParams p) {
		return  p != null;
	}

	public interface OnHierarchyChangeListener {
		void onChildViewAdded(View parent, View child);

		void onChildViewRemoved(View parent, View child);
	}

	public void setOnHierarchyChangeListener(OnHierarchyChangeListener listener) {
		mOnHierarchyChangeListener = listener;
	}

	void dispatchViewAdded(View child) {
		onViewAdded(child);
		if (mOnHierarchyChangeListener != null) {
			mOnHierarchyChangeListener.onChildViewAdded(this, child);
		}
	}

	public void onViewAdded(View child) {
	}

	void dispatchViewRemoved(View child) {
		onViewRemoved(child);
		if (mOnHierarchyChangeListener != null) {
			mOnHierarchyChangeListener.onChildViewRemoved(this, child);
		}
	}

	public void onViewRemoved(View child) {
	}

	private void clearCachedLayoutMode() {
		if (!hasBooleanFlag(FLAG_LAYOUT_MODE_WAS_EXPLICITLY_SET)) {
		   mLayoutMode = LAYOUT_MODE_UNDEFINED;
		}
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		clearCachedLayoutMode();
	}

	@Override
	protected void onDetachedFromWindow() {
		super.onDetachedFromWindow();
		clearCachedLayoutMode();
	}

	protected boolean addViewInLayout(View child, int index, LayoutParams params) {
		return addViewInLayout(child, index, params, false);
	}

	protected boolean addViewInLayout(View child, int index, LayoutParams params,
			boolean preventRequestLayout) {
		if (child == null) {
			throw new IllegalArgumentException("Cannot add a null child view to a ViewGroup");
		}
		child.parent = null;
		addViewInternal(child, index, params, preventRequestLayout);
		child.mPrivateFlags = (child.mPrivateFlags & ~PFLAG_DIRTY_MASK) | PFLAG_DRAWN;
		return true;
	}

	protected void cleanupLayoutState(View child) {
		child.mPrivateFlags &= ~View.PFLAG_FORCE_LAYOUT;
	}

	protected void addViewInternal(View child, int index, LayoutParams params,
			boolean preventRequestLayout) {
		if (mTransition != null) {
			mTransition.cancel(LayoutTransition.DISAPPEARING);
		}

		if (child.getParent() != null) {
			throw new IllegalStateException("The specified child already has a parent. " +
					"You must call removeView() on the child's parent first.");
		}

		if (mTransition != null) {
			mTransition.addChild(this, child);
		}

		if (!checkLayoutParams(params)) {
			params = generateLayoutParams(params);
		}

		if (preventRequestLayout) {
			child.layout_params = params;
		} else {
			child.setLayoutParams(params);
		}

		if (index < 0) {
			index = mChildrenCount;
		}

		addInArray(child, index);
		child.sendLayoutParams();

		if (preventRequestLayout) {
			child.assignParent(this);
		} else {
			child.parent = this;
		}
		if (child.hasUnhandledKeyListener()) {
			incrementChildUnhandledKeyListeners();
		}

		final boolean childHasFocus = child.hasFocus();
		if (childHasFocus) {
			requestChildFocus(child, child.findFocus());
		}

		if (mAttachInfo != null && (mGroupFlags & FLAG_PREVENT_DISPATCH_ATTACHED_TO_WINDOW) == 0) {
			child.dispatchAttachedToWindow();
		}

		if (child.isLayoutDirectionInherited()) {
			child.resetRtlProperties();
		}

		dispatchViewAdded(child);

		if ((child.mViewFlags & DUPLICATE_PARENT_STATE) == DUPLICATE_PARENT_STATE) {
			mGroupFlags |= FLAG_NOTIFY_CHILDREN_ON_DRAWABLE_STATE_CHANGE;
		}

		if (child.hasTransientState()) {
			childHasTransientStateChanged(child, true);
		}

		if (child.hasDefaultFocus()) {
			setDefaultFocus(child);
		}
	}

	private void addInArray(View child, int index) {
		View[] children = mChildren;
		final int count = mChildrenCount;
		final int size = children.length;
		if (index == count) {
			if (size == count) {
				mChildren = new View[size + ARRAY_CAPACITY_INCREMENT];
				System.arraycopy(children, 0, mChildren, 0, size);
				children = mChildren;
			}
			children[mChildrenCount++] = child;
			this.children.add(child);
			native_addView(widget, child.widget, index, child.layout_params);
		} else if (index < count) {
			if (size == count) {
				mChildren = new View[size + ARRAY_CAPACITY_INCREMENT];
				System.arraycopy(children, 0, mChildren, 0, index);
				System.arraycopy(children, index, mChildren, index + 1, count - index);
				children = mChildren;
			} else {
				System.arraycopy(children, index, children, index + 1, count - index);
			}
			children[index] = child;
			mChildrenCount++;
			this.children.add(index, child);
			native_addView(widget, child.widget, index, child.layout_params);
			if (mLastTouchDownIndex >= index) {
				mLastTouchDownIndex++;
			}
		} else {
			throw new IndexOutOfBoundsException("index=" + index + " count=" + count);
		}
	}

	private void removeFromArray(int index) {
		final View[] children = mChildren;
		if (index >= 0 && index < mChildrenCount) {
			native_removeView(widget, children[index].widget);
		}
		if (!(mTransitioningViews != null && mTransitioningViews.contains(children[index]))) {
			children[index].parent = null;
		}
		final int count = mChildrenCount;
		if (index == count - 1) {
			children[--mChildrenCount] = null;
		} else if (index >= 0 && index < count) {
			System.arraycopy(children, index + 1, children, index, count - index - 1);
			children[--mChildrenCount] = null;
		} else {
			throw new IndexOutOfBoundsException();
		}
		this.children.remove(index);
		if (mLastTouchDownIndex == index) {
			mLastTouchDownTime = 0;
			mLastTouchDownIndex = -1;
		} else if (mLastTouchDownIndex > index) {
			mLastTouchDownIndex--;
		}
	}

	@Override
	public void removeView(View view) {
		if (indexOfChild(view) >= 0) {
			removeViewInternal(view);
			requestLayout();
			invalidate(true);
		}
	}

	public void removeViewInLayout(View view) {
		removeViewInternal(view);
	}

	public void removeViewAt(int index) {
		removeViewInternal(index, getChildAt(index));
		requestLayout();
		invalidate(true);
	}

	protected void removeViewInternal(View view) {
		final int index = indexOfChild(view);
		if (index >= 0) {
			removeViewInternal(index, view);
		}
	}

	private void removeViewInternal(int index, View view) {
		if (mTransition != null) {
			mTransition.removeChild(this, view);
		}

		boolean clearChildFocus = false;
		if (view == mFocused) {
			view.unFocus(null);
			clearChildFocus = true;
		}
		if (view == mFocusedInCluster) {
			clearFocusedInCluster(view);
		}

		cancelTouchTarget(view);

		if (view.mAttachInfo != null) {
		   view.dispatchDetachedFromWindow();
		}

		if (view.hasTransientState()) {
			childHasTransientStateChanged(view, false);
		}

		removeFromArray(index);

		if (view.hasUnhandledKeyListener()) {
			decrementChildUnhandledKeyListeners();
		}

		if (view == mDefaultFocus) {
			clearDefaultFocus(view);
		}
		if (clearChildFocus) {
			clearChildFocus(view);
			if (!rootViewRequestFocus()) {
				notifyGlobalFocusCleared(this);
			}
		}

		dispatchViewRemoved(view);
	}

	public void setLayoutTransition(LayoutTransition transition) {
		if (mTransition != null) {
			LayoutTransition previousTransition = mTransition;
			previousTransition.cancel();
			previousTransition.removeTransitionListener(mLayoutTransitionListener);
		}
		mTransition = transition;
		if (mTransition != null) {
			mTransition.addTransitionListener(mLayoutTransitionListener);
		}
	}

	public LayoutTransition getLayoutTransition() {
		return mTransition;
	}

	public void removeAllViews() {
		removeAllViewsInLayout();
		requestLayout();
		invalidate(true);
	}

	public void removeAllViewsInLayout() {
		final int count = mChildrenCount;
		if (count <= 0) {
			return;
		}

		final View[] children = mChildren;
		mChildrenCount = 0;
		this.children.clear();

		final View focused = mFocused;
		final boolean detach = mAttachInfo != null;
		boolean clearChildFocus = false;

		for (int i = count - 1; i >= 0; i--) {
			final View view = children[i];

			if (mTransition != null) {
				mTransition.removeChild(this, view);
			}

			if (view == focused) {
				view.unFocus(null);
				clearChildFocus = true;
			}

			cancelTouchTarget(view);

			if (detach) {
			   view.dispatchDetachedFromWindow();
			}

			if (view.hasTransientState()) {
				childHasTransientStateChanged(view, false);
			}

			dispatchViewRemoved(view);

			view.parent = null;
			native_removeView(widget, view.widget);
			children[i] = null;
		}

		if (mDefaultFocus != null) {
			clearDefaultFocus(mDefaultFocus);
		}
		if (mFocusedInCluster != null) {
			clearFocusedInCluster(mFocusedInCluster);
		}
		if (clearChildFocus) {
			clearChildFocus(focused);
			if (!rootViewRequestFocus()) {
				notifyGlobalFocusCleared(focused);
			}
		}
	}

	protected void removeDetachedView(View child, boolean animate) {
		if (mTransition != null) {
			mTransition.removeChild(this, child);
		}

		if (child == mFocused) {
			child.clearFocus();
		}
		if (child == mDefaultFocus) {
			clearDefaultFocus(child);
		}
		if (child == mFocusedInCluster) {
			clearFocusedInCluster(child);
		}

		cancelTouchTarget(child);

		if (child.mAttachInfo != null) {
			child.dispatchDetachedFromWindow();
		}

		if (child.hasTransientState()) {
			childHasTransientStateChanged(child, false);
		}

		dispatchViewRemoved(child);
	}

	protected void attachViewToParent(View child, int index, LayoutParams params) {
		child.layout_params = params;

		if (index < 0) {
			index = mChildrenCount;
		}

		addInArray(child, index);

		child.parent = this;
		child.mPrivateFlags = (child.mPrivateFlags & ~PFLAG_DIRTY_MASK
						& ~PFLAG_DRAWING_CACHE_VALID)
				| PFLAG_DRAWN | PFLAG_INVALIDATED;
		this.mPrivateFlags |= PFLAG_INVALIDATED;

		if (child.hasFocus()) {
			requestChildFocus(child, child.findFocus());
		}
		if (mAttachInfo != null && child.mAttachInfo == null) {
			child.dispatchAttachedToWindow();
		}
		dispatchVisibilityAggregated(isAttachedToWindow() && getWindowVisibility() == VISIBLE
				&& isShown());
	}

	protected void detachViewFromParent(View child) {
		removeFromArray(indexOfChild(child));
	}

	protected void detachViewFromParent(int index) {
		removeFromArray(index);
	}

	public final void offsetDescendantRectToMyCoords(View descendant, Rect rect) {
		offsetRectBetweenParentAndChild(descendant, rect, true, false);
	}

	public final void offsetRectIntoDescendantCoords(View descendant, Rect rect) {
		offsetRectBetweenParentAndChild(descendant, rect, false, false);
	}

	void offsetRectBetweenParentAndChild(View descendant, Rect rect,
			boolean offsetFromChildToParent, boolean clipToBounds) {
		if (descendant == this) {
			return;
		}

		ViewParent theParent = descendant.parent;

		while ((theParent != null)
				&& (theParent instanceof View)
				&& (theParent != this)) {
			if (offsetFromChildToParent) {
				rect.offset(descendant.mLeft - descendant.mScrollX,
						descendant.mTop - descendant.mScrollY);
				if (clipToBounds) {
					View p = (View) theParent;
					boolean intersected = rect.intersect(0, 0, p.mRight - p.mLeft,
							p.mBottom - p.mTop);
					if (!intersected) {
						rect.setEmpty();
					}
				}
			} else {
				if (clipToBounds) {
					View p = (View) theParent;
					boolean intersected = rect.intersect(0, 0, p.mRight - p.mLeft,
							p.mBottom - p.mTop);
					if (!intersected) {
						rect.setEmpty();
					}
				}
				rect.offset(descendant.mScrollX - descendant.mLeft,
						descendant.mScrollY - descendant.mTop);
			}

			descendant = (View) theParent;
			theParent = descendant.parent;
		}

		if (theParent == this) {
			if (offsetFromChildToParent) {
				rect.offset(descendant.mLeft - descendant.mScrollX,
						descendant.mTop - descendant.mScrollY);
			} else {
				rect.offset(descendant.mScrollX - descendant.mLeft,
						descendant.mScrollY - descendant.mTop);
			}
		} else {
			throw new IllegalArgumentException("parameter must be a descendant of this view");
		}
	}

	public void offsetChildrenTopAndBottom(int offset) {
		final int count = mChildrenCount;
		final View[] children = mChildren;
		boolean invalidate = false;

		for (int i = 0; i < count; i++) {
			final View v = children[i];
			v.mTop += offset;
			v.mBottom += offset;
			v.native_layout(v.widget, v.mLeft, v.mTop, v.mRight, v.mBottom, false);
			invalidate = true;
		}

		if (invalidate) {
			invalidateViewProperty(false, false);
		}
	}

	public boolean getChildVisibleRect(View child, Rect r, android.graphics.Point offset) {
		return getChildVisibleRect(child, r, offset, false);
	}

	public boolean getChildVisibleRect(
			View child, Rect r, android.graphics.Point offset, boolean forceParentCheck) {
		final RectF rect = mAttachInfo != null ? mAttachInfo.mTmpTransformRect : new RectF();
		rect.set(r);

		if (!child.hasIdentityMatrix()) {
			child.getMatrix().mapRect(rect);
		}

		final int dx = child.mLeft - mScrollX;
		final int dy = child.mTop - mScrollY;

		rect.offset(dx, dy);

		if (offset != null) {
			if (!child.hasIdentityMatrix()) {
				float[] position = mAttachInfo != null ? mAttachInfo.mTmpTransformLocation
						: new float[2];
				position[0] = offset.x;
				position[1] = offset.y;
				child.getMatrix().mapPoints(position);
				offset.x = Math.round(position[0]);
				offset.y = Math.round(position[1]);
			}
			offset.x += dx;
			offset.y += dy;
		}

		final int width = mRight - mLeft;
		final int height = mBottom - mTop;

		boolean rectIsVisible = true;
		if (parent == null ||
				(parent instanceof ViewGroup && ((ViewGroup) parent).getClipChildren())) {
			rectIsVisible = rect.intersect(0, 0, width, height);
		}

		if ((forceParentCheck || rectIsVisible)
				&& (mGroupFlags & CLIP_TO_PADDING_MASK) == CLIP_TO_PADDING_MASK) {
			rectIsVisible = rect.intersect(paddingLeft, paddingTop,
					width - paddingRight, height - paddingBottom);
		}

		if ((forceParentCheck || rectIsVisible) && mClipBounds != null) {
			rectIsVisible = rect.intersect(mClipBounds.left, mClipBounds.top, mClipBounds.right,
					mClipBounds.bottom);
		}
		r.set((int) Math.floor(rect.left), (int) Math.floor(rect.top),
				(int) Math.ceil(rect.right), (int) Math.ceil(rect.bottom));
		if (!(parent instanceof ViewGroup)) {
			r.offset(mLeft, mTop);
			if (offset != null) {
				offset.x += mLeft;
				offset.y += mTop;
			}
		}

		if ((forceParentCheck || rectIsVisible) && parent != null) {
			if (parent instanceof ViewGroup) {
				rectIsVisible = ((ViewGroup) parent)
						.getChildVisibleRect(this, r, offset, forceParentCheck);
			}
		}
		return rectIsVisible;
	}

	@Override
	public final void layout(int l, int t, int r, int b) {
		if (!mSuppressLayout && (mTransition == null || !mTransition.isChangingLayout())) {
			if (mTransition != null) {
				mTransition.layoutChange(this);
			}
			super.layout(l, t, r, b);
		} else {
			mLayoutCalledWhileSuppressed = true;
		}
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {}

	public void scheduleLayoutAnimation() {
		mGroupFlags |= FLAG_RUN_ANIMATION;
	}

	@Deprecated
	public void setAnimationCacheEnabled(boolean enabled) {
		setBooleanFlag(FLAG_ANIMATION_CACHE, enabled);
	}

	@Deprecated
	public void setAlwaysDrawnWithCacheEnabled(boolean always) {
		setBooleanFlag(FLAG_ALWAYS_DRAWN_WITH_CACHE, always);
	}

	protected boolean isChildrenDrawingOrderEnabled() {
		return (mGroupFlags & FLAG_USE_CHILD_DRAWING_ORDER) == FLAG_USE_CHILD_DRAWING_ORDER;
	}

	protected void setChildrenDrawingOrderEnabled(boolean enabled) {
		setBooleanFlag(FLAG_USE_CHILD_DRAWING_ORDER, enabled);
	}

	private boolean hasBooleanFlag(int flag) {
		return (mGroupFlags & flag) == flag;
	}

	private void setBooleanFlag(int flag, boolean value) {
		if (value) {
			mGroupFlags |= flag;
		} else {
			mGroupFlags &= ~flag;
		}
	}

	public int getPersistentDrawingCache() {
		return mPersistentDrawingCache;
	}

	@Deprecated
	public void setPersistentDrawingCache(int drawingCacheToKeep) {
		mPersistentDrawingCache = drawingCacheToKeep & PERSISTENT_ALL_CACHES;
	}

	private void setLayoutMode(int layoutMode, boolean explicitly) {
		mLayoutMode = layoutMode;
		setBooleanFlag(FLAG_LAYOUT_MODE_WAS_EXPLICITLY_SET, explicitly);
	}

	@Override
	void invalidateInheritedLayoutMode(int layoutModeOfRoot) {
		if (mLayoutMode == LAYOUT_MODE_UNDEFINED ||
			mLayoutMode == layoutModeOfRoot ||
			hasBooleanFlag(FLAG_LAYOUT_MODE_WAS_EXPLICITLY_SET)) {
			return;
		}
		setLayoutMode(LAYOUT_MODE_UNDEFINED, false);

		for (int i = 0, N = getChildCount(); i < N; i++) {
			getChildAt(i).invalidateInheritedLayoutMode(layoutModeOfRoot);
		}
	}

	public void setLayoutMode(int layoutMode) {
		if (mLayoutMode != layoutMode) {
			invalidateInheritedLayoutMode(layoutMode);
			setLayoutMode(layoutMode, layoutMode != LAYOUT_MODE_UNDEFINED);
			requestLayout();
		}
	}

	public LayoutParams generateLayoutParams(AttributeSet attrs) {
		return new LayoutParams(getContext(), attrs);
	}

	protected LayoutParams generateLayoutParams(ViewGroup.LayoutParams p) {
		return p;
	}

	protected LayoutParams generateDefaultLayoutParams() {
		return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
	}

	@Override
	protected void debug(int depth) {
		super.debug(depth);
		String output;

		if (mFocused != null) {
			output = debugIndent(depth);
			output += "mFocused";
			Log.d(VIEW_LOG_TAG, output);
			mFocused.debug(depth + 1);
		}
		if (mDefaultFocus != null) {
			output = debugIndent(depth);
			output += "mDefaultFocus";
			Log.d(VIEW_LOG_TAG, output);
			mDefaultFocus.debug(depth + 1);
		}
		if (mFocusedInCluster != null) {
			output = debugIndent(depth);
			output += "mFocusedInCluster";
			Log.d(VIEW_LOG_TAG, output);
			mFocusedInCluster.debug(depth + 1);
		}
		if (mChildrenCount != 0) {
			output = debugIndent(depth);
			output += "{";
			Log.d(VIEW_LOG_TAG, output);
		}
		int count = mChildrenCount;
		for (int i = 0; i < count; i++) {
			View child = mChildren[i];
			child.debug(depth + 1);
		}

		if (mChildrenCount != 0) {
			output = debugIndent(depth);
			output += "}";
			Log.d(VIEW_LOG_TAG, output);
		}
	}

	public int indexOfChild(View child) {
		final int count = mChildrenCount;
		final View[] children = mChildren;
		for (int i = 0; i < count; i++) {
			if (children[i] == child) {
				return i;
			}
		}
		return -1;
	}

	public int getChildCount() {
		return mChildrenCount;
	}

	public View getChildAt(int index) {
		if (index < 0 || index >= mChildrenCount) {
			return null;
		}
		return mChildren[index];
	}

	protected void measureChildren(int widthMeasureSpec, int heightMeasureSpec) {
		final int size = mChildrenCount;
		final View[] children = mChildren;
		for (int i = 0; i < size; ++i) {
			final View child = children[i];
			if ((child.mViewFlags & VISIBILITY_MASK) != GONE) {
				measureChild(child, widthMeasureSpec, heightMeasureSpec);
			}
		}
	}

	protected void measureChild(View child, int parentWidthMeasureSpec,
			int parentHeightMeasureSpec) {
		final LayoutParams lp = child.getLayoutParams();

		final int childWidthMeasureSpec = getChildMeasureSpec(parentWidthMeasureSpec,
				paddingLeft + paddingRight, lp.width);
		final int childHeightMeasureSpec = getChildMeasureSpec(parentHeightMeasureSpec,
				paddingTop + paddingBottom, lp.height);

		child.measure(childWidthMeasureSpec, childHeightMeasureSpec);
	}

	protected void measureChildWithMargins(View child,
			int parentWidthMeasureSpec, int widthUsed,
			int parentHeightMeasureSpec, int heightUsed) {
		final MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();

		final int childWidthMeasureSpec = getChildMeasureSpec(parentWidthMeasureSpec,
				paddingLeft + paddingRight + lp.leftMargin + lp.rightMargin
						+ widthUsed, lp.width);
		final int childHeightMeasureSpec = getChildMeasureSpec(parentHeightMeasureSpec,
				paddingTop + paddingBottom + lp.topMargin + lp.bottomMargin
						+ heightUsed, lp.height);

		child.measure(childWidthMeasureSpec, childHeightMeasureSpec);
	}

	public static int getChildMeasureSpec(int spec, int padding, int childDimension) {
		int specMode = MeasureSpec.getMode(spec);
		int specSize = MeasureSpec.getSize(spec);

		int size = Math.max(0, specSize - padding);

		int resultSize = 0;
		int resultMode = 0;

		switch (specMode) {
		case MeasureSpec.EXACTLY:
			if (childDimension >= 0) {
				resultSize = childDimension;
				resultMode = MeasureSpec.EXACTLY;
			} else if (childDimension == LayoutParams.MATCH_PARENT) {
				resultSize = size;
				resultMode = MeasureSpec.EXACTLY;
			} else if (childDimension == LayoutParams.WRAP_CONTENT) {
				resultSize = size;
				resultMode = MeasureSpec.AT_MOST;
			}
			break;

		case MeasureSpec.AT_MOST:
			if (childDimension >= 0) {
				resultSize = childDimension;
				resultMode = MeasureSpec.EXACTLY;
			} else if (childDimension == LayoutParams.MATCH_PARENT) {
				resultSize = size;
				resultMode = MeasureSpec.AT_MOST;
			} else if (childDimension == LayoutParams.WRAP_CONTENT) {
				resultSize = size;
				resultMode = MeasureSpec.AT_MOST;
			}
			break;

		case MeasureSpec.UNSPECIFIED:
			if (childDimension >= 0) {
				resultSize = childDimension;
				resultMode = MeasureSpec.EXACTLY;
			} else if (childDimension == LayoutParams.MATCH_PARENT) {
				resultSize = View.sUseZeroUnspecifiedMeasureSpec ? 0 : size;
				resultMode = MeasureSpec.UNSPECIFIED;
			} else if (childDimension == LayoutParams.WRAP_CONTENT) {
				resultSize = View.sUseZeroUnspecifiedMeasureSpec ? 0 : size;
				resultMode = MeasureSpec.UNSPECIFIED;
			}
			break;
		}

		return MeasureSpec.makeMeasureSpec(resultSize, resultMode);
	}

	public void clearDisappearingChildren() {
		final ArrayList<View> disappearingChildren = mDisappearingChildren;
		if (disappearingChildren != null) {
			final int count = disappearingChildren.size();
			for (int i = 0; i < count; i++) {
				final View view = disappearingChildren.get(i);
				if (view.mAttachInfo != null) {
					view.dispatchDetachedFromWindow();
				}
				view.clearAnimation();
			}
			disappearingChildren.clear();
			invalidate();
		}
	}

	private void addDisappearingView(View v) {
		ArrayList<View> disappearingChildren = mDisappearingChildren;

		if (disappearingChildren == null) {
			disappearingChildren = mDisappearingChildren = new ArrayList<View>();
		}

		disappearingChildren.add(v);
	}

	public void startViewTransition(View view) {
		if (view.parent == this) {
			if (mTransitioningViews == null) {
				mTransitioningViews = new ArrayList<View>();
			}
			mTransitioningViews.add(view);
		}
	}

	public void endViewTransition(View view) {
		if (mTransitioningViews != null) {
			mTransitioningViews.remove(view);
			final ArrayList<View> disappearingChildren = mDisappearingChildren;
			if (disappearingChildren != null && disappearingChildren.contains(view)) {
				disappearingChildren.remove(view);
				if (mVisibilityChangingChildren != null &&
						mVisibilityChangingChildren.contains(view)) {
					mVisibilityChangingChildren.remove(view);
				} else {
					if (view.mAttachInfo != null) {
						view.dispatchDetachedFromWindow();
					}
					if (view.parent != null) {
						view.parent = null;
					}
				}
				invalidate();
			}
		}
	}

	private LayoutTransition.TransitionListener mLayoutTransitionListener =
			new LayoutTransition.TransitionListener() {
		@Override
		public void startTransition(LayoutTransition transition, ViewGroup container,
				View view, int transitionType) {
			if (transitionType == LayoutTransition.DISAPPEARING) {
				startViewTransition(view);
			}
		}

		@Override
		public void endTransition(LayoutTransition transition, ViewGroup container,
				View view, int transitionType) {
			if (mLayoutCalledWhileSuppressed && !transition.isChangingLayout()) {
				requestLayout();
				mLayoutCalledWhileSuppressed = false;
			}
			if (transitionType == LayoutTransition.DISAPPEARING && mTransitioningViews != null) {
				endViewTransition(view);
			}
		}
	};

	public boolean isLayoutSuppressed() {
		return mSuppressLayout;
	}

	@Override
	protected void drawableStateChanged() {
		super.drawableStateChanged();

		if ((mGroupFlags & FLAG_NOTIFY_CHILDREN_ON_DRAWABLE_STATE_CHANGE) != 0) {
			if ((mGroupFlags & FLAG_ADD_STATES_FROM_CHILDREN) != 0) {
				throw new IllegalStateException("addStateFromChildren cannot be enabled if a"
						+ " child has duplicateParentState set to true");
			}

			final View[] children = mChildren;
			final int count = mChildrenCount;

			for (int i = 0; i < count; i++) {
				final View child = children[i];
				if ((child.mViewFlags & DUPLICATE_PARENT_STATE) != 0) {
					child.refreshDrawableState();
				}
			}
		}
	}

	@Override
	public void jumpDrawablesToCurrentState() {
		super.jumpDrawablesToCurrentState();
		final View[] children = mChildren;
		final int count = mChildrenCount;
		for (int i = 0; i < count; i++) {
			children[i].jumpDrawablesToCurrentState();
		}
	}

	@Override
	protected int[] onCreateDrawableState(int extraSpace) {
		if ((mGroupFlags & FLAG_ADD_STATES_FROM_CHILDREN) == 0) {
			return super.onCreateDrawableState(extraSpace);
		}

		int need = 0;
		int n = getChildCount();
		for (int i = 0; i < n; i++) {
			int[] childState = getChildAt(i).getDrawableState();

			if (childState != null) {
				need += childState.length;
			}
		}

		int[] state = super.onCreateDrawableState(extraSpace + need);

		for (int i = 0; i < n; i++) {
			int[] childState = getChildAt(i).getDrawableState();

			if (childState != null) {
				state = mergeDrawableStates(state, childState);
			}
		}

		return state;
	}

	public void setAddStatesFromChildren(boolean addsStates) {
		if (addsStates) {
			mGroupFlags |= FLAG_ADD_STATES_FROM_CHILDREN;
		} else {
			mGroupFlags &= ~FLAG_ADD_STATES_FROM_CHILDREN;
		}

		refreshDrawableState();
	}

	public boolean addStatesFromChildren() {
		return (mGroupFlags & FLAG_ADD_STATES_FROM_CHILDREN) != 0;
	}

	public void childDrawableStateChanged(View child) {
		if ((mGroupFlags & FLAG_ADD_STATES_FROM_CHILDREN) != 0) {
			refreshDrawableState();
		}
	}

	@Override
	public boolean resolveRtlPropertiesIfNeeded() {
		final boolean result = super.resolveRtlPropertiesIfNeeded();

		if (result) {
			int count = getChildCount();
			for (int i = 0; i < count; i++) {
				final View child = getChildAt(i);
				if (child.isLayoutDirectionInherited()) {
					child.resolveRtlPropertiesIfNeeded();
				}
			}
		}
		return result;
	}

	@Override
	public boolean resolveLayoutDirection() {
		final boolean result = super.resolveLayoutDirection();
		if (result) {
			int count = getChildCount();
			for (int i = 0; i < count; i++) {
				final View child = getChildAt(i);
				if (child.isLayoutDirectionInherited()) {
					child.resolveLayoutDirection();
				}
			}
		}
		return result;
	}

	@Override
	public boolean resolveTextDirection() {
		final boolean result = super.resolveTextDirection();
		if (result) {
			int count = getChildCount();
			for (int i = 0; i < count; i++) {
				final View child = getChildAt(i);
				if (child.isTextDirectionInherited()) {
					child.resolveTextDirection();
				}
			}
		}
		return result;
	}

	@Override
	public boolean resolveTextAlignment() {
		final boolean result = super.resolveTextAlignment();
		if (result) {
			int count = getChildCount();
			for (int i = 0; i < count; i++) {
				final View child = getChildAt(i);
				if (child.isTextAlignmentInherited()) {
					child.resolveTextAlignment();
				}
			}
		}
		return result;
	}

	@Override

	public void resolvePadding() {
		super.resolvePadding();
		int count = getChildCount();
		for (int i = 0; i < count; i++) {
			final View child = getChildAt(i);
			if (child.isLayoutDirectionInherited() && !child.isPaddingResolved()) {
				child.resolvePadding();
			}
		}
	}

	@Override
	protected void resolveDrawables() {
		super.resolveDrawables();
		int count = getChildCount();
		for (int i = 0; i < count; i++) {
			final View child = getChildAt(i);
			if (child.isLayoutDirectionInherited() && !child.areDrawablesResolved()) {
				child.resolveDrawables();
			}
		}
	}

	@Override
	public void resolveLayoutParams() {
		super.resolveLayoutParams();
		int count = getChildCount();
		for (int i = 0; i < count; i++) {
			final View child = getChildAt(i);
			child.resolveLayoutParams();
		}
	}

	@Override
	public void resetResolvedLayoutDirection() {
		super.resetResolvedLayoutDirection();

		int count = getChildCount();
		for (int i = 0; i < count; i++) {
			final View child = getChildAt(i);
			if (child.isLayoutDirectionInherited()) {
				child.resetResolvedLayoutDirection();
			}
		}
	}

	@Override
	public void resetResolvedTextDirection() {
		super.resetResolvedTextDirection();

		int count = getChildCount();
		for (int i = 0; i < count; i++) {
			final View child = getChildAt(i);
			if (child.isTextDirectionInherited()) {
				child.resetResolvedTextDirection();
			}
		}
	}

	@Override
	public void resetResolvedTextAlignment() {
		super.resetResolvedTextAlignment();

		int count = getChildCount();
		for (int i = 0; i < count; i++) {
			final View child = getChildAt(i);
			if (child.isTextAlignmentInherited()) {
				child.resetResolvedTextAlignment();
			}
		}
	}

	@Override
	public void resetResolvedPadding() {
		super.resetResolvedPadding();

		int count = getChildCount();
		for (int i = 0; i < count; i++) {
			final View child = getChildAt(i);
			if (child.isLayoutDirectionInherited()) {
				child.resetResolvedPadding();
			}
		}
	}

	@Override
	protected void resetResolvedDrawables() {
		super.resetResolvedDrawables();

		int count = getChildCount();
		for (int i = 0; i < count; i++) {
			final View child = getChildAt(i);
			if (child.isLayoutDirectionInherited()) {
				child.resetResolvedDrawables();
			}
		}
	}

	public boolean shouldDelayChildPressedState() {
		return true;
	}

	@Override
	public boolean onStartNestedScroll(View child, View target, int nestedScrollAxes) {
		return false;
	}

	@Override
	public void onNestedScrollAccepted(View child, View target, int axes) {
		mNestedScrollAxes = axes;
	}

	@Override
	public void onStopNestedScroll(View child) {
		stopNestedScroll();
		mNestedScrollAxes = 0;
	}

	@Override
	public void onNestedScroll(View target, int dxConsumed, int dyConsumed,
			int dxUnconsumed, int dyUnconsumed) {
		dispatchNestedScroll(dxConsumed, dyConsumed, dxUnconsumed, dyUnconsumed, null);
	}

	@Override
	public void onNestedPreScroll(View target, int dx, int dy, int[] consumed) {
		dispatchNestedPreScroll(dx, dy, consumed, null);
	}

	@Override
	public boolean onNestedFling(View target, float velocityX, float velocityY, boolean consumed) {
		return dispatchNestedFling(velocityX, velocityY, consumed);
	}

	@Override
	public boolean onNestedPreFling(View target, float velocityX, float velocityY) {
		return dispatchNestedPreFling(velocityX, velocityY);
	}

	protected void onSetLayoutParams(View child, LayoutParams layoutParams) {
		requestLayout();
	}

	@Override
	boolean hasUnhandledKeyListener() {
		return (mChildUnhandledKeyListeners > 0) || super.hasUnhandledKeyListener();
	}

	void incrementChildUnhandledKeyListeners() {
		mChildUnhandledKeyListeners += 1;
		if (mChildUnhandledKeyListeners == 1) {
			if (parent instanceof ViewGroup) {
				((ViewGroup) parent).incrementChildUnhandledKeyListeners();
			}
		}
	}

	void decrementChildUnhandledKeyListeners() {
		mChildUnhandledKeyListeners -= 1;
		if (mChildUnhandledKeyListeners == 0) {
			if (parent instanceof ViewGroup) {
				((ViewGroup) parent).decrementChildUnhandledKeyListeners();
			}
		}
	}

	public static class LayoutParams {
		@Deprecated
		public static final int FILL_PARENT = -1;

		public static final int MATCH_PARENT = -1;

		public static final int WRAP_CONTENT = -2;

		public int width;

		public int height;

		// ATL's: the toolkit gets them with the size (native_setLayoutParams); -1: no gravity
		public int gravity = -1;
		public float weight;

		private static final int[] GRAVITY_ATTRS = {android.R.attr.layout_gravity};

		public LayoutParams(Context c, AttributeSet attrs) {
			TypedArray a = c.obtainStyledAttributes(attrs, R.styleable.ViewGroup_Layout);
			setBaseAttributes(a,
					R.styleable.ViewGroup_Layout_layout_width,
					R.styleable.ViewGroup_Layout_layout_height);
			a.recycle();
			a = c.obtainStyledAttributes(attrs, GRAVITY_ATTRS);
			gravity = a.getInt(0, -1);
			a.recycle();
		}

		public LayoutParams(int width, int height) {
			this.width = width;
			this.height = height;
		}

		public LayoutParams(int width, int height, float weight) {
			this.width = width;
			this.height = height;
			this.weight = weight;
		}

		public LayoutParams(LayoutParams source) {
			this.width = source.width;
			this.height = source.height;
			this.gravity = source.gravity;
			this.weight = source.weight;
		}

		public LayoutParams() {
		}

		protected void setBaseAttributes(TypedArray a, int widthAttr, int heightAttr) {
			width = a.getLayoutDimension(widthAttr, "layout_width");
			height = a.getLayoutDimension(heightAttr, "layout_height");
		}

		public void resolveLayoutDirection(int layoutDirection) {
		}

		public String debug(String output) {
			return output + "ViewGroup.LayoutParams={ width="
					+ sizeToString(width) + ", height=" + sizeToString(height) + " }";
		}

		public void onDebugDraw(View view, Canvas canvas, Paint paint) {
		}

		protected static String sizeToString(int size) {
			if (size == WRAP_CONTENT) {
				return "wrap-content";
			}
			if (size == MATCH_PARENT) {
				return "match-parent";
			}
			return String.valueOf(size);
		}
	}

	public static class MarginLayoutParams extends ViewGroup.LayoutParams {
		public int leftMargin;

		public int topMargin;

		public int rightMargin;

		public int bottomMargin;

		private int startMargin = DEFAULT_MARGIN_RELATIVE;

		private int endMargin = DEFAULT_MARGIN_RELATIVE;

		public static final int DEFAULT_MARGIN_RELATIVE = Integer.MIN_VALUE;

		byte mMarginFlags;

		private static final int LAYOUT_DIRECTION_MASK = 0x00000003;
		private static final int LEFT_MARGIN_UNDEFINED_MASK = 0x00000004;
		private static final int RIGHT_MARGIN_UNDEFINED_MASK = 0x00000008;
		private static final int RTL_COMPATIBILITY_MODE_MASK = 0x00000010;
		private static final int NEED_RESOLUTION_MASK = 0x00000020;

		private static final int DEFAULT_MARGIN_RESOLVED = 0;
		private static final int UNDEFINED_MARGIN = DEFAULT_MARGIN_RELATIVE;

		public MarginLayoutParams(Context c, AttributeSet attrs) {
			super();

			TypedArray a = c.obtainStyledAttributes(attrs, R.styleable.ViewGroup_MarginLayout);
			setBaseAttributes(a,
					R.styleable.ViewGroup_MarginLayout_layout_width,
					R.styleable.ViewGroup_MarginLayout_layout_height);

			int margin = a.getDimensionPixelSize(
					com.android.internal.R.styleable.ViewGroup_MarginLayout_layout_margin, -1);
			if (margin >= 0) {
				leftMargin = margin;
				topMargin = margin;
				rightMargin= margin;
				bottomMargin = margin;
			} else {
				int horizontalMargin = a.getDimensionPixelSize(
						R.styleable.ViewGroup_MarginLayout_layout_marginHorizontal, -1);
				int verticalMargin = a.getDimensionPixelSize(
						R.styleable.ViewGroup_MarginLayout_layout_marginVertical, -1);

				if (horizontalMargin >= 0) {
					leftMargin = horizontalMargin;
					rightMargin = horizontalMargin;
				} else {
					leftMargin = a.getDimensionPixelSize(
							R.styleable.ViewGroup_MarginLayout_layout_marginLeft,
							UNDEFINED_MARGIN);
					if (leftMargin == UNDEFINED_MARGIN) {
						mMarginFlags |= LEFT_MARGIN_UNDEFINED_MASK;
						leftMargin = DEFAULT_MARGIN_RESOLVED;
					}
					rightMargin = a.getDimensionPixelSize(
							R.styleable.ViewGroup_MarginLayout_layout_marginRight,
							UNDEFINED_MARGIN);
					if (rightMargin == UNDEFINED_MARGIN) {
						mMarginFlags |= RIGHT_MARGIN_UNDEFINED_MASK;
						rightMargin = DEFAULT_MARGIN_RESOLVED;
					}
				}

				startMargin = a.getDimensionPixelSize(
						R.styleable.ViewGroup_MarginLayout_layout_marginStart,
						DEFAULT_MARGIN_RELATIVE);
				endMargin = a.getDimensionPixelSize(
						R.styleable.ViewGroup_MarginLayout_layout_marginEnd,
						DEFAULT_MARGIN_RELATIVE);

				if (verticalMargin >= 0) {
					topMargin = verticalMargin;
					bottomMargin = verticalMargin;
				} else {
					topMargin = a.getDimensionPixelSize(
							R.styleable.ViewGroup_MarginLayout_layout_marginTop,
							DEFAULT_MARGIN_RESOLVED);
					bottomMargin = a.getDimensionPixelSize(
							R.styleable.ViewGroup_MarginLayout_layout_marginBottom,
							DEFAULT_MARGIN_RESOLVED);
				}

				if (isMarginRelative()) {
				   mMarginFlags |= NEED_RESOLUTION_MASK;
				}
			}

			final boolean hasRtlSupport = c.getApplicationInfo().hasRtlSupport();
			final int targetSdkVersion = c.getApplicationInfo().targetSdkVersion;
			if (targetSdkVersion < Build.VERSION_CODES.JELLY_BEAN_MR1 || !hasRtlSupport) {
				mMarginFlags |= RTL_COMPATIBILITY_MODE_MASK;
			}

			mMarginFlags |= LAYOUT_DIRECTION_LTR;

			a.recycle();
		}

		public MarginLayoutParams(int width, int height) {
			super(width, height);

			mMarginFlags |= LEFT_MARGIN_UNDEFINED_MASK;
			mMarginFlags |= RIGHT_MARGIN_UNDEFINED_MASK;

			mMarginFlags &= ~NEED_RESOLUTION_MASK;
			mMarginFlags &= ~RTL_COMPATIBILITY_MODE_MASK;
		}

		public MarginLayoutParams() {
			mMarginFlags |= LEFT_MARGIN_UNDEFINED_MASK;
			mMarginFlags |= RIGHT_MARGIN_UNDEFINED_MASK;
		}

		public MarginLayoutParams(int width, int height, float weight) {
			this(width, height);
			this.weight = weight;
		}

		public MarginLayoutParams(MarginLayoutParams source) {
			this.width = source.width;
			this.height = source.height;
			this.gravity = source.gravity;
			this.weight = source.weight;

			this.leftMargin = source.leftMargin;
			this.topMargin = source.topMargin;
			this.rightMargin = source.rightMargin;
			this.bottomMargin = source.bottomMargin;
			this.startMargin = source.startMargin;
			this.endMargin = source.endMargin;

			this.mMarginFlags = source.mMarginFlags;
		}

		public MarginLayoutParams(LayoutParams source) {
			super(source);

			mMarginFlags |= LEFT_MARGIN_UNDEFINED_MASK;
			mMarginFlags |= RIGHT_MARGIN_UNDEFINED_MASK;

			mMarginFlags &= ~NEED_RESOLUTION_MASK;
			mMarginFlags &= ~RTL_COMPATIBILITY_MODE_MASK;
		}

		public final void copyMarginsFrom(MarginLayoutParams source) {
			this.leftMargin = source.leftMargin;
			this.topMargin = source.topMargin;
			this.rightMargin = source.rightMargin;
			this.bottomMargin = source.bottomMargin;
			this.startMargin = source.startMargin;
			this.endMargin = source.endMargin;

			this.mMarginFlags = source.mMarginFlags;
		}

		public void setMargins(int left, int top, int right, int bottom) {
			leftMargin = left;
			topMargin = top;
			rightMargin = right;
			bottomMargin = bottom;
			mMarginFlags &= ~LEFT_MARGIN_UNDEFINED_MASK;
			mMarginFlags &= ~RIGHT_MARGIN_UNDEFINED_MASK;
			if (isMarginRelative()) {
				mMarginFlags |= NEED_RESOLUTION_MASK;
			} else {
				mMarginFlags &= ~NEED_RESOLUTION_MASK;
			}
		}

		public void setMarginsRelative(int start, int top, int end, int bottom) {
			startMargin = start;
			topMargin = top;
			endMargin = end;
			bottomMargin = bottom;
			mMarginFlags |= NEED_RESOLUTION_MASK;
		}

		public void setMarginStart(int start) {
			startMargin = start;
			mMarginFlags |= NEED_RESOLUTION_MASK;
		}

		public int getMarginStart() {
			if (startMargin != DEFAULT_MARGIN_RELATIVE) return startMargin;
			if ((mMarginFlags & NEED_RESOLUTION_MASK) == NEED_RESOLUTION_MASK) {
				doResolveMargins();
			}
			switch(mMarginFlags & LAYOUT_DIRECTION_MASK) {
				case View.LAYOUT_DIRECTION_RTL:
					return rightMargin;
				case View.LAYOUT_DIRECTION_LTR:
				default:
					return leftMargin;
			}
		}

		public void setMarginEnd(int end) {
			endMargin = end;
			mMarginFlags |= NEED_RESOLUTION_MASK;
		}

		public int getMarginEnd() {
			if (endMargin != DEFAULT_MARGIN_RELATIVE) return endMargin;
			if ((mMarginFlags & NEED_RESOLUTION_MASK) == NEED_RESOLUTION_MASK) {
				doResolveMargins();
			}
			switch(mMarginFlags & LAYOUT_DIRECTION_MASK) {
				case View.LAYOUT_DIRECTION_RTL:
					return leftMargin;
				case View.LAYOUT_DIRECTION_LTR:
				default:
					return rightMargin;
			}
		}

		public boolean isMarginRelative() {
			return (startMargin != DEFAULT_MARGIN_RELATIVE || endMargin != DEFAULT_MARGIN_RELATIVE);
		}

		public void setLayoutDirection(int layoutDirection) {
			if (layoutDirection != View.LAYOUT_DIRECTION_LTR &&
					layoutDirection != View.LAYOUT_DIRECTION_RTL) return;
			if (layoutDirection != (mMarginFlags & LAYOUT_DIRECTION_MASK)) {
				mMarginFlags &= ~LAYOUT_DIRECTION_MASK;
				mMarginFlags |= (layoutDirection & LAYOUT_DIRECTION_MASK);
				if (isMarginRelative()) {
					mMarginFlags |= NEED_RESOLUTION_MASK;
				} else {
					mMarginFlags &= ~NEED_RESOLUTION_MASK;
				}
			}
		}

		public int getLayoutDirection() {
			return (mMarginFlags & LAYOUT_DIRECTION_MASK);
		}

		@Override
		public void resolveLayoutDirection(int layoutDirection) {
			setLayoutDirection(layoutDirection);

			if (!isMarginRelative() ||
					(mMarginFlags & NEED_RESOLUTION_MASK) != NEED_RESOLUTION_MASK) return;

			doResolveMargins();
		}

		private void doResolveMargins() {
			if ((mMarginFlags & RTL_COMPATIBILITY_MODE_MASK) == RTL_COMPATIBILITY_MODE_MASK) {
				if ((mMarginFlags & LEFT_MARGIN_UNDEFINED_MASK) == LEFT_MARGIN_UNDEFINED_MASK
						&& startMargin > DEFAULT_MARGIN_RELATIVE) {
					leftMargin = startMargin;
				}
				if ((mMarginFlags & RIGHT_MARGIN_UNDEFINED_MASK) == RIGHT_MARGIN_UNDEFINED_MASK
						&& endMargin > DEFAULT_MARGIN_RELATIVE) {
					rightMargin = endMargin;
				}
			} else {
				switch(mMarginFlags & LAYOUT_DIRECTION_MASK) {
					case View.LAYOUT_DIRECTION_RTL:
						leftMargin = (endMargin > DEFAULT_MARGIN_RELATIVE) ?
								endMargin : DEFAULT_MARGIN_RESOLVED;
						rightMargin = (startMargin > DEFAULT_MARGIN_RELATIVE) ?
								startMargin : DEFAULT_MARGIN_RESOLVED;
						break;
					case View.LAYOUT_DIRECTION_LTR:
					default:
						leftMargin = (startMargin > DEFAULT_MARGIN_RELATIVE) ?
								startMargin : DEFAULT_MARGIN_RESOLVED;
						rightMargin = (endMargin > DEFAULT_MARGIN_RELATIVE) ?
								endMargin : DEFAULT_MARGIN_RESOLVED;
						break;
				}
			}
			mMarginFlags &= ~NEED_RESOLUTION_MASK;
		}

		public boolean isLayoutRtl() {
			return ((mMarginFlags & LAYOUT_DIRECTION_MASK) == View.LAYOUT_DIRECTION_RTL);
		}

		@Override
		public void onDebugDraw(View view, Canvas canvas, Paint paint) {
			Insets oi = isLayoutModeOptical(view.parent) ? view.getOpticalInsets() : Insets.NONE;

			fillDifference(canvas,
					view.getLeft()   + oi.left,
					view.getTop()    + oi.top,
					view.getRight()  - oi.right,
					view.getBottom() - oi.bottom,
					leftMargin,
					topMargin,
					rightMargin,
					bottomMargin,
					paint);
		}
	}

	private static final class TouchTarget {
		private static final int MAX_RECYCLED = 32;
		private static final Object sRecycleLock = new Object[0];
		private static TouchTarget sRecycleBin;
		private static int sRecycledCount;

		public static final int ALL_POINTER_IDS = -1;

		public View child;

		public int pointerIdBits;

		public TouchTarget next;

		private TouchTarget() {
		}

		public static TouchTarget obtain(View child, int pointerIdBits) {
			if (child == null) {
				throw new IllegalArgumentException("child must be non-null");
			}

			final TouchTarget target;
			synchronized (sRecycleLock) {
				if (sRecycleBin == null) {
					target = new TouchTarget();
				} else {
					target = sRecycleBin;
					sRecycleBin = target.next;
					 sRecycledCount--;
					target.next = null;
				}
			}
			target.child = child;
			target.pointerIdBits = pointerIdBits;
			return target;
		}

		public void recycle() {
			if (child == null) {
				throw new IllegalStateException("already recycled once");
			}

			synchronized (sRecycleLock) {
				if (sRecycledCount < MAX_RECYCLED) {
					next = sRecycleBin;
					sRecycleBin = this;
					sRecycledCount += 1;
				} else {
					next = null;
				}
				child = null;
			}
		}
	}

	private static void drawRect(Canvas canvas, Paint paint, int x1, int y1, int x2, int y2) {
		if (sDebugLines== null) {
			sDebugLines = new float[16];
		}

		sDebugLines[0] = x1;
		sDebugLines[1] = y1;
		sDebugLines[2] = x2;
		sDebugLines[3] = y1;

		sDebugLines[4] = x2;
		sDebugLines[5] = y1;
		sDebugLines[6] = x2;
		sDebugLines[7] = y2;

		sDebugLines[8] = x2;
		sDebugLines[9] = y2;
		sDebugLines[10] = x1;
		sDebugLines[11] = y2;

		sDebugLines[12] = x1;
		sDebugLines[13] = y2;
		sDebugLines[14] = x1;
		sDebugLines[15] = y1;

		canvas.drawLines(sDebugLines, paint);
	}

	// ---- toolkit: a group's node shows its children's nodes, in mChildren's order

	protected native void native_addView(long widget, long child, int index, LayoutParams params);
	protected native void native_removeView(long widget, long child);
	protected native void native_drawChildren(long widget, long canvas);
	protected native void native_drawChild(long widget, long child, long canvas);

	// a group's node has no content of its own
	@Override
	protected boolean native_drawContent(long widget, long canvas) {
		return true;
	}

	public void setGravity(int gravity) {}

	@Override
	public void dispatchAttachedToWindow() {
		if (mAttachInfo != null) {
			return;
		}
		mGroupFlags |= FLAG_PREVENT_DISPATCH_ATTACHED_TO_WINDOW;
		super.dispatchAttachedToWindow();
		mGroupFlags &= ~FLAG_PREVENT_DISPATCH_ATTACHED_TO_WINDOW;
		final int count = mChildrenCount;
		final View[] children = mChildren;
		for (int i = 0; i < count; i++) {
			children[i].dispatchAttachedToWindow();
		}
	}

	@Override
	public void dispatchDetachedFromWindow() {
		if (mAttachInfo == null) {
			return;
		}
		cancelAndClearTouchTargets(null);
		mLayoutCalledWhileSuppressed = false;
		final int count = mChildrenCount;
		final View[] children = mChildren;
		for (int i = 0; i < count; i++) {
			children[i].dispatchDetachedFromWindow();
		}
		clearDisappearingChildren();
		super.dispatchDetachedFromWindow();
	}

	@Override
	public void dispatchWindowFocusChanged(boolean hasFocus) {
		super.dispatchWindowFocusChanged(hasFocus);
		final int count = mChildrenCount;
		final View[] children = mChildren;
		for (int i = 0; i < count; i++) {
			children[i].dispatchWindowFocusChanged(hasFocus);
		}
	}

	// AOSP 10's rule: the first child that consumes the insets stops the dispatch
	@Override
	public WindowInsets dispatchApplyWindowInsets(WindowInsets insets) {
		insets = super.dispatchApplyWindowInsets(insets);
		if (!insets.isConsumed()) {
			final int count = getChildCount();
			for (int i = 0; i < count; i++) {
				insets = getChildAt(i).dispatchApplyWindowInsets(insets);
				if (insets.isConsumed()) {
					break;
				}
			}
		}
		return insets;
	}

	@Override
	void layoutPendingChildren() {
		final int count = mChildrenCount;
		final View[] children = mChildren;
		for (int i = 0; i < count; i++) {
			final View child = children[i];
			if (child.getVisibility() != GONE && (child.isLayoutRequested() || !child.isLaidOut())) {
				child.layout(child.mLeft, child.mTop, child.mRight, child.mBottom);
			}
		}
	}

	// ---- drawing into a canvas no toolkit backs (an app's bitmap): Java draws each child

	@Override
	void drawChildren(Canvas canvas) {
		final boolean clipToPadding = (mGroupFlags & CLIP_TO_PADDING_MASK) == CLIP_TO_PADDING_MASK;
		int saveCount = 0;
		if (clipToPadding) {
			saveCount = canvas.save();
			canvas.clipRect(mScrollX + paddingLeft, mScrollY + paddingTop,
					mScrollX + mRight - mLeft - paddingRight,
					mScrollY + mBottom - mTop - paddingBottom);
		}
		final long drawingTime = getDrawingTime();
		final int childrenCount = mChildrenCount;
		final View[] children = mChildren;
		final ArrayList<View> preorderedList = buildOrderedChildList();
		final boolean customOrder = preorderedList == null && isChildrenDrawingOrderEnabled();
		for (int i = 0; i < childrenCount; i++) {
			final int childIndex = getAndVerifyPreorderedIndex(childrenCount, i, customOrder);
			final View child = getAndVerifyPreorderedView(preorderedList, children, childIndex);
			if ((child.mViewFlags & VISIBILITY_MASK) == VISIBLE) {
				drawChild(canvas, child, drawingTime);
			}
		}
		if (preorderedList != null) {
			preorderedList.clear();
		}
		if (clipToPadding) {
			canvas.restoreToCount(saveCount);
		}
	}

	protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
		if (canvas instanceof ATLCanvas) {
			final long handle = canvas.atlHandle();
			if (handle != 0) {
				native_drawChild(widget, child.widget, handle);
			}
			return false;
		}
		final int saveCount = canvas.save();
		canvas.translate(child.mLeft, child.mTop);
		if (!child.hasIdentityMatrix()) {
			canvas.concat(child.getMatrix());
		}
		final int width = child.mRight - child.mLeft;
		final int height = child.mBottom - child.mTop;
		final float alpha = child.getAlpha() * child.getTransitionAlpha();
		if (alpha < 1) {
			canvas.saveLayerAlpha(0, 0, width, height, (int) (alpha * 255));
		}
		canvas.translate(-child.mScrollX, -child.mScrollY);
		if ((mGroupFlags & FLAG_CLIP_CHILDREN) == FLAG_CLIP_CHILDREN) {
			canvas.clipRect(child.mScrollX, child.mScrollY, child.mScrollX + width, child.mScrollY + height);
		}
		child.draw(canvas);
		canvas.restoreToCount(saveCount);
		return false;
	}

	protected boolean getChildStaticTransformation(View child, Transformation t) {
		return false;
	}

	public void onDescendantInvalidated(View child, View target) {}

	@Deprecated
	public final void invalidateChild(View child, final Rect dirty) {
		invalidate();
	}

	@Deprecated
	public ViewParent invalidateChildInParent(final int[] location, final Rect dirty) {
		return null;
	}

	@Override
	public ViewGroupOverlay getOverlay() {
		if (mOverlay == null) {
			mOverlay = new ViewGroupOverlay();
		}
		return (ViewGroupOverlay) mOverlay;
	}
}
