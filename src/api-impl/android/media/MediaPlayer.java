/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * media/java/android/media/MediaPlayer.java, media/jni/android_media_MediaPlayer.cpp and frameworks/av
 * media/libmedia/mediaplayer.cpp at android-16.0.0_r4, Apache License 2.0; see licensing/AOSP.md.
 */
package android.media;

import android.atl.ATLLoadedApp;
import android.atl.ATLMediaSource;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.PersistableBundle;
import android.os.PowerManager;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceHolder;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Plays sound; there is no picture, so its size stays 0 (:=atl-port::M9=:), and no text. */
public class MediaPlayer {
	private static final String TAG = "MediaPlayer";

	/* Copyright (C) 2006 The Android Open Source Project */
	public static final int VIDEO_SCALING_MODE_SCALE_TO_FIT = 1;
	public static final int VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING = 2;
	public static final int SEEK_PREVIOUS_SYNC = 0x00;
	public static final int SEEK_NEXT_SYNC = 0x01;
	public static final int SEEK_CLOSEST_SYNC = 0x02;
	public static final int SEEK_CLOSEST = 0x03;
	public static final String MEDIA_MIMETYPE_TEXT_SUBRIP = MediaFormat.MIMETYPE_TEXT_SUBRIP;

	public static final int MEDIA_ERROR_UNKNOWN = 1;
	public static final int MEDIA_ERROR_SERVER_DIED = 100;
	public static final int MEDIA_ERROR_NOT_VALID_FOR_PROGRESSIVE_PLAYBACK = 200;
	public static final int MEDIA_ERROR_IO = -1004;
	public static final int MEDIA_ERROR_MALFORMED = -1007;
	public static final int MEDIA_ERROR_UNSUPPORTED = -1010;
	public static final int MEDIA_ERROR_TIMED_OUT = -110;

	public static final int MEDIA_INFO_UNKNOWN = 1;
	public static final int MEDIA_INFO_STARTED_AS_NEXT = 2;
	public static final int MEDIA_INFO_VIDEO_RENDERING_START = 3;
	public static final int MEDIA_INFO_VIDEO_TRACK_LAGGING = 700;
	public static final int MEDIA_INFO_BUFFERING_START = 701;
	public static final int MEDIA_INFO_BUFFERING_END = 702;
	public static final int MEDIA_INFO_BAD_INTERLEAVING = 800;
	public static final int MEDIA_INFO_NOT_SEEKABLE = 801;
	public static final int MEDIA_INFO_METADATA_UPDATE = 802;
	public static final int MEDIA_INFO_AUDIO_NOT_PLAYING = 804;
	public static final int MEDIA_INFO_VIDEO_NOT_PLAYING = 805;
	public static final int MEDIA_INFO_UNSUPPORTED_SUBTITLE = 901;
	public static final int MEDIA_INFO_SUBTITLE_TIMED_OUT = 902;

	// android_media_MediaPlayer.c checks the values of the MEDIA_ and STATE_ constants below
	private static final int MEDIA_PREPARED = 1;
	private static final int MEDIA_PLAYBACK_COMPLETE = 2;
	private static final int MEDIA_BUFFERING_UPDATE = 3;
	private static final int MEDIA_SEEK_COMPLETE = 4;
	private static final int MEDIA_ERROR = 100;
	private static final int MEDIA_INFO = 200;

	/** mediaplayer.h's media_player_states. */
	private static final int STATE_ERROR = 0;
	private static final int STATE_IDLE = 1 << 0;
	private static final int STATE_PREPARED = 1 << 3;
	private static final int STATE_STARTED = 1 << 4;
	private static final int STATE_PAUSED = 1 << 5;
	private static final int STATE_STOPPED = 1 << 6;
	private static final int STATE_COMPLETE = 1 << 7;
	/** After a prepare and before a stop. */
	private static final int STATES_ACTIVE = STATE_PREPARED | STATE_STARTED | STATE_PAUSED | STATE_COMPLETE;

	private static final int INVALID_OPERATION = -38;
	private static final int BAD_VALUE = -22;

	/** AVSyncSettings.h's. */
	private static final float DEFAULT_SYNC_TOLERANCE = 0.044f;

	/** Every player of every app, not released; guarded by itself. */
	private static final ArrayList<WeakReference<MediaPlayer>> sPlayers = new ArrayList<>();

	private long mNativeContext; // C's

	private final WeakReference<ATLLoadedApp> mApp = new WeakReference<>(ATLLoadedApp.ofCurrentThread());
	private final EventHandler mEventHandler;
	/** Held from the taking of an event to its posting, so that a reset drops it in one of the two places. */
	private final Object mEventLock = new Object();
	private volatile AudioAttributes mAttributes = new AudioAttributes.Builder().build();
	private int mSessionId;
	private int mAudioFallbackMode = PlaybackParams.AUDIO_FALLBACK_MODE_DEFAULT;
	private int mAudioStretchMode = PlaybackParams.AUDIO_STRETCH_MODE_DEFAULT;
	private int mAudioAdjustMode = SyncParams.AUDIO_ADJUST_MODE_DEFAULT;
	private float mSyncTolerance = DEFAULT_SYNC_TOLERANCE;

