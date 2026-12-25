// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.Manifest;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

/* RECORD_AUDIO's question, answered by the target's dialog script or tap, then an AudioRecord;
 * one the host lets record reads 100 ms, only after an answer of this run: an earlier Allow on the
 * phone never records unasked. */
class Microphone {
	static final int REQUEST = 2;
	private static final int RATE = 44100;
	private final MainActivity activity;
	private final Runnable next;
	private boolean asked;

	Microphone(MainActivity activity, Runnable next) {
		this.activity = activity;
		this.next = next;
	}

	private String name(int result) {
		return result == PackageManager.PERMISSION_GRANTED ? "granted" : "denied";
	}

	void run() {
		int before = activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO);
		MainActivity.log("microphone check " + name(before));
		asked = before != PackageManager.PERMISSION_GRANTED;
		activity.microphone = this;
		activity.requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, REQUEST);
	}

	void result(int[] results) {
		MainActivity.log("microphone result " + (results.length == 1 ? name(results[0]) : "cancelled"));
		int bytes = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
		AudioRecord record = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bytes);
		MainActivity.log("microphone record state " + record.getState());
		if (asked && record.getState() == AudioRecord.STATE_INITIALIZED) {
			record.startRecording();
			short[] tenth = new short[RATE / 10];
			MainActivity.log("microphone read " + record.read(tenth, 0, tenth.length));
			record.stop();
		}
		record.release();
		next.run();
	}
}
