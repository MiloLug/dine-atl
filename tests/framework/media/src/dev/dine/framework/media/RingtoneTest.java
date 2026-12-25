// SPDX-License-Identifier: MIT
package dev.dine.framework.media;

import android.atl.ATLLoadedApp;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.provider.Settings;
import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public class RingtoneTest extends android.test.InstrumentationTestCase {
	private Context context;
	private File file;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
	}

	public void testTheRingerIsOn() {
		AudioManager audio = (AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
		assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.getRingerMode());
	}

	public void testDefaultUris() {
		assertEquals(Settings.System.DEFAULT_RINGTONE_URI, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
		assertEquals(Settings.System.DEFAULT_NOTIFICATION_URI, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION));
		assertEquals(Uri.parse("content://settings/system/alarm_alert"), RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
		assertNull(RingtoneManager.getDefaultUri(0));
		assertEquals(RingtoneManager.TYPE_ALARM, RingtoneManager.getDefaultType(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)));
		assertFalse(RingtoneManager.isDefault(Uri.parse("content://media/1")));
	}

	public void testTitlesAndSilence() {
		Ringtone ringtone = RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
		assertEquals("Default (None)", ringtone.getTitle(context));
		assertEquals("None", RingtoneManager.getRingtone(context, null).getTitle(context));
		assertEquals("ring.ogg", RingtoneManager.getRingtone(context, Uri.parse("file:///ring.ogg")).getTitle(context));
		ringtone.play();
		assertFalse(ringtone.isPlaying());
		ringtone.stop();
	}

	private interface Call {
		void run() throws Exception;
	}

	// on the stepped test sink, with a file of 100 ms (MediaPlayerTest)
	private void onSink(Call call) throws Exception {
		file = File.createTempFile("ringtone", null, context.getCacheDir());
		Files.write(file.toPath(), new byte[100 * 192]);
		ATLTestHooks.takeMediaSink();
		try {
			call.run();
		} finally {
			ATLTestHooks.releaseMediaSink();
			file.delete();
		}
	}

	// It makes its MediaPlayer here and in a play() after a stop(): on the main thread, whose Looper hears of the end.
	private Ringtone ringtone() {
		Ringtone[] made = new Ringtone[1];
		getInstrumentation().runOnMainSync(() -> made[0] = RingtoneManager.getRingtone(context, Uri.fromFile(file)));
		return made[0];
	}

	private void play(Ringtone ringtone) {
		getInstrumentation().runOnMainSync(ringtone::play);
	}

	private static void step(int ms) {
		ATLTestHooks.stepMediaClock(ms * 48);
	}

	private static void waitForEnd(Ringtone ringtone) throws InterruptedException {
		for (int i = 0; i < 500 && ATLLoadedApp.ofCurrentThread().playing_ringtones.contains(ringtone); i++)
			Thread.sleep(10);
		assertFalse("held after its end", ATLLoadedApp.ofCurrentThread().playing_ringtones.contains(ringtone));
	}

	public void testPlays() throws Exception {
		onSink(() -> {
			Ringtone ringtone = ringtone();
			assertFalse(ringtone.isPlaying());
			play(ringtone);
			assertTrue(ringtone.isPlaying());
			assertTrue("else its MediaPlayer is collected", ATLLoadedApp.ofCurrentThread().playing_ringtones.contains(ringtone));
			step(99);
			assertTrue(ringtone.isPlaying());
			step(1);
			waitForEnd(ringtone);
			assertFalse(ringtone.isPlaying());
			play(ringtone);
			assertTrue("once more", ringtone.isPlaying());
			ringtone.stop();
			assertFalse(ringtone.isPlaying());
			assertEquals(0, ATLTestHooks.playingMediaPlayers());
			waitForEnd(ringtone);
			play(ringtone);
			assertTrue("after a stop", ringtone.isPlaying());
			step(50);
			assertTrue("from its start", ringtone.isPlaying());
			step(50);
			waitForEnd(ringtone);
			ringtone.stop();
		});
	}

	public void testItsAppsEnd() throws Exception {
		onSink(() -> {
			ATLLoadedApp other = ATLTestHooks.newApp(ATLLoadedApp.ofCurrentThread().pkg);
			FutureTask<Ringtone> made = new FutureTask<>(() -> {
				Ringtone ringtone = RingtoneManager.getRingtone(context, Uri.fromFile(file));
				ringtone.play();
				return ringtone;
			});
			new Thread(other.group, made).start();
			Ringtone theirs = made.get(5, TimeUnit.SECONDS), ours = ringtone();
			play(ours);
			assertTrue(theirs.isPlaying());
			assertTrue(other.playing_ringtones.contains(theirs));
			ATLTestHooks.endApp(other);
			assertFalse(theirs.isPlaying());
			assertTrue("else the app's record holds it", other.playing_ringtones.isEmpty());
			assertTrue(ours.isPlaying());
			assertTrue(ATLLoadedApp.ofCurrentThread().playing_ringtones.contains(ours));
			ours.stop();
		});
	}

	public void testLoopingAndVolume() throws Exception {
		onSink(() -> {
			Ringtone ringtone = ringtone();
			ringtone.setLooping(true);
			ringtone.setVolume(0.25f);
			play(ringtone);
			assertEquals(0.25f, ATLTestHooks.mediaPlayerGain()[0]);
			step(250);
			assertTrue("in its third round", ringtone.isPlaying());
			ringtone.setVolume(2);
			assertEquals(1f, ringtone.getVolume());
			assertEquals(1f, ATLTestHooks.mediaPlayerGain()[1]);
			ringtone.setVolume(0.5f);
			ringtone.stop();
			play(ringtone);
			assertEquals("kept over a stop", 0.5f, ATLTestHooks.mediaPlayerGain()[0]);
			step(150);
			assertTrue(ringtone.isPlaying());
			ringtone.setLooping(false);
			step(100);
			waitForEnd(ringtone);
			assertFalse(ringtone.isPlaying());
			ringtone.stop();
		});
	}

	public void testAttributes() throws Exception {
		onSink(() -> {
			AudioManager audio = (AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
			Ringtone ringtone = ringtone();
			assertEquals(AudioManager.STREAM_RING, ringtone.getStreamType());
			play(ringtone);
			assertFalse("a ringtone isn't music", audio.isMusicActive());
			ringtone.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build());
			assertFalse("its player is a new one", ringtone.isPlaying());
			play(ringtone);
			assertTrue(audio.isMusicActive());
			ringtone.stop();
			assertFalse(audio.isMusicActive());
		});
	}

	public void testAFileThatIsNotThere() throws Exception {
		onSink(() -> {
			Files.delete(file.toPath());
			Ringtone ringtone = ringtone();
			play(ringtone);
			assertFalse(ringtone.isPlaying());
			Files.write(file.toPath(), new byte[100 * 192]);
			play(ringtone);
			assertTrue("play looks again", ringtone.isPlaying());
			ringtone.stop();
		});
	}
}