	private final Object mSourceLock = new Object();
	private ATLMediaSource mSource; // under mSourceLock

	private PowerManager.WakeLock mWakeLock;
	private SurfaceHolder mSurfaceHolder;
	private boolean mScreenOnWhilePlaying;
	private boolean mStayAwake;

	private volatile OnPreparedListener mOnPreparedListener;
	private volatile OnCompletionListener mOnCompletionListener;
	private volatile OnBufferingUpdateListener mOnBufferingUpdateListener;
	private volatile OnSeekCompleteListener mOnSeekCompleteListener;
	private volatile OnErrorListener mOnErrorListener;
	private volatile OnInfoListener mOnInfoListener;
	private OnMediaTimeDiscontinuityListener mOnMediaTimeDiscontinuityListener; // under this
	private Handler mOnMediaTimeDiscontinuityHandler;                           // under this

	public MediaPlayer() {
		this(AudioManager.AUDIO_SESSION_ID_GENERATE);
	}

	public MediaPlayer(Context context) {
		this(Objects.requireNonNull(context), AudioManager.AUDIO_SESSION_ID_GENERATE);
	}

	private MediaPlayer(Context context, int sessionId) {
		this(sessionId);
	}

	private MediaPlayer(int sessionId) {
		Looper looper = Looper.myLooper();
		if (looper == null)
			looper = Looper.getMainLooper();
		mEventHandler = looper != null ? new EventHandler(this, looper) : null;
		mSessionId = sessionId != AudioManager.AUDIO_SESSION_ID_GENERATE ? sessionId : AudioManager.newSessionId();
		WeakReference<MediaPlayer> weak = new WeakReference<>(this);
		native_setup(weak);
		synchronized (sPlayers) {
			sPlayers.removeIf(player -> player.get() == null);
			sPlayers.add(weak);
		}
	}

	/** Whether any app's player plays on the music stream. */
	static boolean isMusicActive() {
		for (MediaPlayer player : players()) {
			if (AudioAttributes.toLegacyStreamType(player.mAttributes) == AudioManager.STREAM_MUSIC && player.sounds())
				return true;
		}
		return false;
	}

	public static boolean atlPlaysSpeech(ATLLoadedApp app) {
		for (MediaPlayer player : players()) {
			if (player.mApp.get() == app && player.mAttributes.getContentType() == AudioAttributes.CONTENT_TYPE_SPEECH && player.sounds())
				return true;
		}
		return false;
	}

	private static ArrayList<MediaPlayer> players() {
		ArrayList<MediaPlayer> players = new ArrayList<>();
		synchronized (sPlayers) {
			for (WeakReference<MediaPlayer> reference : sPlayers) {
				MediaPlayer player = reference.get();
				if (player != null)
					players.add(player);
			}
		}
		return players;
	}

