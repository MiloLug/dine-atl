// SPDX-License-Identifier: MIT

package android.view;

/** The queue of a window whose input goes to native code. */
public final class InputQueue {
	/** {@code AInputQueue *}, set by {@link Window#takeInputQueue}'s native part. */
	private long native_ptr;

	/** Returns the native queue, 0 before a window gave its input to this queue. */
	public long getNativePtr() {
		return native_ptr;
	}

	/** Hears when a window's input goes to a queue, and when it no longer does. */
	public interface Callback {
		/** The window's input now goes to the queue. */
		void onInputQueueCreated(InputQueue queue);

		/** The queue gets nothing more; the callee must not touch it after this returns. */
		void onInputQueueDestroyed(InputQueue queue);
	}
}
