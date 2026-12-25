/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/view/SurfaceView.java at android-4.4.4_r2,
 * Apache License 2.0; see licensing/AOSP.md.
 */
package android.view;

import android.atl.ATLCanvas;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.AttributeSet;
import java.util.ArrayList;
import java.util.concurrent.locks.ReentrantLock;

/** The surface is the toolkit's widget: it exists while the view is visible in a window and laid out. */
public class SurfaceView extends View {
	// native code uses the widget through a Surface alone, which has to keep the view's finalizer off it
	private static final class ViewSurface extends Surface {
		private final SurfaceView view;

		ViewSurface(SurfaceView view) {
			this.view = view;
			widget = view.widget;
		}
	}

	private final ArrayList<SurfaceHolder.Callback> mCallbacks = new ArrayList<>();
	private final ReentrantLock mSurfaceLock = new ReentrantLock();
	private final Surface mSurface = new ViewSurface(this);
	private final Rect mSurfaceFrame = new Rect();
	private final Runnable mUpdateSurface = this::updateSurface;

	private boolean mDrawingStopped = true;
	private boolean mIsCreating;
	private boolean mSurfaceCreated;
	private boolean mVisible;
	private boolean mRequestedVisible;
	private boolean mWindowVisibility;
	private boolean mViewVisibility;
	private int mRequestedWidth = -1;
	private int mRequestedHeight = -1;
	private int mRequestedFormat = PixelFormat.RGB_565;
	private int mFormat = -1;
	private long mLastLockTime;

	// the size the toolkit gave the surface last; 0 before that and after the window is gone
	private int mWidth;
	private int mHeight;

	public SurfaceView(Context context) {
		super(context);
		setWillNotDraw(true);
	}

	public SurfaceView(Context context, AttributeSet attrs) {
		super(context, attrs);
		setWillNotDraw(true);
	}

	public SurfaceView(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		setWillNotDraw(true);
	}

