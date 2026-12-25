// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.content.ContentResolver;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import java.util.Collection;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// ContentResolver never calls an observer (:=general-todo::ATL-313=:), so these dispatch by hand
public class ContentObserverTest extends android.test.InstrumentationTestCase {
	private static final Uri URI = Uri.parse("content://dev.dine.observed/a");

	private static class Observer extends ContentObserver {
		final CountDownLatch called = new CountDownLatch(1);
		volatile Thread thread;
		volatile Uri uri;

		Observer(Handler handler) {
			super(handler);
		}

		@Override
		public void onChange(boolean selfChange, Uri uri) {
			this.uri = uri;
			thread = Thread.currentThread();
			called.countDown();
		}
	}

	public void testWithoutHandler() {
		Observer observer = new Observer(null);
		observer.dispatchChange(false, URI);
		assertEquals(URI, observer.uri);
		assertSame(Thread.currentThread(), observer.thread);
	}

	public void testOnItsHandler() throws Exception {
		HandlerThread thread = new HandlerThread("observer");
		thread.start();
		try {
			Observer observer = new Observer(new Handler(thread.getLooper()));
			observer.dispatchChange(false, URI);
			assertTrue(observer.called.await(10, TimeUnit.SECONDS));
			assertEquals(URI, observer.uri);
			assertSame(thread, observer.thread);
		} finally {
			thread.quit();
		}
	}

	// an app overrides any one of the overloads
	public void testTheOldestOverload() {
		final int[] calls = {0};
		new ContentObserver(null) {
			@Override
			public void onChange(boolean selfChange) {
				assertTrue(selfChange);
				calls[0]++;
			}
		}.dispatchChange(true, URI);
		assertEquals(1, calls[0]);
	}

	public void testTheCollectionOverload() {
		final int[] calls = {0};
		new ContentObserver(null) {
			@Override
			public void onChange(boolean selfChange, Collection<Uri> uris, int flags) {
				assertEquals(1, uris.size());
				assertEquals(ContentResolver.NOTIFY_SYNC_TO_NETWORK, flags);
				calls[0]++;
			}
		}.dispatchChange(false, URI, ContentResolver.NOTIFY_SYNC_TO_NETWORK);
		assertEquals(1, calls[0]);
	}
}
