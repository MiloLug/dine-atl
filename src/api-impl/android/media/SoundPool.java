/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from
 * media/java/android/media/SoundPool.java and media/jni/soundpool/SoundPool.cpp at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
package android.media;

import android.atl.ATLLoadedApp;
import android.atl.ATLMediaSource;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.Handler;
import android.os.Looper;
import android.util.AndroidRuntimeException;
import android.util.Log;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;

public class SoundPool {
	private static final String TAG = "SoundPool";

	private static final int MAX_CHANNELS = 32;
	private static final int IDLE_PRIORITY = -1;
	/** The load statuses of SoundPool.cpp: a sample gone before its decode, and a decode that failed. */
	private static final int STATUS_UNLOADED = -1;
	private static final int STATUS_UNKNOWN_ERROR = Integer.MIN_VALUE;

	/** native_state's; android_media_SoundPool.c checks the values. */
	private static final int STATE_LOADING = 0;
	private static final int STATE_LOADED = 1;

	/** Every pool of every app, not released; guarded by itself. */
	private static final ArrayList<WeakReference<SoundPool>> sPools = new ArrayList<>();
	/** The loads whose end wasn't told yet, by their keys; guarded by itself, after a pool's mLock. */
	private static final HashMap<Long, Load> sLoads = new HashMap<>();
	private static long sNextKey = 1;

	private static final class Load {
		final WeakReference<SoundPool> pool;
		final WeakReference<ATLLoadedApp> app;
		final int sampleId;

		Load(SoundPool pool, int sampleId) {
			this.pool = new WeakReference<>(pool);
			this.app = pool.mApp;
			this.sampleId = sampleId;
		}
	}

	private static final class Sample {
		long key;
		long sound;

		/** Knows the decode's end before hostLoaded, which waits for the main thread. */
		int state() {
			return native_state(sound);
		}
	}

	/** SoundChannel: one voice at a time. */
	private static final class Channel {
		long voice;
		int streamId;
		int sampleId = -1;
		int priority = IDLE_PRIORITY;
		boolean paused;
		boolean autoPaused;
	}

	private final AudioAttributes mAttributes;
	private final WeakReference<ATLLoadedApp> mApp = new WeakReference<>(ATLLoadedApp.ofCurrentThread());
	private volatile boolean mStarted;
	private volatile boolean mReleased;

	private final Object mLock = new Object();
	// guarded by mLock
	private final HashMap<Integer, Sample> mSamples = new HashMap<>();
	/** Lowest priority first, the ones that ended last in front. */
	private final ArrayList<Channel> mChannels = new ArrayList<>();
	private int mNextSampleId;
	private int mNextStreamId;
	private Handler mEventHandler;
	private OnLoadCompleteListener mOnLoadCompleteListener;

	/* Copyright (C) 2007 The Android Open Source Project */
	public SoundPool(int maxStreams, int streamType, int srcQuality) {
		this(maxStreams, new AudioAttributes.Builder().setLegacyStreamType(streamType).build());
	}

	private SoundPool(int maxStreams, AudioAttributes attributes) {
		mAttributes = attributes;
		for (int i = 0; i < Math.max(1, Math.min(maxStreams, MAX_CHANNELS)); i++)
			mChannels.add(new Channel());
		synchronized (sPools) {
			sPools.removeIf(pool -> pool.get() == null);
			sPools.add(new WeakReference<>(this));
		}
	}

	/** Whether any app's pool plays on the music stream. */
	static boolean isMusicActive() {
		for (SoundPool pool : pools()) {
			if (AudioAttributes.toLegacyStreamType(pool.mAttributes) == AudioManager.STREAM_MUSIC && pool.sounds())
				return true;
		}
		return false;
	}

	/** Whether app has a pool that has played: its voices can't be ducked. */
	public static boolean atlStarted(ATLLoadedApp app) {
		for (SoundPool pool : pools()) {
			if (pool.mApp.get() == app && pool.mStarted && !pool.mReleased)
				return true;
		}
		return false;
	}