	public SurfaceView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
		setWillNotDraw(true);
	}

	public SurfaceHolder getHolder() {
		return mSurfaceHolder;
	}

	@Override
	public void setWillNotDraw(boolean willNotDraw) {
		super.setWillNotDraw(willNotDraw);
		native_setDraws(widget, !willNotDraw);
	}

	// View's would draw the toolkit's node into the canvas, which may be the surface's own
	@Override
	protected void onDraw(Canvas canvas) {}

	// the surface fills the view, padding or not
	@Override
	public void native_setPadding(long widget, int left, int top, int right, int bottom) {}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		mViewVisibility = getVisibility() == VISIBLE;
	}

	@Override
	protected void onWindowVisibilityChanged(int visibility) {
		super.onWindowVisibilityChanged(visibility);
		mWindowVisibility = visibility == VISIBLE;
		mRequestedVisible = mWindowVisibility && mViewVisibility;
		updateSurface();
	}

	@Override
	public void setVisibility(int visibility) {
		super.setVisibility(visibility);
		mViewVisibility = visibility == VISIBLE;
		mRequestedVisible = mWindowVisibility && mViewVisibility;
		updateSurface();
	}

	@Override
	protected void onDetachedFromWindow() {
		mRequestedVisible = false;
		updateSurface();
		mWidth = mHeight = 0;
		super.onDetachedFromWindow();
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		int width = mRequestedWidth >= 0
				? resolveSizeAndState(mRequestedWidth, widthMeasureSpec, 0)
				: getDefaultSize(0, widthMeasureSpec);
		int height = mRequestedHeight >= 0
				? resolveSizeAndState(mRequestedHeight, heightMeasureSpec, 0)
				: getDefaultSize(0, heightMeasureSpec);
		setMeasuredDimension(width, height);
	}

	/** One widget shows the surface and the view: there is no other layer to order it with. */
	public void setZOrderMediaOverlay(boolean isMediaOverlay) {}

	/** As {@link #setZOrderMediaOverlay}. */
	public void setZOrderOnTop(boolean onTop) {}

	// from the toolkit's layout, where an app's callback could change the tree under it
	private void surfaceSized(int width, int height) {
		if (width == mWidth && height == mHeight)
			return;
		mWidth = width;
		mHeight = height;
		post(mUpdateSurface);
	}

	/* A callback may come back in here (setFormat, removeView): what changed is noted before the first
	 * call. */
	private void updateSurface() {
		if (mRequestedVisible && (mWidth <= 0 || mHeight <= 0))
			return;
		final boolean formatChanged = mFormat != mRequestedFormat;
		final boolean sizeChanged = mSurfaceFrame.width() != mWidth || mSurfaceFrame.height() != mHeight;
		final boolean visibleChanged = mVisible != mRequestedVisible;
		if (!formatChanged && !sizeChanged && !visibleChanged)
			return;

		final boolean visible = mVisible = mRequestedVisible;
		final int width = mWidth;
		final int height = mHeight;
		mSurfaceLock.lock();
		try {
			mFormat = mRequestedFormat;
			mDrawingStopped = !visible;
			mSurfaceFrame.set(0, 0, width, height);
		} finally {
			mSurfaceLock.unlock();
		}

		if (mSurfaceCreated && (formatChanged || !visible)) {
			mSurfaceCreated = false;
			native_setCanvasActive(widget, false); // a callback may join the thread that draws
			for (SurfaceHolder.Callback c : getSurfaceCallbacks())
				c.surfaceDestroyed(mSurfaceHolder);
		}
		native_setTranslucent(widget, PixelFormat.formatHasAlpha(mFormat));
		if (!visible)
			return;
		try {
			final boolean creating = !mSurfaceCreated;
			final SurfaceHolder.Callback[] callbacks = getSurfaceCallbacks();
			if (creating) {
				mSurfaceCreated = true;
				native_setCanvasActive(widget, true);
				mIsCreating = true;
				for (SurfaceHolder.Callback c : callbacks)
					c.surfaceCreated(mSurfaceHolder);
			}
			for (SurfaceHolder.Callback c : callbacks)
				c.surfaceChanged(mSurfaceHolder, mFormat, width, height);
			if (creating || sizeChanged) {
				for (SurfaceHolder.Callback c : callbacks) {
					if (c instanceof SurfaceHolder.Callback2)
						((SurfaceHolder.Callback2) c).surfaceRedrawNeeded(mSurfaceHolder);
				}
			}
		} finally {
			mIsCreating = false;
		}
	}

	private SurfaceHolder.Callback[] getSurfaceCallbacks() {
		synchronized (mCallbacks) {
			return mCallbacks.toArray(new SurfaceHolder.Callback[0]);
		}
	}

	private final SurfaceHolder mSurfaceHolder = new SurfaceHolder() {
		@Override
		public boolean isCreating() {
			return mIsCreating;
		}

		@Override
		public void addCallback(Callback callback) {
			synchronized (mCallbacks) {
				if (!mCallbacks.contains(callback))
					mCallbacks.add(callback);
			}
		}

		@Override
		public void removeCallback(Callback callback) {
			synchronized (mCallbacks) {
				mCallbacks.remove(callback);
			}
		}

		@Override
		public void setFixedSize(int width, int height) {
			if (mRequestedWidth != width || mRequestedHeight != height) {
				mRequestedWidth = width;
				mRequestedHeight = height;
				native_setFixedSize(widget, width, height);
				requestLayout();
			}
		}

		@Override
		public void setSizeFromLayout() {
			setFixedSize(-1, -1);
		}

		@Override
		public void setFormat(int format) {
			// for backward compatibility reason, OPAQUE always means 565 for SurfaceView
			mRequestedFormat = format == PixelFormat.OPAQUE ? PixelFormat.RGB_565 : format;
			updateSurface();
		}

		@Override
		@Deprecated
		public void setType(int type) {}

		@Override
		public void setKeepScreenOn(boolean screenOn) {
			post(() -> SurfaceView.this.setKeepScreenOn(screenOn));
		}

		@Override
		public Canvas lockCanvas() {
			return lockCanvas(null);
		}

		// the whole surface is always dirty: each canvas starts empty
		@Override
		public Canvas lockCanvas(Rect inOutDirty) {
			mSurfaceLock.lock();
			if (!mDrawingStopped && !mSurfaceFrame.isEmpty()) {
				mLastLockTime = SystemClock.uptimeMillis();
				if (inOutDirty != null)
					inOutDirty.set(mSurfaceFrame);
				int width = mSurfaceFrame.width();
				int height = mSurfaceFrame.height();
				return new ATLCanvas(native_createSnapshot(!PixelFormat.formatHasAlpha(mFormat), width, height), width, height);
			}

			// throttled, so that a loop without a surface isn't a busy one
			long wait = mLastLockTime + 100 - SystemClock.uptimeMillis();
			if (wait > 0) {
				try {
					Thread.sleep(wait);
				} catch (InterruptedException e) {
				}
			}
			mLastLockTime = SystemClock.uptimeMillis();
			mSurfaceLock.unlock();
			return null;
		}

		@Override
		public void unlockCanvasAndPost(Canvas canvas) {
			canvas.restoreToCount(1);
			native_postSnapshot(widget, ((ATLCanvas) canvas).atlHandle(), canvas.getWidth(), canvas.getHeight());
			mSurfaceLock.unlock();
			native_waitForDraw(widget);
		}

		@Override
		public Surface getSurface() {
			return mSurface;
		}

		@Override
		public Rect getSurfaceFrame() {
			return mSurfaceFrame;
		}
	};

	@Override
	protected native long native_constructor(Context context, AttributeSet attrs);
	private native void native_setDraws(long widget, boolean draws);
	private native void native_setFixedSize(long widget, int width, int height);
	private native void native_setTranslucent(long widget, boolean translucent);
	private native long native_createSnapshot(boolean opaque, int width, int height);
	private native void native_setCanvasActive(long widget, boolean active);
	// paces the app; not with mSurfaceLock held, which the main thread takes
	private native void native_waitForDraw(long widget);
	private native void native_postSnapshot(long widget, long canvas, int width, int height);
}
