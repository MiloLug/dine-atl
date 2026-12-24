/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * media/java/android/media/MediaPlayer.java, media/jni/android_media_MediaPlayer.cpp and
 * frameworks/av media/libmedia/mediaplayer.cpp at android-16.0.0_r4, Apache License 2.0; see
 * doc/AOSP.md.
 */
package android.media;

import android.annotation.NonNull;
import android.annotation.Nullable;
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
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/* AOSP's MediaPlayer over media_player_service.h, which keeps the states and plays: every local
 * source becomes a file first (ATLMediaSource). A picture isn't drawn (:=atl-port::M9=:). */
public class MediaPlayer {
	/* Copyright (C) 2006 The Android Open Source Project */
	private final static String TAG = "MediaPlayer";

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

	// media_player_service.h's messages
	private static final int MEDIA_PREPARED = 1;
	private static final int MEDIA_PLAYBACK_COMPLETE = 2;
	private static final int MEDIA_BUFFERING_UPDATE = 3;
	private static final int MEDIA_SEEK_COMPLETE = 4;
	private static final int MEDIA_ERROR = 100;
	private static final int MEDIA_INFO = 200;
	private static final int MEDIA_TIME_DISCONTINUITY = 211; // from here, obj: a MediaTimestamp

	// its states and a status
	private static final int STATE_ERROR = 0;
	private static final int STATE_IDLE = 1 << 0;
	private static final int STATE_PREPARED = 1 << 3;
	private static final int STATE_STARTED = 1 << 4;
	private static final int STATE_PAUSED = 1 << 5;
	private static final int STATE_STOPPED = 1 << 6;
	private static final int STATE_COMPLETE = 1 << 7;
	private static final int STATES_PLAYABLE = STATE_PREPARED | STATE_STARTED | STATE_PAUSED | STATE_COMPLETE;
	private static final int INVALID_OPERATION = -38;
	private static final int BAD_VALUE = -22;

	// apps told that no picture is drawn
	private static final Set<ATLLoadedApp> told_no_picture = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

	// under itself; the service knows which of them play
	private static final Set<WeakReference<MediaPlayer>> players = new HashSet<>();

	private final WeakReference<MediaPlayer> mSelf = new WeakReference<>(this);
	private final ATLLoadedApp mApp = ATLLoadedApp.ofCurrentThread(); // the service's, the constructing thread's
	private volatile long mNativeContext; // android_media_MediaPlayer.c's, under its lock
	private EventHandler mEventHandler;
	// from an event's take off the native queue to its post, so none of an old source follows a reset
	private final Object mEventLock = new Object();
	private final int[] mEvent = new int[3];
	private final Object mSourceLock = new Object(); // before mEventLock
	private ATLMediaSource mSource;

	private SurfaceHolder mSurfaceHolder;
	private PowerManager.WakeLock mWakeLock = null;
	private boolean mScreenOnWhilePlaying;
	private boolean mStayAwake;
	private int mStreamType = AudioManager.STREAM_MUSIC;
	private volatile AudioAttributes mAttributes = new AudioAttributes.Builder().build();
	private volatile int mSessionId = AudioManager.newSessionId();
	private int mAudioFallbackMode = PlaybackParams.AUDIO_FALLBACK_MODE_DEFAULT;
	private int mAudioStretchMode = PlaybackParams.AUDIO_STRETCH_MODE_DEFAULT;
	private SyncParams mSyncParams = defaultSyncParams();

	public MediaPlayer() {
		Looper looper;
		if ((looper = Looper.myLooper()) != null) {
			mEventHandler = new EventHandler(this, looper);
		} else if ((looper = Looper.getMainLooper()) != null) {
			mEventHandler = new EventHandler(this, looper);
		} else {
			mEventHandler = null;
		}
		native_setup(mSelf);
		synchronized (players) {
			players.add(mSelf);
		}
	}

	public MediaPlayer(@NonNull Context context) {
		this();
		Objects.requireNonNull(context);
	}

	public static MediaPlayer create(Context context, Uri uri) {
		return create(context, uri, null);
	}

	public static MediaPlayer create(Context context, Uri uri, SurfaceHolder holder) {
		return create(context, uri, holder, null, AudioManager.AUDIO_SESSION_ID_GENERATE);
	}