	private static ArrayList<SoundPool> pools() {
		ArrayList<SoundPool> pools = new ArrayList<>();
		synchronized (sPools) {
			for (WeakReference<SoundPool> reference : sPools) {
				SoundPool pool = reference.get();
				if (pool != null)
					pools.add(pool);
			}
		}
		return pools;
	}

	private boolean sounds() {
		synchronized (mLock) {
			for (Channel channel : mChannels) {
				if (channel.voice != 0 && !channel.paused && native_active(channel.voice))
					return true;
			}
			return false;
		}
	}

	public final void release() {
		synchronized (mLock) {
			mReleased = true;
			for (Channel channel : new ArrayList<>(mChannels))
				stop(channel);
			for (Sample sample : mSamples.values())
				unload(sample);
			mSamples.clear();
		}
		synchronized (sPools) {
			// a cleared reference, as in finalize, is no pool's any more
			sPools.removeIf(pool -> pool.get() == this || pool.get() == null);
		}
	}

	protected void finalize() {
		release();
	}

	public int load(String path, int priority) {
		try (FileInputStream readable = new FileInputStream(path)) {
			synchronized (mLock) {
				return load(path);
			}
		} catch (IOException e) {
			Log.e(TAG, "error loading " + path);
			return 0;
		}
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public int load(Context context, int resId, int priority) {
		AssetFileDescriptor afd = context.getResources().openRawResourceFd(resId);
		int id = 0;
		if (afd != null) {
			id = load(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength(), priority);
			try {
				afd.close();
			} catch (IOException ex) {
			}
		}
		return id;
	}

	public int load(AssetFileDescriptor afd, int priority) {
		if (afd != null) {
			long len = afd.getLength();
			if (len < 0) {
				throw new AndroidRuntimeException("no length for fd");
			}
			return load(afd.getFileDescriptor(), afd.getStartOffset(), len, priority);
		} else {
			return 0;
		}
	}

	public int load(FileDescriptor fd, long offset, long length, int priority) {
		ATLMediaSource source = null;
		String path = null;
		try {
			source = ATLMediaSource.of(fd, offset, length);
			path = source.open();
		} catch (IOException e) {
			Log.e(TAG, "error loading a descriptor", e);
		}
		try {
			synchronized (mLock) {
				return load(path);
			}
		} finally {
			if (source != null)
				source.close();
		}
	}

	/**
	 * Under mLock, which hostLoaded takes too: the load's end may come before native_load
	 * returned, and the listener may play the sample at once. A null path is a load that failed.
	 */
	private int load(String path) {
		if (mReleased)
			return 0;
		int id = ++mNextSampleId;
		Sample sample = new Sample();
		mSamples.put(id, sample);
		if (path != null) {
			synchronized (sLoads) {
				sample.key = sNextKey++;
				sLoads.put(sample.key, new Load(this, id));
			}
			sample.sound = native_load(path, sample.key);
		}
		if (sample.sound == 0) {
			forget(sample.key);
			postLoaded(id, STATUS_UNKNOWN_ERROR);
		}
		return id;
	}

	/** From C, at the end of app: its main thread, which hears of the loads' ends, is gone. */
	private static void atlAppEnded(ATLLoadedApp app) {
		synchronized (sLoads) {
			sLoads.values().removeIf(load -> load.app.get() == app);
		}
	}

	private static Load forget(long key) {
		synchronized (sLoads) {
			return sLoads.remove(key);
		}
	}

	/** From C, on the main thread of the app that loaded. */
	private static void hostLoaded(long key, boolean ok) {
		Load load;
		synchronized (sLoads) {
			load = sLoads.get(key);
		}
		SoundPool pool = load != null ? load.pool.get() : null;
		if (pool == null) {
			forget(key);
			return;
		}
		synchronized (pool.mLock) {
			if (forget(key) != null) // else an unload told it
				pool.postLoaded(load.sampleId, ok ? 0 : STATUS_UNKNOWN_ERROR);
		}
	}

	/** Under mLock. */
	private void postLoaded(int sampleId, int status) {
		if (mEventHandler == null)
			return;
		mEventHandler.post(() -> {
			OnLoadCompleteListener listener;
			synchronized (mLock) {
				listener = mOnLoadCompleteListener;
			}
			if (listener != null)
				listener.onLoadComplete(this, sampleId, status);
		});
	}

	public final boolean unload(int soundID) {
		synchronized (mLock) {
			Sample sample = mSamples.remove(soundID);
			if (sample == null)
				return false;
			if (forget(sample.key) != null) {
				int state = sample.state();
				postLoaded(soundID, state == STATE_LOADING ? STATUS_UNLOADED : state == STATE_LOADED ? 0 : STATUS_UNKNOWN_ERROR);
			}
			unload(sample);
			return true;
		}
	}

	/** Under mLock. */
	private void unload(Sample sample) {
		forget(sample.key);
		if (sample.sound != 0)
			native_unload(sample.sound);
		sample.sound = 0;
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public final int play(int soundID, float leftVolume, float rightVolume, int priority, int loop, float rate) {
		synchronized (mLock) {
			mStarted = true; // AOSP's pool starts its player before it looks for the sample
			Sample sample = mSamples.get(soundID);
			if (mReleased || sample == null || sample.sound == 0 || sample.state() != STATE_LOADED) {
				Log.w(TAG, "  sample " + soundID + " not READY");
				return 0;
			}
			Channel channel = allocateChannel(priority, soundID);
			if (channel == null)
				return 0;
			if (channel.voice != 0)
				native_stop(channel.voice);
			boolean inRange = inRange(leftVolume, rightVolume);
			channel.voice = native_play(sample.sound, inRange ? leftVolume : 1, inRange ? rightVolume : 1, Math.max(loop, -1), clampRate(rate));
			channel.sampleId = soundID;
			channel.paused = false;
			channel.autoPaused = false;
			channel.streamId = ++mNextStreamId;
			if (channel.voice == 0) // AOSP's stream has its id also without a track
				idle(channel);
			return channel.streamId;
		}
	}

	private Channel allocateChannel(int priority, int soundID) {
		for (Channel channel : new ArrayList<>(mChannels)) {
			if (channel.voice != 0 && !native_active(channel.voice))
				stop(channel);
		}
		Channel found = null;
		for (Channel channel : mChannels) {
			if (channel.sampleId == soundID && channel.voice == 0) {
				found = channel;
				break;
			}
		}
		if (found == null && priority >= mChannels.get(0).priority)
			found = mChannels.get(0);
		if (found == null)
			return null;
		mChannels.remove(found);
		found.priority = priority;
		int at = 0;
		while (at < mChannels.size() && priority >= mChannels.get(at).priority)
			at++;
		mChannels.add(at, found);
		return found;
	}

	/** SoundChannel::stop: a stopped or ended channel is the first one taken next. */
	private void stop(Channel channel) {
		if (channel.voice == 0)
			return;
		native_stop(channel.voice);
		channel.voice = 0;
		idle(channel);
	}

	private void idle(Channel channel) {
		channel.priority = IDLE_PRIORITY;
		mChannels.remove(channel);
		mChannels.add(0, channel);
	}

	/** Null when the stream isn't there or was stopped. */
	private Channel findChannel(int streamID) {
		for (Channel channel : mChannels) {
			if (channel.voice != 0 && channel.streamId == streamID)
				return channel;
		}
		return null;
	}

	public final void pause(int streamID) {
		synchronized (mLock) {
			Channel channel = findChannel(streamID);
			if (channel != null && !channel.paused) {
				channel.paused = true;
				native_pause(channel.voice);
			}
		}
	}

	public final void resume(int streamID) {
		synchronized (mLock) {
			Channel channel = findChannel(streamID);
			if (channel != null)
				resume(channel);
		}
	}

	private void resume(Channel channel) {
		if (!channel.paused)
			return;
		channel.paused = false;
		channel.autoPaused = false;
		native_resume(channel.voice);
	}

	public final void autoPause() {
		synchronized (mLock) {
			for (Channel channel : mChannels) {
				if (channel.voice != 0 && !channel.paused) {
					channel.paused = true;
					channel.autoPaused = true;
					native_pause(channel.voice);
				}
			}
		}
	}

	public final void autoResume() {
		synchronized (mLock) {
			for (Channel channel : mChannels) {
				if (channel.voice != 0 && channel.autoPaused)
					resume(channel);
			}
		}
	}

	public final void stop(int streamID) {
		synchronized (mLock) {
			Channel channel = findChannel(streamID);
			if (channel != null)
				stop(channel);
		}
	}

	public final void setVolume(int streamID, float leftVolume, float rightVolume) {
		synchronized (mLock) {
			Channel channel = findChannel(streamID);
			if (channel != null && inRange(leftVolume, rightVolume))
				native_gain(channel.voice, leftVolume, rightVolume);
		}
	}

	public void setVolume(int streamID, float volume) {
		setVolume(streamID, volume, volume);
	}

	public final void setPriority(int streamID, int priority) {
		synchronized (mLock) {
			Channel channel = findChannel(streamID);
			if (channel != null)
				channel.priority = priority;
		}
	}

	public final void setLoop(int streamID, int loop) {
		synchronized (mLock) {
			Channel channel = findChannel(streamID);
			if (channel != null && loop >= -1)
				native_loops(channel.voice, loop);
		}
	}

	public final void setRate(int streamID, float rate) {
		synchronized (mLock) {
			Channel channel = findChannel(streamID);
			if (channel != null)
				native_rate(channel.voice, clampRate(rate));
		}
	}

	/** AudioTrack.cpp's check in setVolume, which leaves the volume as it was; false for NaN. */
	private static boolean inRange(float left, float right) {
		return left >= 0 && left <= 1 && right >= 0 && right <= 1;
	}

	private static float clampRate(float rate) {
		return rate >= 0.5f ? Math.min(rate, 2) : 0.5f;
	}

	public interface OnLoadCompleteListener {
		void onLoadComplete(SoundPool soundPool, int sampleId, int status);
	}

	public void setOnLoadCompleteListener(OnLoadCompleteListener listener) {
		Looper looper = Looper.myLooper();
		if (looper == null)
			looper = Looper.getMainLooper();
		synchronized (mLock) {
			mEventHandler = listener != null && looper != null ? new Handler(looper) : null;
			mOnLoadCompleteListener = listener;
		}
	}

	/* Copyright (C) 2014 The Android Open Source Project */
	public static class Builder {
		private int mMaxStreams = 1;
		private AudioAttributes mAudioAttributes;

		public Builder() {
		}

		public Builder setMaxStreams(int maxStreams) throws IllegalArgumentException {
			if (maxStreams <= 0) {
				throw new IllegalArgumentException(
						"Strictly positive value required for the maximum number of streams");
			}
			mMaxStreams = maxStreams;
			return this;
		}

		public Builder setAudioAttributes(AudioAttributes attributes)
				throws IllegalArgumentException {
			if (attributes == null) {
				throw new IllegalArgumentException("Invalid null AudioAttributes");
			}
			mAudioAttributes = attributes;
			return this;
		}

		public SoundPool build() {
			if (mAudioAttributes == null) {
				mAudioAttributes = new AudioAttributes.Builder()
						.setUsage(AudioAttributes.USAGE_MEDIA).build();
			}
			return new SoundPool(mMaxStreams, mAudioAttributes);
		}
	}

	private static native long native_load(String path, long key);
	private static native int native_state(long sound);
	private static native void native_unload(long sound);
	private static native long native_play(long sound, float left, float right, int loops, float rate);
	private static native void native_stop(long voice);
	private static native void native_pause(long voice);
	private static native void native_resume(long voice);
	private static native void native_gain(long voice, float left, float right);
	private static native void native_rate(long voice, float rate);
	private static native void native_loops(long voice, int loops);
	private static native boolean native_active(long voice);
}
