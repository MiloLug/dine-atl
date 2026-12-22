package dev.dine.framework.media;

import android.content.Context;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.provider.Settings;

public class RingtoneTest extends android.test.InstrumentationTestCase {
	private Context context;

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
}