	public static MediaPlayer create(Context context, Uri uri, SurfaceHolder holder,
	                                 AudioAttributes audioAttributes, int audioSessionId) {
		MediaPlayer mp = createIdle(audioAttributes, audioSessionId);
		try {
			mp.setDataSource(context, uri);
			if (holder != null) {
				mp.setDisplay(holder);
			}
			mp.prepare();
			return mp;
		} catch (IOException | IllegalArgumentException | SecurityException ex) {
			Log.d(TAG, "create failed:", ex);
		}
		mp.release();
		return null;
	}

	public static MediaPlayer create(Context context, int resid) {
		return create(context, resid, null, AudioManager.AUDIO_SESSION_ID_GENERATE);
	}

	public static MediaPlayer create(Context context, int resid, AudioAttributes audioAttributes, int audioSessionId) {
		MediaPlayer mp = createIdle(audioAttributes, audioSessionId);
		try (AssetFileDescriptor afd = context.getResources().openRawResourceFd(resid)) {
			mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
			mp.prepare();
			return mp;
		} catch (IOException | IllegalArgumentException | SecurityException ex) {
			Log.d(TAG, "create failed:", ex);
		}
		mp.release();
		return null;
	}

	private static MediaPlayer createIdle(AudioAttributes audioAttributes, int audioSessionId) {
		MediaPlayer mp = new MediaPlayer();
		if (audioAttributes != null)
			mp.setAudioAttributes(audioAttributes);
		if (audioSessionId != AudioManager.AUDIO_SESSION_ID_GENERATE)
			mp.setAudioSessionId(audioSessionId);
		return mp;
	}

	public void setDataSource(@NonNull Context context, @NonNull Uri uri)
	    throws IOException, IllegalArgumentException, SecurityException, IllegalStateException {
		setDataSource(context, uri, null, null);
	}

	public void setDataSource(@NonNull Context context, @NonNull Uri uri, @Nullable Map<String, String> headers)
	    throws IOException, IllegalArgumentException, SecurityException, IllegalStateException {
		setDataSource(context, uri, headers, null);
	}

