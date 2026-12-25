// SPDX-License-Identifier: MIT
package dev.dine.framework.media;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;

// AudioManager's reads only: gtk's volume is the PC's. The output is the stepped test sink's.
public class AudioManagerTest extends android.test.InstrumentationTestCase {
	private AudioManager audio;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMediaSink();
		audio = (AudioManager)getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE);
	}

	@Override
	protected void tearDown() throws Exception {
		ATLTestHooks.releaseMediaSink();
		super.tearDown();
	}

	// AudioService's MAX_STREAM_VOLUME and MIN_STREAM_VOLUME
	public void testStreamVolumes() {
		int[] streams = {AudioManager.STREAM_VOICE_CALL, AudioManager.STREAM_SYSTEM, AudioManager.STREAM_RING, AudioManager.STREAM_MUSIC,
		                 AudioManager.STREAM_ALARM, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_BLUETOOTH_SCO,
		                 AudioManager.STREAM_DTMF, AudioManager.STREAM_ACCESSIBILITY};
		int[] max = {5, 7, 7, 15, 7, 7, 15, 15, 15};
		int[] min = {1, 0, 0, 0, 1, 0, 0, 0, 1};
		for (int i = 0; i < streams.length; i++) {
			assertEquals("max of " + streams[i], max[i], audio.getStreamMaxVolume(streams[i]));
			assertEquals("min of " + streams[i], min[i], audio.getStreamMinVolume(streams[i]));
			int volume = audio.getStreamVolume(streams[i]);
			assertTrue("volume of " + streams[i] + ": " + volume, volume >= min[i] && volume <= max[i]);
		}
		try {
			audio.getStreamVolume(11);
			fail("stream 11");
		} catch (IllegalArgumentException e) {
		}
		try {
			audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, 2, 0);
			fail("direction 2");
		} catch (IllegalArgumentException e) {
		}
	}

	public void testProperties() {
		assertEquals("48000", audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE));
		assertEquals("256", audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER));
		assertNull(audio.getProperty("android.media.property.OTHER"));
	}

	public void testSessionIds() {
		int first = audio.generateAudioSessionId();
		int second = audio.generateAudioSessionId();
		assertTrue(first > 0 && second > 0 && first != second);
		assertEquals(1, first & 7);
	}

	public void testThereIsNoRouteAndNoMicrophone() {
		assertFalse(audio.isSpeakerphoneOn());
		assertFalse(audio.isBluetoothScoAvailableOffCall());
		assertFalse(audio.isBluetoothScoOn());
		assertFalse(audio.isBluetoothA2dpOn());
		assertFalse(audio.isWiredHeadsetOn());
		assertFalse(audio.isMicrophoneMute());
		assertEquals(AudioManager.MODE_NORMAL, audio.getMode());
		assertEquals(0, audio.getDevices(AudioManager.GET_DEVICES_ALL).length);
	}

	public void testAttributesStreamTypes() {
		int[][] usages = {{AudioAttributes.USAGE_MEDIA, AudioManager.STREAM_MUSIC}, {AudioAttributes.USAGE_GAME, AudioManager.STREAM_MUSIC},
		                  {AudioAttributes.USAGE_ALARM, AudioManager.STREAM_ALARM},
		                  {AudioAttributes.USAGE_NOTIFICATION_RINGTONE, AudioManager.STREAM_RING},
		                  {AudioAttributes.USAGE_NOTIFICATION, AudioManager.STREAM_NOTIFICATION},
		                  {AudioAttributes.USAGE_VOICE_COMMUNICATION, AudioManager.STREAM_VOICE_CALL},
		                  {AudioAttributes.USAGE_ASSISTANCE_SONIFICATION, AudioManager.STREAM_SYSTEM},
		                  {AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY, AudioManager.STREAM_ACCESSIBILITY}};
		for (int[] usage : usages) {
			AudioAttributes attributes = new AudioAttributes.Builder().setUsage(usage[0]).build();
			assertEquals("usage " + usage[0], usage[1], attributes.getVolumeControlStream());
		}
		AudioAttributes alarm = new AudioAttributes.Builder().setLegacyStreamType(AudioManager.STREAM_ALARM).build();
		assertEquals(AudioAttributes.USAGE_ALARM, alarm.getUsage());
		assertEquals(AudioAttributes.CONTENT_TYPE_SONIFICATION, alarm.getContentType());
	}
}
