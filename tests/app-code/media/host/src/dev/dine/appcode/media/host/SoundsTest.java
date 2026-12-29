// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.host;

import android.atl.ATLTestHooks;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Looper;

import dev.dine.appcode.media.shared.Raw;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/* A SoundPool of the app's own wav (mono, 22050 Hz) and ogg (stereo, 44100 Hz), at volume 0. */
public class SoundsTest extends android.test.InstrumentationTestCase {
	private static final int WAIT_S = 10;
	private SoundPool pool;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMachine();
		pool = new SoundPool.Builder().setMaxStreams(2)
		           .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()).build();
	}

	@Override
	protected void tearDown() throws Exception {
		pool.release();
		ATLTestHooks.releaseMachine();
		super.tearDown();
	}

	public void testTheHostDecodesAndPlaysThem() throws Exception {
		LinkedBlockingQueue<String> loaded = new LinkedBlockingQueue<>();
		getInstrumentation().runOnMainSync(() -> pool.setOnLoadCompleteListener((p, id, status) ->
		                                       loaded.add(id + " " + status + (Looper.myLooper() == Looper.getMainLooper() ? "" : " off main"))));
		int wav = pool.load(Raw.fd(getInstrumentation().getTargetContext(), "blip_wav"), 1);
		assertEquals(1, wav);
		assertEquals("1 0", loaded.poll(WAIT_S, TimeUnit.SECONDS));
		int ogg = pool.load(Raw.fd(getInstrumentation().getTargetContext(), "blip_ogg"), 1);
		assertEquals(2, ogg);
		assertEquals("2 0", loaded.poll(WAIT_S, TimeUnit.SECONDS));
		int first = pool.play(wav, 0, 0, 1, -1, 1), second = pool.play(ogg, 0, 0, 1, -1, 1);
		assertEquals(1, first);
		assertEquals(2, second);
		pool.stop(first);
		pool.stop(second);
		assertTrue(pool.unload(wav));
		assertTrue(pool.unload(ogg));
		assertFalse(pool.unload(wav));
	}
}
