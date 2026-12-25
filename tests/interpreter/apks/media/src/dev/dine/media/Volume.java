// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.content.Context;
import android.media.AudioManager;

/* AudioManager's volume and output properties; it only reads: gtk's volume is the PC's. */
class Volume {
	private final Context context;
	private final Runnable next;

	Volume(Context context, Runnable next) {
		this.context = context;
		this.next = next;
	}

	void run() {
		AudioManager audio = (AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
		int[] streams = {AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_ALARM,
		                 AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM, AudioManager.STREAM_VOICE_CALL};
		StringBuilder max = new StringBuilder("volume max");
		StringBuilder min = new StringBuilder("volume min");
		for (int stream : streams) {
			max.append(' ').append(audio.getStreamMaxVolume(stream));
			min.append(' ').append(audio.getStreamMinVolume(stream));
		}
		MainActivity.log(max.toString());
		MainActivity.log(min.toString());
		MainActivity.log("volume music " + audio.getStreamVolume(AudioManager.STREAM_MUSIC) + " ring " + audio.getStreamVolume(AudioManager.STREAM_RING));
		MainActivity.log("volume rate " + audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE) + " frames "
		                 + audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER) + " other " + audio.getProperty("android.media.property.OTHER"));
		MainActivity.log("volume music-active " + audio.isMusicActive());
		next.run();
	}
}
