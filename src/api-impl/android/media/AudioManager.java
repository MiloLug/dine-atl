/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from frameworks/base
 * media/java/android/media/AudioManager.java and services/core/java/com/android/server/audio/
 * AudioService.java at android-security-10.0.0_r75, Apache License 2.0; see doc/AOSP.md.
 */
package android.media;

import android.atl.ATLAudioFocus;
import android.atl.ATLLoadedApp;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.concurrent.atomic.AtomicInteger;

public class AudioManager {
	private static final String TAG = "AudioManager";
	/* Copyright (C) 2007 The Android Open Source Project */
	public static final String PROPERTY_OUTPUT_FRAMES_PER_BUFFER = "android.media.property.OUTPUT_FRAMES_PER_BUFFER";
	public static final String PROPERTY_OUTPUT_SAMPLE_RATE = "android.media.property.OUTPUT_SAMPLE_RATE";

	public static final int STREAM_VOICE_CALL = 0;
	public static final int STREAM_SYSTEM = 1;
	public static final int STREAM_RING = 2;
	public static final int STREAM_MUSIC = 3;
	public static final int STREAM_ALARM = 4;
	public static final int STREAM_NOTIFICATION = 5;
	public static final int STREAM_BLUETOOTH_SCO = 6;
	/** @hide */
	public static final int STREAM_SYSTEM_ENFORCED = 7;
	public static final int STREAM_DTMF = 8;
	/** @hide */
	public static final int STREAM_TTS = 9;
	public static final int STREAM_ACCESSIBILITY = 10;
	@Deprecated
	public static final int NUM_STREAMS = 5;
	public static final int USE_DEFAULT_STREAM_TYPE = Integer.MIN_VALUE;

	public static final int ADJUST_RAISE = 1;
	public static final int ADJUST_LOWER = -1;
	public static final int ADJUST_SAME = 0;
	public static final int ADJUST_MUTE = -100;
	public static final int ADJUST_UNMUTE = 100;
	public static final int ADJUST_TOGGLE_MUTE = 101;

	public static final int FLAG_SHOW_UI = 1 << 0;
	public static final int FLAG_ALLOW_RINGER_MODES = 1 << 1;
	public static final int FLAG_PLAY_SOUND = 1 << 2;
	public static final int FLAG_REMOVE_SOUND_AND_VIBRATE = 1 << 3;
	public static final int FLAG_VIBRATE = 1 << 4;

	public static final int AUDIO_SESSION_ID_GENERATE = 0;
	public static final int ERROR = -1;

	// AudioService's MAX_STREAM_VOLUME and MIN_STREAM_VOLUME, by stream type
	private static final int[] MAX_STREAM_VOLUME = {5, 7, 7, 15, 7, 7, 15, 7, 15, 15, 15};
	private static final int[] MIN_STREAM_VOLUME = {1, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1};

	private static final AtomicInteger last_session = new AtomicInteger();


	private final Context context;
	private final Handler handler; // ServiceEventHandlerDelegate's, for listeners without a Handler

	public AudioManager() {
		this(null);
	}

	/** @hide */
	public AudioManager(Context context) {
		this.context = context;
		Looper looper = Looper.myLooper();
		if (looper == null)
			looper = Looper.getMainLooper();
		handler = looper != null ? new Handler(looper) : null;
	}

	// the host's output, which every stream shares: media_volume_get's level, 0 to 1
	private static native float nativeVolume();
	private static native void nativeSetVolume(float level);
	static native int nativeOutputRate();
	static native int nativeOutputFramesPerBuffer();

