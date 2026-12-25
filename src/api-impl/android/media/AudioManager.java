/*
 * Portions Copyright (C) 2006, 2007 The Android Open Source Project, from
 * media/java/android/media/AudioManager.java, media/java/android/media/AudioSystem.java,
 * services/core/java/com/android/server/audio/AudioService.java and
 * packages/SettingsProvider/src/com/android/providers/settings/DatabaseHelper.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. The rest is ours, MIT.
 */
package android.media;

import android.atl.ATLAudioFocus;
import android.atl.ATLLoadedApp;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One host output level stands behind every stream, scaled to the stream's own range
 * (:=general-todo::ATL-334=:).
 */
public class AudioManager {
	private static final String TAG = "AudioManager";

	/* Copyright (C) 2007 The Android Open Source Project */
	public static final String ACTION_AUDIO_BECOMING_NOISY = "android.media.AUDIO_BECOMING_NOISY";
	public static final String RINGER_MODE_CHANGED_ACTION = "android.media.RINGER_MODE_CHANGED";
	/** @hide */
	public static final String INTERNAL_RINGER_MODE_CHANGED_ACTION = "android.media.INTERNAL_RINGER_MODE_CHANGED_ACTION";
	public static final String EXTRA_RINGER_MODE = "android.media.EXTRA_RINGER_MODE";
	/** @hide */
	public static final String VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION";
	/** @hide */
	public static final String STREAM_DEVICES_CHANGED_ACTION = "android.media.STREAM_DEVICES_CHANGED_ACTION";
	/** @hide */
	public static final String EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE";
	/** @hide */
	public static final String EXTRA_VOLUME_STREAM_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE";

	public static final int STREAM_VOICE_CALL = 0;
	public static final int STREAM_SYSTEM = 1;
	public static final int STREAM_RING = 2;
	public static final int STREAM_MUSIC = 3;
	public static final int STREAM_ALARM = 4;
	public static final int STREAM_NOTIFICATION = 5;
	/** @hide */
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
	/** @hide */
	public static final int FLAG_SHOW_UI_WARNINGS = 1 << 10;

	public static final int RINGER_MODE_SILENT = 0;
	public static final int RINGER_MODE_VIBRATE = 1;
	public static final int RINGER_MODE_NORMAL = 2;

	public static final int MODE_INVALID = -2;
	public static final int MODE_CURRENT = -1;
	public static final int MODE_NORMAL = 0;
	public static final int MODE_RINGTONE = 1;
	public static final int MODE_IN_CALL = 2;
	public static final int MODE_IN_COMMUNICATION = 3;

	public static final int AUDIO_SESSION_ID_GENERATE = 0;
	public static final int ERROR = -1;

	public static final int AUDIOFOCUS_NONE = 0;
	public static final int AUDIOFOCUS_GAIN = 1;
	public static final int AUDIOFOCUS_GAIN_TRANSIENT = 2;
	public static final int AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK = 3;
	public static final int AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE = 4;
	public static final int AUDIOFOCUS_LOSS = -1 * AUDIOFOCUS_GAIN;
	public static final int AUDIOFOCUS_LOSS_TRANSIENT = -1 * AUDIOFOCUS_GAIN_TRANSIENT;
	public static final int AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK = -1 * AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK;

	public static final int AUDIOFOCUS_REQUEST_FAILED = 0;
	public static final int AUDIOFOCUS_REQUEST_GRANTED = 1;
	public static final int AUDIOFOCUS_REQUEST_DELAYED = 2;

	/** @hide */
	public static final int AUDIOFOCUS_FLAG_DELAY_OK = 0x1 << 0;
	/** @hide */
	public static final int AUDIOFOCUS_FLAG_PAUSES_ON_DUCKABLE_LOSS = 0x1 << 1;
	/** @hide */
	public static final int AUDIOFOCUS_FLAG_LOCK = 0x1 << 2;

