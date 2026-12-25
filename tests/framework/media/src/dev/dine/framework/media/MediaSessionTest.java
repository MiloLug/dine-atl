// SPDX-License-Identifier: MIT
package dev.dine.framework.media;

import android.content.Intent;
import android.media.MediaDescription;
import android.media.Rating;
import android.media.session.MediaSession;
import android.net.Uri;
import android.os.Bundle;
import android.os.ResultReceiver;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

public class MediaSessionTest extends android.test.InstrumentationTestCase {
	// AOSP 10's MediaSession.Callback, every method with an empty default
	private static final Object[][] CALLBACKS = {
		{"onCommand", String.class, Bundle.class, ResultReceiver.class},
		{"onMediaButtonEvent", Intent.class},
		{"onPrepare"},
		{"onPrepareFromMediaId", String.class, Bundle.class},
		{"onPrepareFromSearch", String.class, Bundle.class},
		{"onPrepareFromUri", Uri.class, Bundle.class},
		{"onPlay"},
		{"onPlayFromSearch", String.class, Bundle.class},
		{"onPlayFromMediaId", String.class, Bundle.class},
		{"onPlayFromUri", Uri.class, Bundle.class},
		{"onSkipToQueueItem", long.class},
		{"onPause"},
		{"onSkipToNext"},
		{"onSkipToPrevious"},
		{"onFastForward"},
		{"onRewind"},
		{"onStop"},
		{"onSeekTo", long.class},
		{"onSetRating", Rating.class},
		{"onSetPlaybackSpeed", float.class},
		{"onCustomAction", String.class, Bundle.class},
	};

	private static Object argument(Class<?> type) {
		if (type == long.class)
			return 0L;
		if (type == float.class)
			return 1f;
		if (type == Intent.class)
			return new Intent();
		if (type == Rating.class)
			return Rating.newStarRating(Rating.RATING_5_STARS, 4f);
		return null;
	}

	public void testCallbackHasEveryMethodWithAnEmptyDefault() throws Exception {
		MediaSession.Callback callback = new MediaSession.Callback() {};
		for (Object[] row : CALLBACKS) {
			Class<?>[] types = new Class<?>[row.length - 1];
			Object[] arguments = new Object[types.length];
			for (int i = 0; i < types.length; i++) {
				types[i] = (Class<?>)row[i + 1];
				arguments[i] = argument(types[i]);
			}
			Method method = MediaSession.Callback.class.getDeclaredMethod((String)row[0], types);
			assertTrue(method.getName(), Modifier.isPublic(method.getModifiers()));
			assertFalse(method.getName(), Modifier.isAbstract(method.getModifiers()));
			Object result = method.invoke(callback, arguments);
			if (method.getReturnType() == boolean.class)
				assertEquals(method.getName(), Boolean.FALSE, result);
		}
	}

	public void testRating() {
		Rating rating = Rating.newStarRating(Rating.RATING_5_STARS, 4f);
		assertTrue(rating.isRated());
		assertEquals(4f, rating.getStarRating());
		assertFalse(Rating.newUnratedRating(Rating.RATING_THUMB_UP_DOWN).isRated());
	}

	public void testQueueItem() {
		MediaDescription description = new MediaDescription.Builder().setMediaId("one").setTitle("One").build();
		MediaSession.QueueItem item = new MediaSession.QueueItem(description, 7);
		assertEquals(7, item.getQueueId());
		assertSame(description, item.getDescription());
		try {
			new MediaSession.QueueItem(null, 7);
			fail();
		} catch (IllegalArgumentException e) {
		}
		try {
			new MediaSession.QueueItem(description, MediaSession.QueueItem.UNKNOWN_ID);
			fail();
		} catch (IllegalArgumentException e) {
		}
	}

	public void testActive() {
		MediaSession session = new MediaSession(getInstrumentation().getTargetContext(), "test");
		try {
			assertFalse(session.isActive());
			session.setActive(true);
			assertTrue(session.isActive());
			session.setActive(false);
			assertFalse(session.isActive());
		} finally {
			session.release();
		}
	}
}
