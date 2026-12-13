/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from frameworks/base
 * media/java/android/media/SoundPool.java and media/jni/soundpool/SoundPool.cpp and
 * SoundPoolThread.cpp at android-security-10.0.0_r75, Apache License 2.0; see doc/AOSP.md.
 */
package android.media;

import android.atl.ATLLoadedApp;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.system.ErrnoException;
import android.system.Os;
import android.util.AndroidRuntimeException;
import android.util.Log;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/* AOSP 10's SoundPool over media_service.h, which decodes the samples and plays the voices: the
 * sample and channel ids, SoundPool.cpp's channel list (priority stealing, a sample's own idle
 * channel first) and its states are kept here. A voice that ended frees its channel at the next
 * call, where AOSP's callback thread frees it at once. A load's end goes through the app's main
 * thread to the listener's Looper, where AOSP's decode thread posts it straight there. */
public class SoundPool {
	/* Copyright (C) 2007 The Android Open Source Project */
	private static final String TAG = "SoundPool";
	private static final int SAMPLE_LOADED = 1;
	private static final int IDLE_PRIORITY = -1;
	private static final int MAX_CHANNELS = 32;
	// SoundPool.cpp's status for a file it can't decode (UNKNOWN_ERROR)
	private static final int ERROR_DECODE = Integer.MIN_VALUE;

	private static final int IDLE = 0;
	private static final int PAUSED = 1;
	private static final int PLAYING = 2;

	// media_service_sound_state's
	private static final int SOUND_LOADED = 1;

	// loads whose end is due, by key: a load's end comes as hostLoaded(key)
	private static final AtomicLong last_key = new AtomicLong();
	private static final Map<Long, Load> loads = new ConcurrentHashMap<>();
	// pools of STREAM_MUSIC, for AudioManager.isMusicActive
	private static final Map<SoundPool, Boolean> music_pools = Collections.synchronizedMap(new WeakHashMap<>());
	// pools that played, by their app (AOSP's started players: baseStart at play, until release)
	private static final Map<SoundPool, ATLLoadedApp> started_pools = Collections.synchronizedMap(new WeakHashMap<>());

	private static final class Load {
		final WeakReference<SoundPool> pool;
		final int sampleId;

		Load(SoundPool pool, int sampleId) {
			this.pool = new WeakReference<>(pool);
			this.sampleId = sampleId;
		}
	}

	private static final class Sample {
		final long sound;
		final long key;

		Sample(long sound, long key) {
			this.sound = sound;
			this.key = key;
		}
	}

	private static final class Channel {
		long voice; // while it plays or is paused
		int state = IDLE;
		int sampleId;
		int channelId;
		int prevSampleId = -1;
		int priority = IDLE_PRIORITY;
		boolean autoPaused;
	}

	private final Object mLock = new Object();
	private final AudioAttributes mAttributes;
	private final ATLLoadedApp mApp; // the constructing thread's
	private EventHandler mEventHandler;
	private OnLoadCompleteListener mOnLoadCompleteListener;
	// what follows, under mLock
	private boolean mReleased;
	private int mNextSampleId;
	private int mNextChannelId;
	private final Map<Integer, Sample> mSamples = new java.util.HashMap<>();
	private final Channel[] mChannelPool;
	private final List<Channel> mChannels = new ArrayList<>(); // SoundPool.cpp's list: by priority, idle in front

	public interface OnLoadCompleteListener {
		public void onLoadComplete(SoundPool soundPool, int sampleId, int status);
	}

	public SoundPool(int maxStreams, int streamType, int srcQuality) {
		this(maxStreams, new AudioAttributes.Builder().setInternalLegacyStreamType(streamType).build());
	}

	private SoundPool(int maxStreams, AudioAttributes attributes) {
		mApp = ATLLoadedApp.ofCurrentThread();
		mAttributes = attributes;
		int channels = Math.max(1, Math.min(MAX_CHANNELS, maxStreams));
		if (channels != maxStreams)
			Log.w(TAG, "App requested " + maxStreams + " channels");
		mChannelPool = new Channel[channels];
		for (int i = 0; i < channels; i++) {
			mChannelPool[i] = new Channel();
			mChannels.add(mChannelPool[i]);
		}
		if (AudioAttributes.toLegacyStreamType(attributes) == AudioManager.STREAM_MUSIC)
			music_pools.put(this, true);
	}