	public boolean isBluetoothA2dpOn() {
		return false;
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public String getProperty(String key) {
		if (PROPERTY_OUTPUT_SAMPLE_RATE.equals(key)) {
			int outputSampleRate = nativeOutputRate();
			return outputSampleRate > 0 ? Integer.toString(outputSampleRate) : null;
		} else if (PROPERTY_OUTPUT_FRAMES_PER_BUFFER.equals(key)) {
			int outputFramesPerBuffer = nativeOutputFramesPerBuffer();
			return outputFramesPerBuffer > 0 ? Integer.toString(outputFramesPerBuffer) : null;
		} else {
			return null;
		}
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	private static void ensureValidStreamType(int streamType) {
		if (streamType < 0 || streamType >= MAX_STREAM_VOLUME.length) {
			throw new IllegalArgumentException("Bad stream type " + streamType);
		}
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	private static void ensureValidDirection(int direction) {
		switch (direction) {
			case ADJUST_LOWER:
			case ADJUST_RAISE:
			case ADJUST_SAME:
			case ADJUST_MUTE:
			case ADJUST_UNMUTE:
			case ADJUST_TOGGLE_MUTE:
				break;
			default:
				throw new IllegalArgumentException("Bad direction " + direction);
		}
	}

	public int getStreamMaxVolume(int streamType) {
		ensureValidStreamType(streamType);
		return MAX_STREAM_VOLUME[streamType];
	}

	public int getStreamMinVolume(int streamType) {
		ensureValidStreamType(streamType);
		return MIN_STREAM_VOLUME[streamType];
	}

	public int getStreamVolume(int streamType) {
		ensureValidStreamType(streamType);
		int index = Math.round(nativeVolume() * MAX_STREAM_VOLUME[streamType]);
		return Math.max(MIN_STREAM_VOLUME[streamType], Math.min(MAX_STREAM_VOLUME[streamType], index));
	}

	public void setStreamVolume(int streamType, int index, int flags) {
		ensureValidStreamType(streamType);
		index = Math.max(MIN_STREAM_VOLUME[streamType], Math.min(MAX_STREAM_VOLUME[streamType], index));
		nativeSetVolume((float)index / MAX_STREAM_VOLUME[streamType]);
	}

	// the mute adjustments change nothing: the host's level has no mute of its own
	public void adjustStreamVolume(int streamType, int direction, int flags) {
		ensureValidDirection(direction);
		ensureValidStreamType(streamType);
		if (direction == ADJUST_RAISE || direction == ADJUST_LOWER)
			setStreamVolume(streamType, getStreamVolume(streamType) + direction, flags);
	}

	public void adjustVolume(int direction, int flags) {
		adjustStreamVolume(STREAM_MUSIC, direction, flags);
	}

	public void adjustSuggestedStreamVolume(int direction, int suggestedStreamType, int flags) {
		adjustStreamVolume(suggestedStreamType == USE_DEFAULT_STREAM_TYPE ? STREAM_MUSIC : suggestedStreamType, direction, flags);
	}

	public interface OnAudioFocusChangeListener {
		public void onAudioFocusChange(int focusChange);
	}

	public static final int AUDIOFOCUS_NONE = 0;
	public static final int AUDIOFOCUS_GAIN = 1;
	public static final int AUDIOFOCUS_GAIN_TRANSIENT = 2;
	public static final int AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK = 3;
	public static final int AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE = 4;

	public static final int AUDIOFOCUS_LOSS = -1 * AUDIOFOCUS_GAIN;
	public static final int AUDIOFOCUS_LOSS_TRANSIENT = -1 * AUDIOFOCUS_GAIN_TRANSIENT;
	public static final int AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK = -1 * AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK;

	public static final int AUDIOFOCUS_FLAG_DELAY_OK = 1 << 0;
	public static final int AUDIOFOCUS_FLAG_PAUSES_ON_DUCKABLE_LOSS = 1 << 1;
	public static final int AUDIOFOCUS_FLAG_LOCK = 1 << 2;

	public static final int AUDIOFOCUS_REQUEST_FAILED = 0;
	public static final int AUDIOFOCUS_REQUEST_GRANTED = 1;
	public static final int AUDIOFOCUS_REQUEST_DELAYED = 2;

	public static final int GET_DEVICES_INPUTS = 0x0001;
	public static final int GET_DEVICES_OUTPUTS = 0x0002;
	public static final int GET_DEVICES_ALL = GET_DEVICES_OUTPUTS | GET_DEVICES_INPUTS;

	public int getRingerMode() {
		return 0;
	}

	private ATLLoadedApp app() {
		ATLLoadedApp app = context != null ? context.atl_process_app() : null;
		return app != null ? app : ATLLoadedApp.ofCurrentThreadOrThrow();
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	@Deprecated
	public int requestAudioFocus(OnAudioFocusChangeListener l, int streamType, int durationHint) {
		try {
			return requestAudioFocus(new AudioFocusRequest.Builder(durationHint)
			                             .setOnAudioFocusChangeListenerInt(l, null)
			                             .setAudioAttributes(new AudioAttributes.Builder().setInternalLegacyStreamType(streamType).build())
			                             .build());
		} catch (IllegalArgumentException e) {
			Log.e(TAG, "Audio focus request denied due to ", e);
			return AUDIOFOCUS_REQUEST_FAILED;
		}
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public int requestAudioFocus(AudioFocusRequest focusRequest) {
		if (focusRequest == null) {
			throw new NullPointerException("Illegal null AudioFocusRequest");
		}
		ATLLoadedApp app = app();
		int sdk;
		try {
			sdk = context.getApplicationInfo().targetSdkVersion;
		} catch (NullPointerException e) {
			sdk = Build.VERSION.SDK_INT;
		}
		Handler fallback = handler;
		if (fallback == null && app.main_looper != null)
			fallback = new Handler(app.main_looper);
		return ATLAudioFocus.request(app, focusRequest, fallback, sdk);
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	@Deprecated
	public int abandonAudioFocus(OnAudioFocusChangeListener l) {
		return ATLAudioFocus.abandon(app(), l);
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public int abandonAudioFocusRequest(AudioFocusRequest focusRequest) {
		if (focusRequest == null) {
			throw new IllegalArgumentException("Illegal null AudioFocusRequest");
		}
		return abandonAudioFocus(focusRequest.getOnAudioFocusChangeListener());
	}

	public boolean isWiredHeadsetOn() {
		return false;
	}

	public boolean isStreamMute(int streamType) {
		return false;
	}

	public boolean isMusicActive() {
		return AudioTrack.anyPlaying() || SoundPool.isMusicActive();
	}

	public void setSpeakerphoneOn(boolean on) {}

	public boolean isSpeakerphoneOn() {
		return false;
	}

	public void setBluetoothScoOn(boolean on) {}

	public boolean isBluetoothScoOn() {
		return false;
	}

	public void stopBluetoothSco() {}

	public void setMode(int mode) {}

	public int getMode() {
		return /*MODE_NORMAL*/ 0;
	}

	public boolean isMicrophoneMute() {
		return false;
	}

	public void setMicrophoneMute(boolean on) {
		System.out.println("AudioManager.setMicrophoneMute(" + on + ")");
	}
	public void unloadSoundEffects() {}

	public int generateAudioSessionId() {
		return newSessionId();
	}

	// AudioSystem.newAudioSessionId's: a unique id whose use bits say "session"
	static int newSessionId() {
		return last_session.addAndGet(8) | 1;
	}

	public AudioDeviceInfo[] getDevices(int mode) {
		return new AudioDeviceInfo[0];
	}

	public void registerAudioDeviceCallback(AudioDeviceCallback callback, Handler handler) {}

	public void unregisterAudioDeviceCallback(AudioDeviceCallback callback) {}

	public void playSoundEffect(int effectType) {}
}