	public void setDataSource(@NonNull Context context, @NonNull Uri uri, @Nullable Map<String, String> headers,
	                          @Nullable List<HttpCookie> cookies) throws IOException {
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
		String scheme = uri.getScheme();
		if (ContentResolver.SCHEME_FILE.equals(scheme)) {
			setDataSource(uri.getPath());
		} else if (ContentResolver.SCHEME_CONTENT.equals(scheme) || ContentResolver.SCHEME_ANDROID_RESOURCE.equals(scheme)) {
			Uri actual = uri;
			if (RingtoneManager.isDefault(uri))
				actual = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.getDefaultType(uri));
			setResolvedDataSource(context.getContentResolver(), uri, actual);
		} else {
			setDataSource(uri.toString(), headers, cookies);
		}
	}

	private void setResolvedDataSource(ContentResolver resolver, Uri uri, Uri actual) throws IOException {
		try (AssetFileDescriptor afd = actual == null ? null : resolver.openAssetFileDescriptor(actual, "r")) {
			if (afd != null) {
				setDataSource(afd);
				return;
			}
		} catch (NullPointerException | SecurityException ex) {
			throw new IOException("setDataSource failed: " + uri, ex);
		}
		throw new IOException("setDataSource failed: nothing at " + uri);
	}

	public void setDataSource(String path)
	    throws IOException, IllegalArgumentException, SecurityException, IllegalStateException {
		setDataSource(path, null, null);
	}

	/** @hide */
	public void setDataSource(String path, Map<String, String> headers)
	    throws IOException, IllegalArgumentException, SecurityException, IllegalStateException {
		setDataSource(path, headers, null);
	}

	private void setDataSource(String path, Map<String, String> headers, List<HttpCookie> cookies) throws IOException {
		Uri uri = Uri.parse(path);
		String scheme = uri.getScheme();
		if ("file".equals(scheme)) {
			path = uri.getPath();
		} else if (ContentResolver.SCHEME_CONTENT.equals(scheme)) {
			setResolvedDataSource(ATLLoadedApp.ofCurrentThreadOrThrow().getApplication().getContentResolver(), uri, uri);
			return;
		} else if (scheme != null) {
			setSource(ATLMediaSource.ofUrl(path, headers, cookies));
			return;
		}
		try (FileInputStream is = new FileInputStream(path)) {
			setDataSource(is.getFD());
		}
	}

	public void setDataSource(@NonNull AssetFileDescriptor afd)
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

	public void setDataSource(FileDescriptor fd) throws IOException, IllegalArgumentException, IllegalStateException {
		// intentionally less than LONG_MAX
		setDataSource(fd, 0, 0x7ffffffffffffffL);
	}

	public void setDataSource(FileDescriptor fd, long offset, long length)
	    throws IOException, IllegalArgumentException, IllegalStateException {
		if (fd == null)
			throw new IllegalArgumentException();
		setSource(ATLMediaSource.of(fd, offset, length));
	}

	public void setDataSource(MediaDataSource dataSource) throws IllegalArgumentException, IllegalStateException {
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
				mAudioFallbackMode = PlaybackParams.AUDIO_FALLBACK_MODE_DEFAULT;
				mAudioStretchMode = PlaybackParams.AUDIO_STRETCH_MODE_DEFAULT;
				mSyncParams = defaultSyncParams();
			}
		} finally {
			if (unused != null)
				unused.close();
		}
	}

	public void prepare() throws IOException, IllegalStateException {
		native_wait(prepare(true));
	}

	public void prepareAsync() throws IllegalStateException {
		prepare(false);
	}

	private long prepare(boolean sync) {
		long[] prepare = new long[1];
		ATLMediaSource source;
		synchronized (mSourceLock) {
			if (!native_prepare(sync, prepare))
				return prepare[0];
			source = mSource;
		}
		if (sync)
			openSource(prepare[0], source);
		else
			new Thread(() -> openSource(prepare[0], source), "MediaPlayer prepare").start();
		return prepare[0];
	}

	private void openSource(long prepare, ATLMediaSource source) {
		String path = null;
		try {
			path = source.open();
		} catch (IOException | RuntimeException e) { // a MediaDataSource's too
			Log.e(TAG, "can't read the source", e);
		}
		if (!native_open(prepare, path, source.user_agent, source.cookies))
			source.close();
	}

	public void start() throws IllegalStateException {
		stayAwake(true);
		native_start();
		timeChanged();
	}

	public void stop() throws IllegalStateException {
		stayAwake(false);
		native_stop();
		timeChanged();
	}

	public void pause() throws IllegalStateException {
		stayAwake(false);
		native_pause();
		timeChanged();
	}

	public boolean isPlaying() {
		return native_isPlaying();
	}

	public void setDisplay(SurfaceHolder sh) {
		native_getState(); // throws once released
		mSurfaceHolder = sh;
		tellNoPicture(sh);
		updateSurfaceScreenOn();
	}

	public void setSurface(Surface surface) {
		native_getState();
		if (mScreenOnWhilePlaying && surface != null) {
			Log.w(TAG, "setScreenOnWhilePlaying(true) is ineffective for Surface");
		}
		mSurfaceHolder = null;
		tellNoPicture(surface);
		updateSurfaceScreenOn();
	}

	private static void tellNoPicture(Object display) {
		ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
		if (display != null && app != null && told_no_picture.add(app))
			Log.w(TAG, "a video plays its sound only, with no picture");
	}

	public void setVideoScalingMode(int mode) {
		if (mode != VIDEO_SCALING_MODE_SCALE_TO_FIT && mode != VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING) {
			throw new IllegalArgumentException("Scaling mode " + mode + " is not supported");
		}
		invokable();
	}

	// the state MediaPlayer.invoke needs in AOSP's Java and C++
	private int invokable() {
		int state = native_getState();
		if (state == STATE_IDLE || state == STATE_ERROR)
			throw new RuntimeException("failure code: " + INVALID_OPERATION);
		return state;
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

	public void setScreenOnWhilePlaying(boolean screenOn) {
		if (mScreenOnWhilePlaying != screenOn) {
			if (screenOn && mSurfaceHolder == null) {
				Log.w(TAG, "setScreenOnWhilePlaying(true) is ineffective without a SurfaceHolder");
			}
			mScreenOnWhilePlaying = screenOn;
			updateSurfaceScreenOn();
		}
	}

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

	// 0: AOSP's answer with no display surface
	public int getVideoWidth() {
		native_getState();
		return 0;
	}

	public int getVideoHeight() {
		native_getState();
		return 0;
	}

	/** Empty: no backend counts any. */
	public PersistableBundle getMetrics() {
		native_getState();
		return new PersistableBundle();
	}

	public final static class MetricsConstants {
		private MetricsConstants() {}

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

	public void setPlaybackParams(@NonNull PlaybackParams params) {
		PlaybackParams rate = getPlaybackParams();
		if ((params.mSet & PlaybackParams.SET_SPEED) != 0)
			rate.setSpeed(params.getSpeed());
		if ((params.mSet & PlaybackParams.SET_PITCH) != 0)
			rate.setPitch(params.getPitch());
		if ((params.mSet & PlaybackParams.SET_AUDIO_FALLBACK_MODE) != 0)
			rate.setAudioFallbackMode(params.getAudioFallbackMode());
		if ((params.mSet & PlaybackParams.SET_AUDIO_STRETCH_MODE) != 0)
			rate.setAudioStretchMode(params.getAudioStretchMode());
		if (params.mSet == 0)
			return;
		native_setSpeed(rate.getSpeed(), rate.getPitch());
		mAudioFallbackMode = rate.getAudioFallbackMode();
		mAudioStretchMode = rate.getAudioStretchMode();
		timeChanged();
	}

	@NonNull
	public PlaybackParams getPlaybackParams() {
		return new PlaybackParams()
		    .setSpeed(native_getSpeed())
		    .setPitch(1.0f)
		    .setAudioFallbackMode(mAudioFallbackMode)
		    .setAudioStretchMode(mAudioStretchMode);
	}

	// AVSyncSettings'
	private static SyncParams defaultSyncParams() {
		return new SyncParams().allowDefaults().setTolerance(.044f);
	}

	/* As NuPlayer's: only the default source, and nothing once it plays. */
	public void setSyncParams(@NonNull SyncParams params) {
		SyncParams sync = getSyncParams();
		if ((params.mSet & SyncParams.SET_SYNC_SOURCE) != 0)
			sync.setSyncSource(params.getSyncSource());
		if ((params.mSet & SyncParams.SET_AUDIO_ADJUST_MODE) != 0)
			sync.setAudioAdjustMode(params.getAudioAdjustMode());
		if ((params.mSet & SyncParams.SET_TOLERANCE) != 0)
			sync.setTolerance(params.getTolerance());
		if (params.mSet == 0)
			return;
		if (sync.getSyncSource() != SyncParams.SYNC_SOURCE_DEFAULT)
			throw new IllegalArgumentException();
		if ((native_getState() & (STATE_STARTED | STATE_PAUSED | STATE_STOPPED | STATE_COMPLETE)) != 0)
			throw new IllegalStateException();
		mSyncParams = sync;
	}

	@NonNull
	public SyncParams getSyncParams() {
		if (native_getState() == STATE_IDLE)
			throw new IllegalStateException();
		return new SyncParams()
		    .setSyncSource(mSyncParams.getSyncSource())
		    .setAudioAdjustMode(mSyncParams.getAudioAdjustMode())
		    .setTolerance(mSyncParams.getTolerance());
	}

	public void seekTo(long msec, int mode) {
		if (mode < SEEK_PREVIOUS_SYNC || mode > SEEK_CLOSEST) {
			throw new IllegalArgumentException("Illegal seek mode: " + mode);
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

	@Nullable
	public MediaTimestamp getTimestamp() {
		return timestamp();
	}

	// natives only: timeChanged holds mEventLock, under which no app override may run
	private MediaTimestamp timestamp() {
		try {
			return new MediaTimestamp(native_getCurrentPosition() * 1000L, System.nanoTime(), native_isPlaying() ? native_getSpeed() : 0.f);
		} catch (IllegalStateException e) {
			return null;
		}
	}

	public int getCurrentPosition() {
		return native_getCurrentPosition();
	}

	public native int getDuration();

	public native void setNextMediaPlayer(MediaPlayer next);

	public void release() {
		stayAwake(false);
		updateSurfaceScreenOn();
		mOnPreparedListener = null;
		mOnBufferingUpdateListener = null;
		mOnCompletionListener = null;
		mOnSeekCompleteListener = null;
		mOnErrorListener = null;
		mOnInfoListener = null;
		mOnVideoSizeChangedListener = null;
		mOnTimedTextListener = null;
		mOnTimedMetaDataAvailableListener = null;
		clearOnMediaTimeDiscontinuityListener();
		end();
	}

	private void end() {
		synchronized (players) {
			players.remove(mSelf);
		}
		native_release();
		closeSource();
	}

	public void reset() {
		stayAwake(false);
		ATLMediaSource source;
		synchronized (mSourceLock) {
			synchronized (mEventLock) {
				native_reset();
				// make sure none of the listeners get called anymore
				if (mEventHandler != null) {
					mEventHandler.removeCallbacksAndMessages(null);
				}
			}
			source = mSource;
			mSource = null;
		}
		if (source != null)
			source.close();
	}

	private void closeSource() {
		ATLMediaSource source;
		synchronized (mSourceLock) {
			source = mSource;
			mSource = null;
		}
		if (source != null)
			source.close();
	}

	public void setAudioStreamType(int streamtype) {
		if (streamtype == AudioManager.STREAM_ACCESSIBILITY)
			throw new IllegalArgumentException("Use of STREAM_ACCESSIBILITY is reserved for volume control");
		if ((native_getState() & STATES_PLAYABLE) != 0) {
			if (mStreamType != streamtype)
				native_error(INVALID_OPERATION);
			return;
		}
		mStreamType = streamtype;
		mAttributes = new AudioAttributes.Builder().setInternalLegacyStreamType(streamtype).build();
	}

	public void setAudioAttributes(AudioAttributes attributes) throws IllegalArgumentException {
		if (attributes == null) {
			throw new IllegalArgumentException("Cannot set AudioAttributes to null");
		}
		if ((native_getState() & STATES_PLAYABLE) != 0) {
			Log.e(TAG, "the audio attributes can't change after prepare");
			return;
		}
		mAttributes = attributes;
	}

	public native void setLooping(boolean looping);

	public native boolean isLooping();

	public native void setVolume(float leftVolume, float rightVolume);

	/** @hide */
	public void setVolume(float volume) {
		setVolume(volume, volume);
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
		native_getState();
		return mSessionId;
	}

	// no effects exist to attach
	public void attachAuxEffect(int effectId) {
		int state = native_getState();
		if (state == STATE_IDLE || state == STATE_ERROR)
			native_error(INVALID_OPERATION);
	}

	public void setAuxEffectSendLevel(float level) {
		native_getState();
	}

	static public class TrackInfo implements Parcelable {
		public static final int MEDIA_TRACK_TYPE_UNKNOWN = 0;
		public static final int MEDIA_TRACK_TYPE_VIDEO = 1;
		public static final int MEDIA_TRACK_TYPE_AUDIO = 2;
		public static final int MEDIA_TRACK_TYPE_TIMEDTEXT = 3;
		public static final int MEDIA_TRACK_TYPE_SUBTITLE = 4;
		public static final int MEDIA_TRACK_TYPE_METADATA = 5;

		private final int mTrackType;

		TrackInfo(int type) {
			mTrackType = type;
		}

		public int getTrackType() {
			return mTrackType;
		}

		public String getLanguage() {
			return "und";
		}

		// a format only for a timed text or a subtitle track
		public MediaFormat getFormat() {
			return null;
		}

		@Override
		public int describeContents() {
			return 0;
		}

		@Override
		public void writeToParcel(Parcel dest, int flags) {
			dest.writeInt(mTrackType);
		}

		@Override
		public String toString() {
			return getClass().getName() + "{" + (mTrackType == MEDIA_TRACK_TYPE_AUDIO ? "AUDIO" : "UNKNOWN") + "}";
		}

		static final Parcelable.Creator<TrackInfo> CREATOR = new Parcelable.Creator<TrackInfo>() {
			@Override
			public TrackInfo createFromParcel(Parcel in) {
				return new TrackInfo(in.readInt());
			}

			@Override
			public TrackInfo[] newArray(int size) {
				return new TrackInfo[size];
			}
		};
	}

	/** The audio track only, once prepared. */
	public TrackInfo[] getTrackInfo() throws IllegalStateException {
		boolean prepared = (invokable() & (STATES_PLAYABLE | STATE_STOPPED)) != 0;
		return prepared ? new TrackInfo[] {new TrackInfo(TrackInfo.MEDIA_TRACK_TYPE_AUDIO)} : new TrackInfo[0];
	}

	public int getSelectedTrack(int trackType) throws IllegalStateException {
		return trackType == TrackInfo.MEDIA_TRACK_TYPE_AUDIO && getTrackInfo().length != 0 ? 0 : -1;
	}

	public void selectTrack(int index) throws IllegalStateException {
		invokable();
	}

	public void deselectTrack(int index) throws IllegalStateException {
		// only a timed text or a subtitle track can be deselected; AOSP ignores a bad index
		if (index >= 0 && index < getTrackInfo().length)
			throw new RuntimeException("failure code: " + INVALID_OPERATION);
	}

	public void addTimedTextSource(String path, String mimeType)
	    throws IOException, IllegalArgumentException, IllegalStateException {
		throw noTimedText(mimeType);
	}

	public void addTimedTextSource(Context context, Uri uri, String mimeType)
	    throws IOException, IllegalArgumentException, IllegalStateException {
		throw noTimedText(mimeType);
	}

	public void addTimedTextSource(FileDescriptor fd, String mimeType)
	    throws IllegalArgumentException, IllegalStateException {
		throw noTimedText(mimeType);
	}

	public void addTimedTextSource(FileDescriptor fd, long offset, long length, String mime)
	    throws IllegalArgumentException, IllegalStateException {
		throw noTimedText(mime);
	}

	private static IllegalArgumentException noTimedText(String mimeType) {
		return new IllegalArgumentException("Illegal mimeType for timed text source: " + mimeType);
	}

	public void prepareDrm(@NonNull UUID uuid) {
		throw new IllegalStateException("prepareDrm(): Wrong usage: The player must be prepared and "
		                                + "DRM info be retrieved before this call.");
	}

	@Override
	protected void finalize() {
		end();
	}

	private class EventHandler extends Handler {
		private final MediaPlayer mMediaPlayer;

		EventHandler(MediaPlayer mp, Looper looper) {
			super(looper);
			mMediaPlayer = mp;
		}

		@Override
		public void handleMessage(Message msg) {
			if (mMediaPlayer.mNativeContext == 0) {
				Log.w(TAG, "mediaplayer went away with unhandled events");
				return;
			}
			switch (msg.what) {
				case MEDIA_PREPARED:
					OnPreparedListener onPreparedListener = mOnPreparedListener;
					if (onPreparedListener != null)
						onPreparedListener.onPrepared(mMediaPlayer);
					return;

				case MEDIA_PLAYBACK_COMPLETE:
					timeChanged();
					OnCompletionListener onCompletionListener = mOnCompletionListener;
					if (onCompletionListener != null)
						onCompletionListener.onCompletion(mMediaPlayer);
					stayAwake(false);
					return;

				case MEDIA_BUFFERING_UPDATE:
					OnBufferingUpdateListener onBufferingUpdateListener = mOnBufferingUpdateListener;
					if (onBufferingUpdateListener != null)
						onBufferingUpdateListener.onBufferingUpdate(mMediaPlayer, msg.arg1);
					return;

				case MEDIA_SEEK_COMPLETE:
					timeChanged();
					OnSeekCompleteListener onSeekCompleteListener = mOnSeekCompleteListener;
					if (onSeekCompleteListener != null)
						onSeekCompleteListener.onSeekComplete(mMediaPlayer);
					return;

				case MEDIA_ERROR:
					Log.e(TAG, "Error (" + msg.arg1 + "," + msg.arg2 + ")");
					timeChanged();
					boolean error_was_handled = false;
					OnErrorListener onErrorListener = mOnErrorListener;
					if (onErrorListener != null)
						error_was_handled = onErrorListener.onError(mMediaPlayer, msg.arg1, msg.arg2);
					OnCompletionListener onErrorCompletionListener = mOnCompletionListener;
					if (onErrorCompletionListener != null && !error_was_handled)
						onErrorCompletionListener.onCompletion(mMediaPlayer);
					stayAwake(false);
					return;

				case MEDIA_INFO:
					// AOSP calls start() for it; a pause() since must stay one
					if (msg.arg1 == MEDIA_INFO_STARTED_AS_NEXT && playing()) {
						stayAwake(true);
						timeChanged();
					}
					OnInfoListener onInfoListener = mOnInfoListener;
					if (onInfoListener != null)
						onInfoListener.onInfo(mMediaPlayer, msg.arg1, msg.arg2);
					return;

				case MEDIA_TIME_DISCONTINUITY:
					OnMediaTimeDiscontinuityListener mediaTimeListener;
					Handler mediaTimeHandler;
					synchronized (mMediaPlayer) {
						mediaTimeListener = mOnMediaTimeDiscontinuityListener;
						mediaTimeHandler = mOnMediaTimeDiscontinuityHandler;
					}
					if (mediaTimeListener == null)
						return;
					MediaTimestamp timestamp = (MediaTimestamp)msg.obj;
					if (mediaTimeHandler == null)
						mediaTimeListener.onMediaTimeDiscontinuity(mMediaPlayer, timestamp);
					else
						mediaTimeHandler.post(() -> mediaTimeListener.onMediaTimeDiscontinuity(mMediaPlayer, timestamp));
					return;

				default:
					Log.e(TAG, "Unknown message type " + msg.what);
					return;
			}
		}
	}

	// from the delivery thread: posts the native player's events to the Looper of its MediaPlayer
	private static void postEvents(Object mediaplayer_ref) {
		MediaPlayer mp = (MediaPlayer)((WeakReference<?>)mediaplayer_ref).get();
		if (mp == null)
			return;
		synchronized (mp.mEventLock) {
			int[] event = mp.mEvent;
			while (mp.native_next(event)) {
				if (mp.mEventHandler != null)
					mp.mEventHandler.sendMessage(mp.mEventHandler.obtainMessage(event[0], event[1], event[2]));
			}
		}
	}

	// false too for one another thread has released; no app override runs, as focus's lock may be held
	private boolean playing() {
		try {
			return native_isPlaying();
		} catch (IllegalStateException e) {
			return false;
		}
	}

	private static List<MediaPlayer> livePlayers() {
		List<MediaPlayer> live = new ArrayList<>();
		synchronized (players) {
			for (WeakReference<MediaPlayer> ref : players) {
				MediaPlayer player = ref.get();
				if (player != null)
					live.add(player);
			}
		}
		return live;
	}

	// whether a player of STREAM_MUSIC plays in the VM
	static boolean isMusicActive() {
		for (MediaPlayer player : livePlayers()) {
			if (AudioAttributes.toLegacyStreamType(player.mAttributes) == AudioManager.STREAM_MUSIC && player.playing())
				return true;
		}
		return false;
	}

	/** @hide Whether a player of app's that plays speech plays: framework ducking would garble it. */
	public static boolean atlPlaysSpeech(ATLLoadedApp app) {
		for (MediaPlayer player : livePlayers()) {
			if (player.mApp == app && player.mAttributes.getContentType() == AudioAttributes.CONTENT_TYPE_SPEECH && player.playing())
				return true;
		}
		return false;
	}

	// the media clock's rate or place changed other than by playing on
	private void timeChanged() {
		synchronized (this) {
			if (mOnMediaTimeDiscontinuityListener == null || mEventHandler == null)
				return;
		}
		synchronized (mEventLock) {
			MediaTimestamp timestamp = null;
			try {
				int state = native_getState();
				if (state == STATE_IDLE) // reset meanwhile
					return;
				if ((state & STATES_PLAYABLE) != 0)
					timestamp = timestamp();
			} catch (IllegalStateException e) { // released meanwhile
				return;
			}
			mEventHandler.sendMessage(mEventHandler.obtainMessage(MEDIA_TIME_DISCONTINUITY,
			                                                      timestamp != null ? timestamp : MediaTimestamp.TIMESTAMP_UNKNOWN));
		}
	}

	public interface OnPreparedListener {
		void onPrepared(MediaPlayer mp);
	}

	public void setOnPreparedListener(OnPreparedListener listener) {
		mOnPreparedListener = listener;
	}

	private OnPreparedListener mOnPreparedListener;

	public interface OnCompletionListener {
		void onCompletion(MediaPlayer mp);
	}

	public void setOnCompletionListener(OnCompletionListener listener) {
		mOnCompletionListener = listener;
	}

	private OnCompletionListener mOnCompletionListener;

	public interface OnBufferingUpdateListener {
		void onBufferingUpdate(MediaPlayer mp, int percent);
	}

	public void setOnBufferingUpdateListener(OnBufferingUpdateListener listener) {
		mOnBufferingUpdateListener = listener;
	}

	private OnBufferingUpdateListener mOnBufferingUpdateListener;

	public interface OnSeekCompleteListener {
		public void onSeekComplete(MediaPlayer mp);
	}

	public void setOnSeekCompleteListener(OnSeekCompleteListener listener) {
		mOnSeekCompleteListener = listener;
	}

	private OnSeekCompleteListener mOnSeekCompleteListener;

	public interface OnVideoSizeChangedListener {
		public void onVideoSizeChanged(MediaPlayer mp, int width, int height);
	}

	/** Never called: no picture is drawn. */
	public void setOnVideoSizeChangedListener(OnVideoSizeChangedListener listener) {
		mOnVideoSizeChangedListener = listener;
	}

	private OnVideoSizeChangedListener mOnVideoSizeChangedListener;

	public interface OnTimedTextListener {
		public void onTimedText(MediaPlayer mp, TimedText text);
	}

	/** Never called: no timed text is read. */
	public void setOnTimedTextListener(OnTimedTextListener listener) {
		mOnTimedTextListener = listener;
	}

	private OnTimedTextListener mOnTimedTextListener;

	public interface OnMediaTimeDiscontinuityListener {
		public void onMediaTimeDiscontinuity(@NonNull MediaPlayer mp, @NonNull MediaTimestamp mts);
	}

	public void setOnMediaTimeDiscontinuityListener(@NonNull OnMediaTimeDiscontinuityListener listener, @NonNull Handler handler) {
		if (listener == null) {
			throw new IllegalArgumentException("Illegal null listener");
		}
		if (handler == null) {
			throw new IllegalArgumentException("Illegal null handler");
		}
		setOnMediaTimeDiscontinuityListenerInt(listener, handler);
	}

	public void setOnMediaTimeDiscontinuityListener(@NonNull OnMediaTimeDiscontinuityListener listener) {
		if (listener == null) {
			throw new IllegalArgumentException("Illegal null listener");
		}
		setOnMediaTimeDiscontinuityListenerInt(listener, null);
	}

	public void clearOnMediaTimeDiscontinuityListener() {
		setOnMediaTimeDiscontinuityListenerInt(null, null);
	}

	private void setOnMediaTimeDiscontinuityListenerInt(@Nullable OnMediaTimeDiscontinuityListener listener, @Nullable Handler handler) {
		synchronized (this) {
			mOnMediaTimeDiscontinuityListener = listener;
			mOnMediaTimeDiscontinuityHandler = handler;
		}
	}

	private OnMediaTimeDiscontinuityListener mOnMediaTimeDiscontinuityListener;
	private Handler mOnMediaTimeDiscontinuityHandler;

	public interface OnTimedMetaDataAvailableListener {
		public void onTimedMetaDataAvailable(MediaPlayer mp, TimedMetaData data);
	}

	/** Never called: no backend reports a stream's ID3 tags. */
	public void setOnTimedMetaDataAvailableListener(OnTimedMetaDataAvailableListener listener) {
		mOnTimedMetaDataAvailableListener = listener;
	}

	private OnTimedMetaDataAvailableListener mOnTimedMetaDataAvailableListener;

	public interface OnErrorListener {
		boolean onError(MediaPlayer mp, int what, int extra);
	}

	public void setOnErrorListener(OnErrorListener listener) {
		mOnErrorListener = listener;
	}

	private OnErrorListener mOnErrorListener;

	public interface OnInfoListener {
		boolean onInfo(MediaPlayer mp, int what, int extra);
	}

	public void setOnInfoListener(OnInfoListener listener) {
		mOnInfoListener = listener;
	}

	private OnInfoListener mOnInfoListener;

	/* Like the public ones, they throw IllegalStateException after a release, except native_open,
	 * native_next and native_release. A call the state doesn't allow throws what AOSP's throws, or
	 * becomes a MEDIA_ERROR event where AOSP's does. */
	private native void native_setup(Object mediaplayer_this);
	private native void native_release();
	private native void native_setDataSource();
	// whether native_open(prepare[0]) is to follow
	private native boolean native_prepare(boolean sync, long[] prepare);
	// path null: the source can't be read; false: the prepare is over
	private native boolean native_open(long prepare, String path, String userAgent, String[] cookies);
	private native void native_wait(long prepare) throws IOException;
	private native void native_start();
	private native void native_stop();
	private native void native_pause();
	private native boolean native_isPlaying();
	private native int native_getCurrentPosition();
	private native void native_seekTo(int msec, int mode);
	private native void native_reset();
	private native void native_setSpeed(float speed, float pitch);
	private native float native_getSpeed();
	private native int native_getState();
	private native void native_error(int status);
	// the next event's what, arg1 and arg2; false: none
	private native boolean native_next(int[] event);
}