	public static final int GET_DEVICES_INPUTS = 0x0001;
	public static final int GET_DEVICES_OUTPUTS = 0x0002;
	public static final int GET_DEVICES_ALL = GET_DEVICES_OUTPUTS | GET_DEVICES_INPUTS;

	public static final String PROPERTY_OUTPUT_SAMPLE_RATE = "android.media.property.OUTPUT_SAMPLE_RATE";
	public static final String PROPERTY_OUTPUT_FRAMES_PER_BUFFER = "android.media.property.OUTPUT_FRAMES_PER_BUFFER";

	/* Copyright (C) 2006 The Android Open Source Project: AudioService's MAX_STREAM_VOLUME and
	 * MIN_STREAM_VOLUME, by stream type */
	private static final int[] MAX_STREAM_VOLUME = {5, 7, 7, 15, 7, 7, 15, 7, 15, 15, 15};
	private static final int[] MIN_STREAM_VOLUME = {1, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1};
	/* Copyright (C) 2007 The Android Open Source Project: DatabaseHelper's default for MODE_RINGER_STREAMS_AFFECTED */
	private static final int RINGER_MODE_AFFECTED_STREAMS = (1 << STREAM_RING) | (1 << STREAM_NOTIFICATION) | (1 << STREAM_SYSTEM) | (1 << STREAM_SYSTEM_ENFORCED);

	private static final int UNIQUE_ID_USE_SESSION = 1; // audio_unique_id_use_t, an id's low 3 bits
	private static final AtomicInteger next_session = new AtomicInteger(1);

	private final Context context;
	private final Looper maker_looper = Looper.myLooper();

	static native float nativeVolume();
	static native void nativeSetVolume(float level);
	static native int nativeOutputRate();
	static native int nativeOutputFramesPerBuffer();

	public interface OnAudioFocusChangeListener {
		void onAudioFocusChange(int focusChange);
	}

	/** @hide */
	public AudioManager() {
		this(null);
	}

	/** @hide */
	public AudioManager(Context context) {
		this.context = context;
	}

	private ATLLoadedApp app() {
		ATLLoadedApp app = context != null ? context.atl_process_app() : null;
		return app != null ? app : ATLLoadedApp.ofCurrentThreadOrThrow();
	}

	/* Copyright (C) 2006 The Android Open Source Project: AudioService's checks */
	private static void ensureValidStreamType(int streamType) {
		if (streamType < 0 || streamType >= MAX_STREAM_VOLUME.length)
			throw new IllegalArgumentException("Bad stream type " + streamType);
	}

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

	private static int clamp(int streamType, int index) {
		return Math.max(MIN_STREAM_VOLUME[streamType], Math.min(index, MAX_STREAM_VOLUME[streamType]));
	}

	public int getStreamVolume(int streamType) {
		ensureValidStreamType(streamType);
		return clamp(streamType, Math.round(nativeVolume() * MAX_STREAM_VOLUME[streamType]));
	}

	/** @hide */
	public int getLastAudibleStreamVolume(int streamType) {
		return getStreamVolume(streamType);
	}

	/** Moves every stream; the host shows no volume UI and plays no sound for flags. */
	public void setStreamVolume(int streamType, int index, int flags) {
		ensureValidStreamType(streamType);
		nativeSetVolume((float)clamp(streamType, index) / MAX_STREAM_VOLUME[streamType]);
	}

	/** The mute directions change nothing (:=general-todo::ATL-334=:). */
	public void adjustStreamVolume(int streamType, int direction, int flags) {
		ensureValidDirection(direction);
		ensureValidStreamType(streamType);
		if (direction == ADJUST_RAISE || direction == ADJUST_LOWER)
			setStreamVolume(streamType, getStreamVolume(streamType) + direction, flags);
	}

	public void adjustVolume(int direction, int flags) {
		adjustSuggestedStreamVolume(direction, USE_DEFAULT_STREAM_TYPE, flags);
	}