	public final void release() {
		synchronized (mLock) {
			if (mReleased)
				return;
			mReleased = true;
			for (Channel channel : mChannelPool)
				endVoice(channel);
			for (Sample sample : mSamples.values())
				unloadSample(sample);
			mSamples.clear();
		}
		music_pools.remove(this);
		started_pools.remove(this);
	}

	@Override
	protected void finalize() {
		release();
	}

	public int load(String path, int priority) {
		File file = new File(path);
		if (!file.canRead()) {
			Log.e(TAG, "error loading " + path);
			return 0;
		}
		return loadFile(path);
	}

	public int load(Context context, int resId, int priority) {
		AssetFileDescriptor afd = context.getResources().openRawResourceFd(resId);
		int id = 0;
		if (afd != null) {
			id = _load(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
			try {
				afd.close();
			} catch (IOException ex) {
			}
		}
		return id;
	}

	public int load(AssetFileDescriptor afd, int priority) {
		if (afd == null)
			return 0;
		long len = afd.getLength();
		if (len < 0)
			throw new AndroidRuntimeException("no length for fd");
		return _load(afd.getFileDescriptor(), afd.getStartOffset(), len);
	}

	public int load(FileDescriptor fd, long offset, long length, int priority) {
		return _load(fd, offset, length);
	}

	// the slot decodes files: the bytes go to a copy in the app's cache dir for the load
	private int _load(FileDescriptor fd, long offset, long length) {
		File copy;
		try {
			File dir = new File(ATLLoadedApp.ofCurrentThreadOrThrow().dataDir(), "cache");
			dir.mkdirs();
			copy = File.createTempFile("soundpool", null, dir);
		} catch (IOException e) {
			Log.e(TAG, "error loading " + fd + ": " + e);
			return 0;
		}
		try (FileOutputStream out = new FileOutputStream(copy)) {
			byte[] buffer = new byte[65536];
			for (long done = 0; done < length;) {
				int n = Os.pread(fd, buffer, 0, (int)Math.min(buffer.length, length - done), offset + done);
				if (n <= 0)
					break;
				out.write(buffer, 0, n);
				done += n;
			}
		} catch (IOException | ErrnoException e) {
			Log.e(TAG, "error loading " + fd + ": " + e);
			copy.delete();
			return 0;
		}
		try {
			return loadFile(copy.getPath());
		} finally {
			copy.delete();
		}
	}

	private int loadFile(String path) {
		synchronized (mLock) {
			if (mReleased)
				return 0;
			int sampleId = ++mNextSampleId;
			long key = last_key.incrementAndGet();
			loads.put(key, new Load(this, sampleId));
			// the end may come before native_load returns; its delivery waits for mLock
			long sound = native_load(path, key);
			if (sound == 0) {
				loads.remove(key);
				return 0;
			}
			mSamples.put(sampleId, new Sample(sound, key));
			return sampleId;
		}
	}

	// under mLock: whether its load hadn't ended
	private static boolean unloadSample(Sample sample) {
		boolean loading = loads.remove(sample.key) != null;
		native_unload(sample.sound);
		return loading;
	}

	public final boolean unload(int soundID) {
		synchronized (mLock) {
			Sample sample = mSamples.remove(soundID);
			if (sample == null)
				return false;
			// AOSP's decode thread reports a sample unloaded before its turn with status -1
			if (unloadSample(sample) && mEventHandler != null)
				mEventHandler.sendMessage(mEventHandler.obtainMessage(SAMPLE_LOADED, soundID, -1));
			return true;
		}
	}

	public final int play(int soundID, float leftVolume, float rightVolume, int priority, int loop, float rate) {
		synchronized (mLock) {
			if (mReleased)
				return 0;
			started_pools.put(this, mApp);
			Sample sample = mSamples.get(soundID);
			if (sample == null || native_state(sample.sound) != SOUND_LOADED) {
				Log.w(TAG, "  sample " + soundID + " not READY");
				return 0;
			}
			reapEnded();
			Channel channel = allocateChannel(priority, soundID);
			if (channel == null)
				return 0;
			int channelId = ++mNextChannelId;
			// a stolen channel stops; AOSP plays the next event once the stop is done
			endVoice(channel);
			if (!validGain(leftVolume) || !validGain(rightVolume))
				leftVolume = rightVolume = 1; // AudioTrack::setVolume refuses them, the track keeps 1
			long voice = native_play(sample.sound, leftVolume, rightVolume, loop < 0 ? -1 : loop, clampRate(rate));
			if (voice != 0) {
				channel.voice = voice;
				channel.sampleId = soundID;
				channel.channelId = channelId;
				channel.priority = priority;
				channel.state = PLAYING;
				channel.autoPaused = false;
			}
			return channelId;
		}
	}

	private static boolean validGain(float gain) {
		return gain >= 0.0f && gain <= 1.0f;
	}

	// the slot's range, SoundPool's documented one
	private static float clampRate(float rate) {
		return Math.max(0.5f, Math.min(2.0f, rate));
	}

	// under mLock: SoundPool::allocateChannel_l
	private Channel allocateChannel(int priority, int sampleId) {
		Channel channel = null;
		for (Channel c : mChannels) {
			if (sampleId == c.prevSampleId && c.state == IDLE) {
				channel = c;
				break;
			}
		}
		if (channel == null && !mChannels.isEmpty() && priority >= mChannels.get(0).priority)
			channel = mChannels.get(0);
		if (channel != null) {
			mChannels.remove(channel);
			channel.priority = priority;
			int at = 0;
			while (at < mChannels.size() && priority >= mChannels.get(at).priority)
				at++;
			mChannels.add(at, channel);
		}
		return channel;
	}

	// under mLock: SoundChannel::doStop_l; true when it played or was paused
	private boolean endVoice(Channel channel) {
		if (channel.state == IDLE)
			return false;
		native_stop(channel.voice);
		channel.voice = 0;
		channel.prevSampleId = channel.sampleId;
		channel.state = IDLE;
		channel.priority = IDLE_PRIORITY;
		return true;
	}

	// under mLock: SoundChannel::stop, then SoundPool::done_l moving it to the front
	private void stopChannel(Channel channel) {
		if (endVoice(channel)) {
			mChannels.remove(channel);
			mChannels.add(0, channel);
		}
	}

	// under mLock: channels whose voice ended stop, as at AOSP's end of track
	private void reapEnded() {
		for (Channel channel : mChannelPool) {
			if (channel.state == PLAYING && !native_active(channel.voice))
				stopChannel(channel);
		}
	}

	// under mLock
	private Channel findChannel(int channelId) {
		for (Channel channel : mChannelPool) {
			if (channel.channelId == channelId)
				return channel;
		}
		return null;
	}

	public final void pause(int streamID) {
		synchronized (mLock) {
			reapEnded();
			Channel channel = findChannel(streamID);
			if (channel != null && channel.state == PLAYING) {
				channel.state = PAUSED;
				native_pause(channel.voice);
			}
		}
	}

	public final void resume(int streamID) {
		synchronized (mLock) {
			reapEnded();
			Channel channel = findChannel(streamID);
			if (channel != null && channel.state == PAUSED) {
				channel.state = PLAYING;
				channel.autoPaused = false;
				native_resume(channel.voice);
			}
		}
	}

	public final void autoPause() {
		synchronized (mLock) {
			reapEnded();
			for (Channel channel : mChannelPool) {
				if (channel.state == PLAYING) {
					channel.state = PAUSED;
					channel.autoPaused = true;
					native_pause(channel.voice);
				}
			}
		}
	}

	public final void autoResume() {
		synchronized (mLock) {
			reapEnded();
			for (Channel channel : mChannelPool) {
				if (channel.autoPaused && channel.state == PAUSED) {
					channel.state = PLAYING;
					channel.autoPaused = false;
					native_resume(channel.voice);
				}
			}
		}
	}

	public final void stop(int streamID) {
		synchronized (mLock) {
			reapEnded();
			Channel channel = findChannel(streamID);
			if (channel != null)
				stopChannel(channel);
		}
	}

	public final void setVolume(int streamID, float leftVolume, float rightVolume) {
		if (!validGain(leftVolume) || !validGain(rightVolume))
			return;
		synchronized (mLock) {
			Channel channel = findChannel(streamID);
			if (channel != null && channel.state != IDLE)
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
			if (channel != null && channel.state != IDLE)
				native_loops(channel.voice, loop < 0 ? -1 : loop);
		}
	}

	public final void setRate(int streamID, float rate) {
		synchronized (mLock) {
			Channel channel = findChannel(streamID);
			if (channel != null && channel.state != IDLE)
				native_rate(channel.voice, clampRate(rate));
		}
	}

	public void setOnLoadCompleteListener(OnLoadCompleteListener listener) {
		synchronized (mLock) {
			if (listener != null) {
				Looper looper;
				if ((looper = Looper.myLooper()) != null) {
					mEventHandler = new EventHandler(looper);
				} else if ((looper = Looper.getMainLooper()) != null) {
					mEventHandler = new EventHandler(looper);
				} else {
					mEventHandler = null;
				}
			} else {
				mEventHandler = null;
			}
			mOnLoadCompleteListener = listener;
		}
	}

	/** @hide Whether a pool of app's played: framework ducking can't reach its voices. */
	public static boolean atlStarted(ATLLoadedApp app) {
		synchronized (started_pools) {
			return started_pools.containsValue(app);
		}
	}

	// whether a pool of STREAM_MUSIC plays a voice in the VM
	static boolean isMusicActive() {
		List<SoundPool> pools;
		synchronized (music_pools) {
			pools = new ArrayList<>(music_pools.keySet());
		}
		for (SoundPool pool : pools) {
			synchronized (pool.mLock) {
				for (Channel channel : pool.mChannelPool) {
					if (channel.state == PLAYING && native_active(channel.voice))
						return true;
				}
			}
		}
		return false;
	}

	// a load's end, on its app's main thread (android_media_SoundPool.c)
	private static void hostLoaded(long key, boolean ok) {
		Load load = loads.remove(key);
		SoundPool pool = load == null ? null : load.pool.get();
		if (pool == null)
			return;
		synchronized (pool.mLock) {
			if (pool.mEventHandler != null)
				pool.mEventHandler.sendMessage(pool.mEventHandler.obtainMessage(SAMPLE_LOADED, load.sampleId, ok ? 0 : ERROR_DECODE));
		}
	}

	private final class EventHandler extends Handler {
		public EventHandler(Looper looper) {
			super(looper);
		}

		@Override
		public void handleMessage(Message msg) {
			switch (msg.what) {
				case SAMPLE_LOADED:
					synchronized (mLock) {
						if (mOnLoadCompleteListener != null)
							mOnLoadCompleteListener.onLoadComplete(SoundPool.this, msg.arg1, msg.arg2);
					}
					break;
				default:
					Log.e(TAG, "Unknown message type " + msg.what);
					return;
			}
		}
	}

	public static class Builder {
		private int mMaxStreams = 1;
		private AudioAttributes mAudioAttributes;

		public Builder() {
		}

		public Builder setMaxStreams(int maxStreams) throws IllegalArgumentException {
			if (maxStreams <= 0)
				throw new IllegalArgumentException("Strictly positive value required for the maximum number of streams");
			mMaxStreams = maxStreams;
			return this;
		}

		public Builder setAudioAttributes(AudioAttributes attributes) throws IllegalArgumentException {
			if (attributes == null)
				throw new IllegalArgumentException("Invalid null AudioAttributes");
			mAudioAttributes = attributes;
			return this;
		}

		public SoundPool build() {
			if (mAudioAttributes == null)
				mAudioAttributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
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