	/** isPlaying for those who ask under a lock: it runs no app's override. */
	private boolean sounds() {
		try {
			return native_isPlaying();
		} catch (IllegalStateException e) {
			return false; // released
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public static MediaPlayer create(Context context, Uri uri) {
		return create(context, uri, null);
	}

	public static MediaPlayer create(Context context, Uri uri, SurfaceHolder holder) {
		return create(context, uri, holder, null, AudioManager.AUDIO_SESSION_ID_GENERATE);
	}

	public static MediaPlayer create(Context context, Uri uri, SurfaceHolder holder,
			AudioAttributes audioAttributes, int audioSessionId) {
		MediaPlayer mp = new MediaPlayer(context, audioSessionId);
		try {
			final AudioAttributes aa = audioAttributes != null ? audioAttributes :
				new AudioAttributes.Builder().build();
			mp.setAudioAttributes(aa);
			mp.setDataSource(context, uri);
			if (holder != null) {
				mp.setDisplay(holder);
			}
			mp.prepare();
			return mp;
		} catch (IOException | IllegalArgumentException | SecurityException ex) {
			Log.d(TAG, "create failed:", ex);
			mp.release();
			return null;
		}
	}

	public static MediaPlayer create(Context context, int resid) {
		return create(context, resid, null, AudioManager.AUDIO_SESSION_ID_GENERATE);
	}

	public static MediaPlayer create(Context context, int resid,
			AudioAttributes audioAttributes, int audioSessionId) {
		MediaPlayer mp = new MediaPlayer(context, audioSessionId);
		try (AssetFileDescriptor afd = context.getResources().openRawResourceFd(resid)) {
			final AudioAttributes aa = audioAttributes != null ? audioAttributes :
				new AudioAttributes.Builder().build();
			mp.setAudioAttributes(aa);
			mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
			mp.prepare();
			return mp;
		} catch (IOException | IllegalArgumentException | SecurityException ex) {
			Log.d(TAG, "create failed:", ex);
			mp.release();
			return null;
		}
	}

	public void setDataSource(Context context, Uri uri)
			throws IOException, IllegalArgumentException, SecurityException, IllegalStateException {
		setDataSource(context, uri, null, null);
	}

	public void setDataSource(Context context, Uri uri,
			Map<String, String> headers, List<HttpCookie> cookies)
			throws IOException {
		if (context == null) {
			throw new NullPointerException("context param can not be null.");
		}

		if (uri == null) {
			throw new NullPointerException("uri param can not be null.");
		}

		if (cookies != null) {
			CookieHandler cookieHandler = CookieHandler.getDefault();
			if (cookieHandler != null && !(cookieHandler instanceof CookieManager)) {
				throw new IllegalArgumentException("The cookie handler has to be of CookieManager "
						+ "type when cookies are provided.");
			}
		}

		final String scheme = uri.getScheme();
		if (ContentResolver.SCHEME_FILE.equals(scheme)) {
			setDataSource(uri.getPath());
			return;
		}
		if (isHttp(scheme) || !attemptDataSource(context.getContentResolver(), uri))
			setDataSource(uri.toString(), headers, cookies);
	}

	public void setDataSource(Context context, Uri uri,
			Map<String, String> headers)
			throws IOException, IllegalArgumentException, SecurityException, IllegalStateException {
		setDataSource(context, uri, headers, null);
	}

	public void setDataSource(String path)
			throws IOException, IllegalArgumentException, SecurityException, IllegalStateException {
		setDataSource(path, null, null);
	}

	public void setDataSource(String path, Map<String, String> headers)
			throws IOException, IllegalArgumentException, SecurityException, IllegalStateException {
		setDataSource(path, headers, null);
	}

	private static boolean isHttp(String scheme) {
		return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
	}

	private void setDataSource(String path, Map<String, String> headers, List<HttpCookie> cookies) throws IOException {
		final Uri uri = Uri.parse(path);
		final String scheme = path.startsWith("/") ? null : uri.getScheme(); // else "/a:b" has one
		if ("file".equals(scheme)) {
			path = uri.getPath();
		} else if (ContentResolver.SCHEME_CONTENT.equals(scheme)) {
			ATLLoadedApp app = ATLLoadedApp.ofCurrentThreadOrThrow();
			if (!attemptDataSource(app.getApplication().getContentResolver(), uri))
				throw new IOException("couldn't open " + path);
			return;
		} else if (scheme != null) {
			setSource(ATLMediaSource.ofUrl(path, headers, cookies));
			return;
		}
		try (FileInputStream is = new FileInputStream(path)) {
			setDataSource(is.getFD());
		}
	}

	private boolean attemptDataSource(ContentResolver resolver, Uri uri) {
		try (AssetFileDescriptor afd = resolver.openAssetFileDescriptor(uri, "r")) {
			setDataSource(afd);
			return true;
		} catch (NullPointerException | SecurityException | IOException ex) {
			Log.w(TAG, "Error setting data source via ContentResolver", ex);
			return false;
		}
	}

	public void setDataSource(AssetFileDescriptor afd)
			throws IOException, IllegalArgumentException, IllegalStateException {
		Objects.requireNonNull(afd);
		// Note: using getDeclaredLength so that our behavior is the same
		// as previous versions when the content provider is returning
		// a full file.
		if (afd.getDeclaredLength() < 0) {
			setDataSource(afd.getFileDescriptor());
		} else {
			setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getDeclaredLength());
		}
	}

	public void setDataSource(FileDescriptor fd)
			throws IOException, IllegalArgumentException, IllegalStateException {
		// intentionally less than LONG_MAX
		setDataSource(fd, 0, 0x7ffffffffffffffL);
	}

	public void setDataSource(FileDescriptor fd, long offset, long length)
			throws IOException, IllegalArgumentException, IllegalStateException {
		if (fd == null || !fd.valid() || offset < 0 || length < 0)
			throw new IllegalArgumentException();
		setSource(ATLMediaSource.of(fd, offset, length));
	}

	public void setDataSource(MediaDataSource dataSource)
			throws IllegalArgumentException, IllegalStateException {
		if (dataSource == null)
			throw new IllegalArgumentException();
		setSource(ATLMediaSource.of(dataSource));
	}

	private void setSource(ATLMediaSource source) {
		ATLMediaSource unused = source;
		try {
			synchronized (mSourceLock) {
				native_setDataSource();
				unused = mSource;
				mSource = source;
			}
		} finally {
			if (unused != null)
				unused.close(); // may run the app's code: not under the lock
		}
	}

	/** Deletes the copy a source made, and ends a reading of it. */
	private void closeSource() {
		ATLMediaSource source;
		synchronized (mSourceLock) {
			source = mSource;
			mSource = null;
		}
		if (source != null)
			source.close();
	}

	public void prepare() throws IOException, IllegalStateException {
		long[] prepare = new long[1];
		ATLMediaSource source = beginPrepare(true, prepare);
		if (source != null)
			open(source, prepare[0]);
		native_wait(prepare[0]);
	}

	/** Reads the source on a thread of its own: it may be the app's code, or long. */
	public void prepareAsync() throws IllegalStateException {
		long[] prepare = new long[1];
		ATLMediaSource source = beginPrepare(false, prepare);
		if (source != null)
			new Thread(() -> open(source, prepare[0]), "MediaPlayer source").start();
	}

	/** The source this prepare is to open, whatever is set later; null: none. */
	private ATLMediaSource beginPrepare(boolean sync, long[] prepare) {
		synchronized (mSourceLock) {
			return native_prepare(sync, prepare) ? mSource : null;
		}
	}

	private void open(ATLMediaSource source, long prepare) {
		String path = null;
		try {
			path = source.open();
		} catch (IOException | RuntimeException e) {
			Log.w(TAG, "couldn't read the source", e);
		}
		if (!native_open(prepare, path, source.user_agent, source.cookies))
			source.close();
	}

	public void start() throws IllegalStateException {
		native_start();
		stayAwake(true);
		notifyTimeDiscontinuity(STATE_STARTED);
	}

	public void stop() throws IllegalStateException {
		stayAwake(false);
		native_stop();
		notifyTimeDiscontinuity(STATE_STOPPED);
	}

	public void pause() throws IllegalStateException {
		stayAwake(false);
		native_pause();
		notifyTimeDiscontinuity(STATE_PAUSED);
	}

	public boolean isPlaying() {
		return native_isPlaying();
	}

	public int getCurrentPosition() {
		return native_getCurrentPosition();
	}

	public native int getDuration();
	public native void setLooping(boolean looping);
	public native boolean isLooping();
	public native void setNextMediaPlayer(MediaPlayer next);
	public native void setVolume(float leftVolume, float rightVolume);

	/** @hide */
	public void setVolume(float volume) {
		setVolume(volume, volume);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void seekTo(long msec, int mode) {
		if (mode < SEEK_PREVIOUS_SYNC || mode > SEEK_CLOSEST) {
			final String msg = "Illegal seek mode: " + mode;
			throw new IllegalArgumentException(msg);
		}
		if (msec > Integer.MAX_VALUE) {
			Log.w(TAG, "seekTo offset " + msec + " is too large, cap to " + Integer.MAX_VALUE);
			msec = Integer.MAX_VALUE;
		} else if (msec < Integer.MIN_VALUE) {
			Log.w(TAG, "seekTo offset " + msec + " is too small, cap to " + Integer.MIN_VALUE);
			msec = Integer.MIN_VALUE;
		}
		native_seekTo((int)msec, mode);
	}

	public void seekTo(int msec) throws IllegalStateException {
		seekTo(msec, SEEK_PREVIOUS_SYNC);
	}

	/** The pitch stays 1, and speeds go from 0.5 to 2; 0 pauses. */
	public void setPlaybackParams(PlaybackParams params) {
		boolean pitchSet = (params.mSet & PlaybackParams.SET_PITCH) != 0;
		if ((params.mSet & PlaybackParams.SET_SPEED) != 0) {
			native_setSpeed(params.getSpeed(), pitchSet ? params.getPitch() : 1);
			boolean paused = params.getSpeed() == 0;
			stayAwake(!paused);
			notifyTimeDiscontinuity(paused ? STATE_PAUSED : STATE_STARTED);
		} else {
			native_getSpeed(); // for its IllegalStateException
			if (pitchSet && params.getPitch() != 1)
				throw new IllegalArgumentException("pitch " + params.getPitch());
		}
		if ((params.mSet & PlaybackParams.SET_AUDIO_FALLBACK_MODE) != 0)
			mAudioFallbackMode = params.getAudioFallbackMode();
		if ((params.mSet & PlaybackParams.SET_AUDIO_STRETCH_MODE) != 0)
			mAudioStretchMode = params.getAudioStretchMode();
	}

	public PlaybackParams getPlaybackParams() {
		return new PlaybackParams()
				.setSpeed(native_getSpeed())
				.setPitch(1)
				.setAudioFallbackMode(mAudioFallbackMode)
				.setAudioStretchMode(mAudioStretchMode);
	}

	/** Sound alone has nothing to be in sync with: only the default source is taken. */
	public void setSyncParams(SyncParams params) {
		int state = native_getState();
		if (state == STATE_ERROR || state == STATE_IDLE || state == STATE_STARTED)
			throw new IllegalStateException();
		if ((params.mSet & SyncParams.SET_SYNC_SOURCE) != 0 && params.getSyncSource() != SyncParams.SYNC_SOURCE_DEFAULT)
			throw new IllegalArgumentException("sync source " + params.getSyncSource());
		if ((params.mSet & SyncParams.SET_AUDIO_ADJUST_MODE) != 0)
			mAudioAdjustMode = params.getAudioAdjustMode();
		if ((params.mSet & SyncParams.SET_TOLERANCE) != 0)
			mSyncTolerance = params.getTolerance();
	}

	public SyncParams getSyncParams() {
		int state = native_getState();
		if (state == STATE_ERROR || state == STATE_IDLE)
			throw new IllegalStateException();
		return new SyncParams()
				.setSyncSource(SyncParams.SYNC_SOURCE_DEFAULT)
				.setAudioAdjustMode(mAudioAdjustMode)
				.setTolerance(mSyncTolerance);
	}

	public MediaTimestamp getTimestamp() {
		try {
			return timestamp();
		} catch (IllegalStateException e) {
			return null;
		}
	}

	/** Runs no app's override: the events' thread needs it too. */
	private MediaTimestamp timestamp() {
		return new MediaTimestamp(native_getCurrentPosition() * 1000L, System.nanoTime(), native_isPlaying() ? native_getSpeed() : 0);
	}

	/** After a call or an event that should have led to one of states. */
	private void notifyTimeDiscontinuity(int states) {
		MediaTimestamp timestamp;
		try {
			int state = native_getState();
			if ((state & states) == 0)
				return;
			timestamp = state == STATE_STOPPED ? MediaTimestamp.TIMESTAMP_UNKNOWN : timestamp();
		} catch (IllegalStateException e) {
			return; // released meanwhile
		}
		postTimeDiscontinuity(timestamp);
	}

	private void postTimeDiscontinuity(MediaTimestamp timestamp) {
		OnMediaTimeDiscontinuityListener listener;
		Handler handler;
		synchronized (this) {
			listener = mOnMediaTimeDiscontinuityListener;
			handler = mOnMediaTimeDiscontinuityHandler != null ? mOnMediaTimeDiscontinuityHandler : mEventHandler;
		}
		if (listener == null || handler == null)
			return;
		handler.post(() -> {
			synchronized (this) {
				if (listener != mOnMediaTimeDiscontinuityListener)
					return; // released or cleared meanwhile
			}
			listener.onMediaTimeDiscontinuity(this, timestamp);
		});
	}

	public void reset() {
		stayAwake(false);
		synchronized (mEventLock) {
			native_reset();
			if (mEventHandler != null)
				mEventHandler.removeCallbacksAndMessages(null);
		}
		closeSource();
		mAudioFallbackMode = PlaybackParams.AUDIO_FALLBACK_MODE_DEFAULT;
		mAudioStretchMode = PlaybackParams.AUDIO_STRETCH_MODE_DEFAULT;
		mAudioAdjustMode = SyncParams.AUDIO_ADJUST_MODE_DEFAULT;
		mSyncTolerance = DEFAULT_SYNC_TOLERANCE;
	}

	public void release() {
		stayAwake(false);
		mOnPreparedListener = null;
		mOnCompletionListener = null;
		mOnBufferingUpdateListener = null;
		mOnSeekCompleteListener = null;
		mOnErrorListener = null;
		mOnInfoListener = null;
		synchronized (this) {
			mOnMediaTimeDiscontinuityListener = null;
			mOnMediaTimeDiscontinuityHandler = null;
		}
		releasePlayer();
	}

	private void releasePlayer() {
		native_release();
		closeSource();
		synchronized (sPlayers) {
			sPlayers.removeIf(player -> player.get() == this || player.get() == null);
		}
	}

	@Override
	protected void finalize() {
		releasePlayer();
	}

	public void setAudioStreamType(int streamtype) {
		AudioAttributes attributes = new AudioAttributes.Builder().setLegacyStreamType(streamtype).build();
		if (streamtype == AudioAttributes.toLegacyStreamType(mAttributes))
			return;
		if ((native_getState() & STATES_ACTIVE) != 0)
			native_error(INVALID_OPERATION);
		else
			mAttributes = attributes;
	}

	/** Changes nothing between a prepare and the stop, and says nothing about it, as AOSP. */
	public void setAudioAttributes(AudioAttributes attributes) throws IllegalArgumentException {
		if (attributes == null)
			throw new IllegalArgumentException("Cannot set AudioAttributes to null");
		if ((native_getState() & STATES_ACTIVE) == 0)
			mAttributes = attributes;
	}

	public void setAudioSessionId(int sessionId) throws IllegalArgumentException, IllegalStateException {
		if (native_getState() != STATE_IDLE)
			native_error(INVALID_OPERATION);
		else if (sessionId < 0)
			native_error(BAD_VALUE);
		else
			mSessionId = sessionId;
	}

	public int getAudioSessionId() {
		native_getState(); // for its IllegalStateException
		return mSessionId;
	}

	/** There are no effects to attach. */
	public void attachAuxEffect(int effectId) {
		native_getState(); // for its IllegalStateException
		if (effectId != 0)
			Log.w(TAG, "no effect " + effectId + " to attach");
	}

	public void setAuxEffectSendLevel(float level) {
		native_getState(); // for its IllegalStateException
	}

	public void setSurface(Surface surface) {
		native_getState(); // for its IllegalStateException
		if (mScreenOnWhilePlaying && surface != null)
			Log.w(TAG, "setScreenOnWhilePlaying(true) is ineffective for Surface");
		mSurfaceHolder = null;
	}

	public void setDisplay(SurfaceHolder sh) {
		native_getState(); // for its IllegalStateException
		mSurfaceHolder = sh;
		updateSurfaceScreenOn();
	}

	public int getVideoWidth() {
		native_getState(); // for its IllegalStateException
		return 0;
	}

	public int getVideoHeight() {
		native_getState(); // for its IllegalStateException
		return 0;
	}

	public void setVideoScalingMode(int mode) {
		if (mode != VIDEO_SCALING_MODE_SCALE_TO_FIT && mode != VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
			throw new IllegalArgumentException("Scaling mode " + mode + " is not supported");
		checkInvoke();
	}

	/** Without the values: the player measures nothing. */
	public PersistableBundle getMetrics() {
		native_getState(); // for its IllegalStateException
		return new PersistableBundle();
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void stayAwake(boolean awake) {
		if (mWakeLock != null) {
			if (awake && !mWakeLock.isHeld()) {
				mWakeLock.acquire();
			} else if (!awake && mWakeLock.isHeld()) {
				mWakeLock.release();
			}
		}
		mStayAwake = awake;
		updateSurfaceScreenOn();
	}

	private void updateSurfaceScreenOn() {
		if (mSurfaceHolder != null) {
			mSurfaceHolder.setKeepScreenOn(mScreenOnWhilePlaying && mStayAwake);
		}
	}

	public void setScreenOnWhilePlaying(boolean screenOn) {
		if (mScreenOnWhilePlaying != screenOn) {
			if (screenOn && mSurfaceHolder == null) {
				Log.w(TAG, "setScreenOnWhilePlaying(true) is ineffective without a SurfaceHolder");
			}
			mScreenOnWhilePlaying = screenOn;
			updateSurfaceScreenOn();
		}
	}

	public void setWakeMode(Context context, int mode) {
		boolean washeld = false;

		if (mWakeLock != null) {
			if (mWakeLock.isHeld()) {
				washeld = true;
				mWakeLock.release();
			}
			mWakeLock = null;
		}

		PowerManager pm = (PowerManager)context.getSystemService(Context.POWER_SERVICE);
		mWakeLock = pm.newWakeLock(mode | PowerManager.ON_AFTER_RELEASE, MediaPlayer.class.getName());
		mWakeLock.setReferenceCounted(false);
		if (washeld) {
			mWakeLock.acquire();
		}
	}

	/** invoke()'s answer in the states without a player. */
	private void checkInvoke() {
		int state = native_getState();
		if (state == STATE_ERROR || state == STATE_IDLE)
			throw new RuntimeException("failure code: " + INVALID_OPERATION);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public static class TrackInfo implements Parcelable {
		public int getTrackType() {
			return mTrackType;
		}

		public String getLanguage() {
			String language = mFormat.getString(MediaFormat.KEY_LANGUAGE);
			return language == null ? "und" : language;
		}

		public MediaFormat getFormat() {
			// Note: The format isn't exposed for audio because it is incomplete.
			if (mTrackType == MEDIA_TRACK_TYPE_TIMEDTEXT
					|| mTrackType == MEDIA_TRACK_TYPE_SUBTITLE) {
				return mFormat;
			}
			return null;
		}

		public static final int MEDIA_TRACK_TYPE_UNKNOWN = 0;
		public static final int MEDIA_TRACK_TYPE_VIDEO = 1;
		public static final int MEDIA_TRACK_TYPE_AUDIO = 2;
		public static final int MEDIA_TRACK_TYPE_TIMEDTEXT = 3;
		public static final int MEDIA_TRACK_TYPE_SUBTITLE = 4;
		public static final int MEDIA_TRACK_TYPE_METADATA = 5;

		final int mTrackType;
		final MediaFormat mFormat;

		TrackInfo(Parcel in) {
			mTrackType = in.readInt();
			String mime = in.readString();
			String language = in.readString();
			mFormat = MediaFormat.createSubtitleFormat(mime, language);
		}

		private TrackInfo(int type, MediaFormat format) {
			mTrackType = type;
			mFormat = format;
		}

		@Override
		public int describeContents() {
			return 0;
		}

		@Override
		public void writeToParcel(Parcel dest, int flags) {
			dest.writeInt(mTrackType);
			dest.writeString(mFormat.getString(MediaFormat.KEY_MIME));
			dest.writeString(getLanguage());
		}

		@Override
		public String toString() {
			StringBuilder out = new StringBuilder(128);
			out.append(getClass().getName());
			out.append('{');
			switch (mTrackType) {
			case MEDIA_TRACK_TYPE_VIDEO:
				out.append("VIDEO");
				break;
			case MEDIA_TRACK_TYPE_AUDIO:
				out.append("AUDIO");
				break;
			case MEDIA_TRACK_TYPE_TIMEDTEXT:
				out.append("TIMEDTEXT");
				break;
			case MEDIA_TRACK_TYPE_SUBTITLE:
				out.append("SUBTITLE");
				break;
			default:
				out.append("UNKNOWN");
				break;
			}
			out.append(", " + mFormat.toString());
			out.append("}");
			return out.toString();
		}

		static final Parcelable.Creator<TrackInfo> CREATOR
				= new Parcelable.Creator<TrackInfo>() {
					@Override
					public TrackInfo createFromParcel(Parcel in) {
						return new TrackInfo(in);
					}

					@Override
					public TrackInfo[] newArray(int size) {
						return new TrackInfo[size];
					}
				};
	}

	/** The sound that plays; the host doesn't say more of it. */
	public TrackInfo[] getTrackInfo() throws IllegalStateException {
		checkInvoke();
		if ((native_getState() & (STATES_ACTIVE | STATE_STOPPED)) == 0)
			return new TrackInfo[0];
		MediaFormat format = new MediaFormat();
		format.setString(MediaFormat.KEY_LANGUAGE, "und");
		return new TrackInfo[] {new TrackInfo(TrackInfo.MEDIA_TRACK_TYPE_AUDIO, format)};
	}

	public int getSelectedTrack(int trackType) throws IllegalStateException {
		TrackInfo[] tracks = getTrackInfo();
		return trackType == TrackInfo.MEDIA_TRACK_TYPE_AUDIO && tracks.length > 0 ? 0 : -1;
	}

	/** The one there is selected already. */
	public void selectTrack(int index) throws IllegalStateException {
		checkInvoke();
	}

	public void deselectTrack(int index) throws IllegalStateException {
		if (index >= 0 && index < getTrackInfo().length)
			throw new RuntimeException("failure code: " + INVALID_OPERATION); // NuPlayer keeps its sound
	}

	public void addTimedTextSource(String path, String mimeType)
			throws IOException, IllegalArgumentException, IllegalStateException {
		refuseTimedText(mimeType);
	}

	public void addTimedTextSource(Context context, Uri uri, String mimeType)
			throws IOException, IllegalArgumentException, IllegalStateException {
		refuseTimedText(mimeType);
	}

	public void addTimedTextSource(FileDescriptor fd, String mimeType)
			throws IllegalArgumentException, IllegalStateException {
		refuseTimedText(mimeType);
	}

	public void addTimedTextSource(FileDescriptor fd, long offset, long length, String mime)
			throws IllegalArgumentException, IllegalStateException {
		refuseTimedText(mime);
	}

	private static void refuseTimedText(String mimeType) {
		throw new IllegalArgumentException("Illegal mimeType for timed text source: " + mimeType);
	}

	public void prepareDrm(UUID uuid) {
		throw new IllegalStateException("prepareDrm(): Wrong usage: The player must be prepared and "
				+ "DRM info be retrieved before this call.");
	}

	public void setOnPreparedListener(OnPreparedListener listener) {
		mOnPreparedListener = listener;
	}

	public void setOnCompletionListener(OnCompletionListener listener) {
		mOnCompletionListener = listener;
	}

	public void setOnBufferingUpdateListener(OnBufferingUpdateListener listener) {
		mOnBufferingUpdateListener = listener;
	}

	public void setOnSeekCompleteListener(OnSeekCompleteListener listener) {
		mOnSeekCompleteListener = listener;
	}

	public void setOnErrorListener(OnErrorListener listener) {
		mOnErrorListener = listener;
	}

	public void setOnInfoListener(OnInfoListener listener) {
		mOnInfoListener = listener;
	}

	/** Never called, as the next two: there is no picture, text or timed metadata. */
	public void setOnVideoSizeChangedListener(OnVideoSizeChangedListener listener) {
	}

	public void setOnTimedTextListener(OnTimedTextListener listener) {
	}

	public void setOnTimedMetaDataAvailableListener(OnTimedMetaDataAvailableListener listener) {
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setOnMediaTimeDiscontinuityListener(
			OnMediaTimeDiscontinuityListener listener, Handler handler) {
		if (listener == null) {
			throw new IllegalArgumentException("Illegal null listener");
		}
		if (handler == null) {
			throw new IllegalArgumentException("Illegal null handler");
		}
		setOnMediaTimeDiscontinuityListenerInt(listener, handler);
	}

	public void setOnMediaTimeDiscontinuityListener(
			OnMediaTimeDiscontinuityListener listener) {
		if (listener == null) {
			throw new IllegalArgumentException("Illegal null listener");
		}
		setOnMediaTimeDiscontinuityListenerInt(listener, null);
	}

	public void clearOnMediaTimeDiscontinuityListener() {
		setOnMediaTimeDiscontinuityListenerInt(null, null);
	}

	private synchronized void setOnMediaTimeDiscontinuityListenerInt(OnMediaTimeDiscontinuityListener listener, Handler handler) {
		mOnMediaTimeDiscontinuityListener = listener;
		mOnMediaTimeDiscontinuityHandler = handler;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public interface OnPreparedListener {
		void onPrepared(MediaPlayer mp);
	}

	public interface OnCompletionListener {
		void onCompletion(MediaPlayer mp);
	}

	public interface OnBufferingUpdateListener {
		void onBufferingUpdate(MediaPlayer mp, int percent);
	}

	public interface OnSeekCompleteListener {
		void onSeekComplete(MediaPlayer mp);
	}

	public interface OnVideoSizeChangedListener {
		void onVideoSizeChanged(MediaPlayer mp, int width, int height);
	}

	public interface OnTimedTextListener {
		void onTimedText(MediaPlayer mp, TimedText text);
	}

	public interface OnTimedMetaDataAvailableListener {
		void onTimedMetaDataAvailable(MediaPlayer mp, TimedMetaData data);
	}

	public interface OnErrorListener {
		boolean onError(MediaPlayer mp, int what, int extra);
	}

	public interface OnInfoListener {
		boolean onInfo(MediaPlayer mp, int what, int extra);
	}

	public interface OnMediaTimeDiscontinuityListener {
		void onMediaTimeDiscontinuity(MediaPlayer mp, MediaTimestamp mts);
	}

	public static final class MetricsConstants {
		private MetricsConstants() {
		}

		public static final String MIME_TYPE_VIDEO = "android.media.mediaplayer.video.mime";
		public static final String CODEC_VIDEO = "android.media.mediaplayer.video.codec";
		public static final String WIDTH = "android.media.mediaplayer.width";
		public static final String HEIGHT = "android.media.mediaplayer.height";
		public static final String FRAMES = "android.media.mediaplayer.frames";
		public static final String FRAMES_DROPPED = "android.media.mediaplayer.dropped";
		public static final String MIME_TYPE_AUDIO = "android.media.mediaplayer.audio.mime";
		public static final String CODEC_AUDIO = "android.media.mediaplayer.audio.codec";
		public static final String DURATION = "android.media.mediaplayer.durationMs";
		public static final String PLAYING = "android.media.mediaplayer.playingMs";
		public static final String ERRORS = "android.media.mediaplayer.err";
		public static final String ERROR_CODE = "android.media.mediaplayer.errcode";
	}

	/** From C, on a thread that every app's players share: it runs no app code. */
	private static void postEvents(Object weakThis) {
		MediaPlayer player = (MediaPlayer)((WeakReference<?>)weakThis).get();
		if (player == null)
			return;
		int[] event = new int[3];
		synchronized (player.mEventLock) {
			while (player.native_next(event)) {
				if (player.mEventHandler != null)
					player.mEventHandler.obtainMessage(event[0], event[1], event[2]).sendToTarget();
			}
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static final class EventHandler extends Handler {
		private final MediaPlayer mMediaPlayer;

		EventHandler(MediaPlayer mp, Looper looper) {
			super(looper);
			mMediaPlayer = mp;
		}

		@Override
		public void handleMessage(Message msg) {
			MediaPlayer mp = mMediaPlayer;
			if (mp.mNativeContext == 0) {
				Log.w(TAG, "mediaplayer went away with unhandled events");
				return;
			}
			switch (msg.what) {
			case MEDIA_PREPARED:
				OnPreparedListener onPreparedListener = mp.mOnPreparedListener;
				if (onPreparedListener != null)
					onPreparedListener.onPrepared(mp);
				return;

			case MEDIA_PLAYBACK_COMPLETE:
				OnCompletionListener onCompletionListener = mp.mOnCompletionListener;
				if (onCompletionListener != null)
					onCompletionListener.onCompletion(mp);
				mp.stayAwake(false);
				mp.notifyTimeDiscontinuity(STATE_COMPLETE);
				return;

			case MEDIA_BUFFERING_UPDATE:
				OnBufferingUpdateListener onBufferingUpdateListener = mp.mOnBufferingUpdateListener;
				if (onBufferingUpdateListener != null)
					onBufferingUpdateListener.onBufferingUpdate(mp, msg.arg1);
				return;

			case MEDIA_SEEK_COMPLETE:
				OnSeekCompleteListener onSeekCompleteListener = mp.mOnSeekCompleteListener;
				if (onSeekCompleteListener != null)
					onSeekCompleteListener.onSeekComplete(mp);
				mp.notifyTimeDiscontinuity(STATES_ACTIVE);
				return;

			case MEDIA_ERROR:
				Log.e(TAG, "Error (" + msg.arg1 + "," + msg.arg2 + ")");
				if (msg.arg1 == MEDIA_ERROR_UNKNOWN) // else a call in a wrong state, and the sound may play on
					mp.postTimeDiscontinuity(MediaTimestamp.TIMESTAMP_UNKNOWN);
				OnErrorListener onErrorListener = mp.mOnErrorListener;
				boolean handled = onErrorListener != null && onErrorListener.onError(mp, msg.arg1, msg.arg2);
				onCompletionListener = mp.mOnCompletionListener;
				if (onCompletionListener != null && !handled)
					onCompletionListener.onCompletion(mp);
				mp.stayAwake(false);
				return;

			case MEDIA_INFO:
				// the player before started this one: no start() of the app's took the wake lock
				if (msg.arg1 == MEDIA_INFO_STARTED_AS_NEXT && mp.sounds())
					mp.stayAwake(true);
				OnInfoListener onInfoListener = mp.mOnInfoListener;
				if (onInfoListener != null)
					onInfoListener.onInfo(mp, msg.arg1, msg.arg2);
				return;

			default:
				Log.e(TAG, "Unknown message type " + msg.what);
			}
		}
	}

	private native void native_setup(Object weakThis);
	private native void native_release();
	private native void native_setDataSource();
	private native boolean native_prepare(boolean sync, long[] prepare);
	private native boolean native_open(long prepare, String path, String userAgent, String[] cookies);
	private native void native_wait(long prepare) throws IOException;
	private native void native_start();
	private native void native_stop();
	private native void native_pause();
	private native boolean native_isPlaying();
	private native void native_seekTo(int ms, int mode);
	private native int native_getCurrentPosition();
	private native void native_reset();
	private native void native_setSpeed(float speed, float pitch);
	private native float native_getSpeed();
	private native int native_getState();
	private native void native_error(int status);
	private native boolean native_next(int[] event);
}
