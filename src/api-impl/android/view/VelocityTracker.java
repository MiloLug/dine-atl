// SPDX-License-Identifier: MIT
package android.view;

import android.util.SparseArray;

/** Estimates each pointer's velocity from its last samples, as a least squares parabola's slope at the newest one. */
public final class VelocityTracker {
	private static final int CAPACITY = 20;
	/** Older samples don't count, ms. */
	private static final long HORIZON = 100;
	/** A pointer that sends no sample for so long has stopped, ms. */
	private static final long STOPPED = 40;

	private static final class Pointer {
		final long[] time = new long[CAPACITY];
		final float[] x = new float[CAPACITY];
		final float[] y = new float[CAPACITY];
		int count, next;
		float velocity_x, velocity_y;

		void add(long at, float px, float py) {
			int last = (next + CAPACITY - 1) % CAPACITY;
			if (count > 0 && at - time[last] >= STOPPED)
				count = 0;
			else if (count > 0 && at == time[last]) {
				next = last;
				count--;
			}
			time[next] = at;
			x[next] = px;
			y[next] = py;
			next = (next + 1) % CAPACITY;
			count = Math.min(count + 1, CAPACITY);
		}

		void compute(long now, float units, float max) {
			velocity_x = slope(x, now) * units;
			velocity_y = slope(y, now) * units;
			velocity_x = Math.max(-max, Math.min(max, velocity_x));
			velocity_y = Math.max(-max, Math.min(max, velocity_y));
		}

		/** px per ms; 0 for a pointer that rests at now. */
		private float slope(float[] values, long now) {
			int newest = (next + CAPACITY - 1) % CAPACITY;
			if (count == 0 || now - time[newest] >= STOPPED)
				return 0;
			int n = 0;
			double t1 = 0, t2 = 0, t3 = 0, t4 = 0, v0 = 0, v1 = 0, v2 = 0; // sums of t^k and v * t^k
			for (; n < count; n++) {
				int i = (newest + CAPACITY - n) % CAPACITY;
				double t = time[i] - time[newest], v = values[i] - values[newest];
				if (-t > HORIZON)
					break;
				t1 += t;
				t2 += t * t;
				t3 += t * t * t;
				t4 += t * t * t * t;
				v0 += v;
				v1 += v * t;
				v2 += v * t * t;
			}
			if (n < 2)
				return 0;
			double s11 = t2 - t1 * t1 / n, s12 = t3 - t1 * t2 / n, s22 = t4 - t2 * t2 / n;
			double s1v = v1 - t1 * v0 / n, s2v = v2 - t2 * v0 / n;
			double determinant = s11 * s22 - s12 * s12;
			// two samples, or two times: a line
			if (n < 3 || determinant <= 1e-6 * s11 * s22)
				return (float)(s1v / s11);
			return (float)((s1v * s22 - s2v * s12) / determinant);
		}
	}

	private final SparseArray<Pointer> pointers = new SparseArray<>();
	private int active = MotionEvent.INVALID_POINTER_ID;
	private long now;

	private VelocityTracker() {}

	public static VelocityTracker obtain() {
		return new VelocityTracker();
	}

	public void recycle() {
		clear();
	}

	public void clear() {
		pointers.clear();
		active = MotionEvent.INVALID_POINTER_ID;
	}

	public void addMovement(MotionEvent event) {
		if (event == null)
			throw new IllegalArgumentException("event must not be null");
		int action = event.getActionMasked();
		if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_HOVER_ENTER)
			clear();
		now = event.getEventTime();
		switch (action) {
			case MotionEvent.ACTION_DOWN:
			case MotionEvent.ACTION_HOVER_ENTER:
			case MotionEvent.ACTION_POINTER_DOWN:
				pointers.remove(event.getPointerId(event.getActionIndex()));
				break;
			case MotionEvent.ACTION_MOVE:
			case MotionEvent.ACTION_HOVER_MOVE:
				break;
			default: // an UP's place is the last move's: as a sample it would slow the estimate down
				return;
		}
		if (event.findPointerIndex(active) < 0) {
			active = event.getPointerId(0);
			for (int i = 1; i < event.getPointerCount(); i++)
				active = Math.min(active, event.getPointerId(i));
		}
		for (int i = 0; i < event.getPointerCount(); i++) {
			int id = event.getPointerId(i);
			Pointer pointer = pointers.get(id);
			if (pointer == null) {
				pointer = new Pointer();
				pointers.put(id, pointer);
			}
			for (int h = 0; h < event.getHistorySize(); h++)
				pointer.add(event.getHistoricalEventTime(h), event.getHistoricalX(i, h), event.getHistoricalY(i, h));
			pointer.add(now, event.getX(i), event.getY(i));
		}
	}

	public void computeCurrentVelocity(int units) {
		computeCurrentVelocity(units, Float.MAX_VALUE);
	}

	/** Sets what the getters answer: px per units ms, at most maxVelocity either way. */
	public void computeCurrentVelocity(int units, float maxVelocity) {
		for (int i = 0; i < pointers.size(); i++)
			pointers.valueAt(i).compute(now, units, maxVelocity);
	}

	public float getXVelocity() {
		return getXVelocity(active);
	}

	public float getYVelocity() {
		return getYVelocity(active);
	}

	public float getXVelocity(int id) {
		Pointer pointer = pointers.get(id);
		return pointer != null ? pointer.velocity_x : 0;
	}

	public float getYVelocity(int id) {
		Pointer pointer = pointers.get(id);
		return pointer != null ? pointer.velocity_y : 0;
	}
}