	public void adjustSuggestedStreamVolume(int direction, int suggestedStreamType, int flags) {
		adjustStreamVolume(suggestedStreamType == USE_DEFAULT_STREAM_TYPE ? STREAM_MUSIC : suggestedStreamType, direction, flags);
	}

	public boolean isStreamMute(int streamType) {
		ensureValidStreamType(streamType);
		return false;
	}

	public int getRingerMode() {
		return RINGER_MODE_NORMAL;
	}

	/** @hide */
	public int getRingerModeInternal() {
		return getRingerMode();
	}

	/** @hide */
	public boolean isStreamAffectedByRingerMode(int streamType) {
		return (RINGER_MODE_AFFECTED_STREAMS & (1 << streamType)) != 0;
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

	static int newSessionId() {
		return next_session.getAndIncrement() << 3 | UNIQUE_ID_USE_SESSION;
	}

	public int generateAudioSessionId() {
		return newSessionId();
	}

	public boolean isMusicActive() {
		return AudioTrack.anyPlaying() || SoundPool.isMusicActive() || MediaPlayer.isMusicActive();
	}

	/* Copyright (C) 2007 The Android Open Source Project: both requestAudioFocus and the abandons */
	public int requestAudioFocus(OnAudioFocusChangeListener l, int streamType, int durationHint) {
		int status = AUDIOFOCUS_REQUEST_FAILED;
		try {
			status = requestAudioFocus(new AudioFocusRequest.Builder(durationHint)
			                               .setOnAudioFocusChangeListenerInt(l, null)
			                               .setAudioAttributes(new AudioAttributes.Builder().setInternalLegacyStreamType(streamType).build())
			                               .build());
		} catch (IllegalArgumentException e) {
			Log.e(TAG, "Audio focus request denied due to ", e);
		}
		return status;
	}

	public int requestAudioFocus(AudioFocusRequest focusRequest) {
		if (focusRequest == null)
			throw new NullPointerException("Illegal null AudioFocusRequest");
		ATLLoadedApp app = app();
		int sdk = app.pkg.applicationInfo.targetSdkVersion;
		return ATLAudioFocus.request(app, focusRequest, listenerHandler(app), sdk);
	}

	/* Copyright (C) 2007 The Android Open Source Project: ServiceEventHandlerDelegate's choice */
	private Handler listenerHandler(ATLLoadedApp app) {
		Looper looper = maker_looper;
		if (looper == null)
			looper = Looper.getMainLooper();
		if (looper == null)
			looper = app.main_looper;
		return looper != null ? new Handler(looper) : null;
	}

	public int abandonAudioFocusRequest(AudioFocusRequest focusRequest) {
		if (focusRequest == null)
			throw new IllegalArgumentException("Illegal null AudioFocusRequest");
		return abandonAudioFocus(focusRequest.getOnAudioFocusChangeListener());
	}

	public int abandonAudioFocus(OnAudioFocusChangeListener l) {
		return ATLAudioFocus.abandon(app(), l);
	}

	// The host's route, capture and call state aren't read or changed (:=general-todo::ATL-335=:).

	/* Copyright (C) 2007 The Android Open Source Project: the constants and signatures from here on */
	public static final String ACTION_HEADSET_PLUG = "android.intent.action.HEADSET_PLUG";
	public static final String ACTION_HDMI_AUDIO_PLUG = "android.media.action.HDMI_AUDIO_PLUG";
	public static final String EXTRA_AUDIO_PLUG_STATE = "android.media.extra.AUDIO_PLUG_STATE";
	public static final String EXTRA_MAX_CHANNEL_COUNT = "android.media.extra.MAX_CHANNEL_COUNT";
	public static final String EXTRA_ENCODINGS = "android.media.extra.ENCODINGS";

	public void setSpeakerphoneOn(boolean on) {}

	public boolean isSpeakerphoneOn() {
		return false;
	}

	@Deprecated
	public static final String ACTION_SCO_AUDIO_STATE_CHANGED = "android.media.SCO_AUDIO_STATE_CHANGED";
	public static final String ACTION_SCO_AUDIO_STATE_UPDATED = "android.media.ACTION_SCO_AUDIO_STATE_UPDATED";
	public static final String EXTRA_SCO_AUDIO_STATE = "android.media.extra.SCO_AUDIO_STATE";
	public static final String EXTRA_SCO_AUDIO_PREVIOUS_STATE = "android.media.extra.SCO_AUDIO_PREVIOUS_STATE";
	public static final int SCO_AUDIO_STATE_DISCONNECTED = 0;
	public static final int SCO_AUDIO_STATE_CONNECTED = 1;
	public static final int SCO_AUDIO_STATE_CONNECTING = 2;
	public static final int SCO_AUDIO_STATE_ERROR = -1;

	public boolean isBluetoothScoAvailableOffCall() {
		return false;
	}

	public void startBluetoothSco() {}

	public void stopBluetoothSco() {}

	public void setBluetoothScoOn(boolean on) {}

	public boolean isBluetoothScoOn() {
		return false;
	}

	@Deprecated
	public void setBluetoothA2dpOn(boolean on) {}

	public boolean isBluetoothA2dpOn() {
		return false;
	}

	@Deprecated
	public void setWiredHeadsetOn(boolean on) {}

	public boolean isWiredHeadsetOn() {
		return false;
	}

	public void setMicrophoneMute(boolean on) {}

	public boolean isMicrophoneMute() {
		return false;
	}

	public static final String ACTION_MICROPHONE_MUTE_CHANGED = "android.media.action.MICROPHONE_MUTE_CHANGED";
	public static final String ACTION_SPEAKERPHONE_STATE_CHANGED = "android.media.action.SPEAKERPHONE_STATE_CHANGED";

	public void setMode(int mode) {}

	public int getMode() {
		return MODE_NORMAL;
	}

	@Deprecated
	public static final int ROUTE_EARPIECE = 1 << 0;
	@Deprecated
	public static final int ROUTE_SPEAKER = 1 << 1;
	@Deprecated
	public static final int ROUTE_BLUETOOTH = 1 << 2;
	@Deprecated
	public static final int ROUTE_BLUETOOTH_SCO = 1 << 2;
	@Deprecated
	public static final int ROUTE_HEADSET = 1 << 3;
	@Deprecated
	public static final int ROUTE_BLUETOOTH_A2DP = 1 << 4;
	@Deprecated
	public static final int ROUTE_ALL = 0xFFFFFFFF;

	@Deprecated
	public void setRouting(int mode, int routes, int mask) {}

	@Deprecated
	public int getRouting(int mode) {
		return -1;
	}

	public static final int FX_KEY_CLICK = 0;
	public static final int FX_FOCUS_NAVIGATION_UP = 1;
	public static final int FX_FOCUS_NAVIGATION_DOWN = 2;
	public static final int FX_FOCUS_NAVIGATION_LEFT = 3;
	public static final int FX_FOCUS_NAVIGATION_RIGHT = 4;
	public static final int FX_KEYPRESS_STANDARD = 5;
	public static final int FX_KEYPRESS_SPACEBAR = 6;
	public static final int FX_KEYPRESS_DELETE = 7;
	public static final int FX_KEYPRESS_RETURN = 8;
	public static final int FX_KEYPRESS_INVALID = 9;

	public void playSoundEffect(int effectType) {}

	public void playSoundEffect(int effectType, float volume) {}

	public void loadSoundEffects() {}

	public void unloadSoundEffects() {}

	public AudioDeviceInfo[] getDevices(int flags) {
		return new AudioDeviceInfo[0];
	}

	/** The callback is never called. */
	public void registerAudioDeviceCallback(AudioDeviceCallback callback, Handler handler) {}

	public void unregisterAudioDeviceCallback(AudioDeviceCallback callback) {}
}
