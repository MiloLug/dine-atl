/*
 * Portions Copyright (C) 2012 The Android Open Source Project, from
 * media/java/android/media/MediaExtractor.java, media/jni/android_media_MediaExtractor.cpp and
 * frameworks/av media/libstagefright/NuMediaExtractor.cpp at android-16.0.0_r4, Apache License 2.0;
 * see licensing/AOSP.md.
 */
package android.media;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.atl.ATLMediaSource;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.PersistableBundle;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * AOSP's MediaExtractor over the media slot's extractor (src/slots/media.h): local sources only
 * (:=general-todo::ATL-389=:), which become a file first (ATLMediaSource), without DRM.
 */
public final class MediaExtractor {
	public static final int SEEK_TO_PREVIOUS_SYNC = 0;
	public static final int SEEK_TO_NEXT_SYNC = 1;
	public static final int SEEK_TO_CLOSEST_SYNC = 2;

	/** @hide */
	@IntDef({
	    SEEK_TO_PREVIOUS_SYNC,
	    SEEK_TO_NEXT_SYNC,
	    SEEK_TO_CLOSEST_SYNC,
	})
	@Retention(RetentionPolicy.SOURCE)
	public @interface SeekMode {}

	public static final int SAMPLE_FLAG_SYNC = 1;
	public static final int SAMPLE_FLAG_ENCRYPTED = 2;
	public static final int SAMPLE_FLAG_PARTIAL_FRAME = 4;

	/** @hide */
	@IntDef(flag = true, value = {
	                         SAMPLE_FLAG_SYNC,
	                         SAMPLE_FLAG_ENCRYPTED,
	                         SAMPLE_FLAG_PARTIAL_FRAME,
	                     })
	@Retention(RetentionPolicy.SOURCE)
	public @interface SampleFlag {}

	// places in the arrays the natives fill
	private static final int FORMAT_DURATION = 0;
	private static final int FORMAT_MAX_SAMPLE = 1;
	private static final int FORMAT_RATE = 2;
	private static final int FORMAT_CHANNELS = 3;
	private static final int FORMAT_WIDTH = 4;
	private static final int FORMAT_HEIGHT = 5;
	private static final int FORMAT_FRAME_RATE = 6;
	private static final int FORMAT_NUMBERS = 7;
	private static final int SAMPLE_TRACK = 0;
	private static final int SAMPLE_TIME = 1;
	private static final int SAMPLE_SIZE = 2;
	private static final int SAMPLE_FLAGS = 3;
	private static final int SAMPLE_NUMBERS = 4;

	private final Object mLock = new Object();
	private final Object mCancelLock = new Object(); // taken after mLock
	private volatile boolean mReleased;
	private ATLMediaSource mSource; // under mLock; set before its reading starts
	private long mNativeContext;    // 0: no source; read under one of the locks, set under both
	private final long[] mSample = new long[SAMPLE_NUMBERS];

	public MediaExtractor() {}

	public final void setDataSource(@NonNull MediaDataSource dataSource) throws IOException {
		if (dataSource == null) {
			throw new IllegalArgumentException();
		}
		setSource(ATLMediaSource.of(dataSource));
	}

	public final void setDataSource(@NonNull Context context, @NonNull Uri uri, @Nullable Map<String, String> headers) throws IOException {
		String scheme = uri.getScheme();
		if (scheme == null || scheme.equals("file")) {
			setDataSource(uri.getPath());
			return;
		}

		ContentResolver resolver = context.getContentResolver();
		try (AssetFileDescriptor fd = resolver.openAssetFileDescriptor(uri, "r")) {
			if (fd != null) {
				setDataSource(fd);
			}
			return;
		} catch (SecurityException | IOException ex) {
		}
		setDataSource(uri.toString(), headers);
	}

	/** The headers belong to the http(s) sources that aren't read. */
	public final void setDataSource(@NonNull String path, @Nullable Map<String, String> headers) throws IOException {
		setDataSource(path);
	}

	public final void setDataSource(@NonNull String path) throws IOException {
		synchronized (mLock) {
			checkReleased();
		}
		if (path == null) {
			throw new IllegalArgumentException();
		}
		if (path.regionMatches(true, 0, "file://", 0, 7)) {
			path = path.substring(7);
		}
		try (FileInputStream is = new FileInputStream(path)) {
			setDataSource(is.getFD());
		}
	}

	public final void setDataSource(@NonNull AssetFileDescriptor afd) throws IOException, IllegalArgumentException, IllegalStateException {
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

	public final void setDataSource(@NonNull FileDescriptor fd) throws IOException {
		setDataSource(fd, 0, 0x7ffffffffffffffL);
	}

	public final void setDataSource(@NonNull FileDescriptor fd, long offset, long length) throws IOException {
		synchronized (mLock) {
			checkReleased();
		}
		if (fd == null) {
			throw new IllegalArgumentException();
		}
		setSource(ATLMediaSource.of(fd, offset, length));
	}

	// reads outside mLock: a release meanwhile ends it
	private void setSource(ATLMediaSource source) throws IOException {
		long opened = 0;
		boolean taken = false;
		try {
			synchronized (mLock) {
				checkReleased();
				if (mSource != null) {
					throw new IOException("Failed to instantiate extractor.");
				}
				mSource = source;
				taken = true;
			}
			opened = native_open(source.open());
			if (opened == 0) {
				throw new IOException("Failed to instantiate extractor.");
			}
		} finally {
			boolean kept;
			synchronized (mLock) {
				kept = opened != 0 && !mReleased;
				if (kept) {
					setNativeContext(opened);
				} else if (taken) {
					mSource = null;
				}
			}
			if (!kept) {
				if (opened != 0) {
					native_close(opened);
				}
				source.close();
			}
		}
	}

	private void checkReleased() {
		if (mReleased) {
			throw new IllegalStateException();
		}
	}

	private boolean hasSource() {
		checkReleased();
		return mNativeContext != 0;
	}

	@Override
	protected void finalize() {
		release();
	}

	public final void release() {
		ATLMediaSource source;
		mReleased = true;
		synchronized (mCancelLock) {
			if (mNativeContext != 0) {
				native_cancel(mNativeContext); // else a read that waits keeps mLock
			}
		}
		synchronized (mLock) {
			long context = mNativeContext;
			setNativeContext(0);
			if (context != 0) {
				native_close(context);
			}
			source = mSource;
			mSource = null;
		}
		if (source != null) {
			source.close(); // calls the app
		}
	}

	private void setNativeContext(long context) {
		synchronized (mCancelLock) {
			mNativeContext = context;
		}
	}

	public final int getTrackCount() {
		synchronized (mLock) {
			return hasSource() ? native_count(mNativeContext) : 0;
		}
	}

	/** Null, as for a source without DRM. */
	@Nullable
	public Map<UUID, byte[]> getPsshInfo() {
		synchronized (mLock) {
			checkReleased();
			return null;
		}
	}

	@NonNull
	public MediaFormat getTrackFormat(int index) {
		long[] numbers = new long[FORMAT_NUMBERS];
		Object[] objects;
		synchronized (mLock) {
			objects = hasSource() ? native_format(mNativeContext, index, numbers) : null;
		}
		if (objects == null) {
			throw new IllegalArgumentException();
		}
		String mime = (String)objects[0];
		MediaFormat format = new MediaFormat();
		format.setString(MediaFormat.KEY_MIME, mime);
		if (objects[1] != null) {
			format.setString(MediaFormat.KEY_LANGUAGE, (String)objects[1]);
		}
		for (int i = 2; i < objects.length; i++) {
			if (objects[i] != null) {
				format.setByteBuffer("csd-" + (i - 2), ByteBuffer.wrap((byte[])objects[i]).order(ByteOrder.nativeOrder()));
			}
		}
		if (numbers[FORMAT_DURATION] >= 0) {
			format.setLong(MediaFormat.KEY_DURATION, numbers[FORMAT_DURATION]);
		}
		setKnown(format, MediaFormat.KEY_MAX_INPUT_SIZE, numbers[FORMAT_MAX_SAMPLE]);
		if (mime.startsWith("video/")) {
			format.setInteger(MediaFormat.KEY_WIDTH, (int)numbers[FORMAT_WIDTH]);
			format.setInteger(MediaFormat.KEY_HEIGHT, (int)numbers[FORMAT_HEIGHT]);
			setKnown(format, MediaFormat.KEY_FRAME_RATE, numbers[FORMAT_FRAME_RATE]);
		} else {
			format.setInteger(MediaFormat.KEY_SAMPLE_RATE, (int)numbers[FORMAT_RATE]);
			format.setInteger(MediaFormat.KEY_CHANNEL_COUNT, (int)numbers[FORMAT_CHANNELS]);
			if (mime.equals(MediaFormat.MIMETYPE_AUDIO_RAW)) {
				format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
			}
		}
		return format;
	}

	private static void setKnown(MediaFormat format, String key, long value) {
		if (value > 0) {
			format.setInteger(key, (int)value);
		}
	}

	public void selectTrack(int index) {
		select(index, true);
	}

	public void unselectTrack(int index) {
		select(index, false);
	}

	private void select(int index, boolean selected) {
		synchronized (mLock) {
			if (!hasSource() || !native_select(mNativeContext, index, selected)) {
				throw new IllegalArgumentException();
			}
		}
	}

	public void seekTo(long timeUs, @SeekMode int mode) {
		synchronized (mLock) {
			checkReleased();
			if (mode < SEEK_TO_PREVIOUS_SYNC || mode > SEEK_TO_CLOSEST_SYNC) {
				throw new IllegalArgumentException();
			}
			if (mNativeContext != 0 && timeUs >= 0) {
				native_seek(mNativeContext, timeUs, mode);
			}
		}
	}

	public boolean advance() {
		synchronized (mLock) {
			return hasSource() && native_advance(mNativeContext);
		}
	}

	public int readSampleData(@NonNull ByteBuffer byteBuf, int offset) {
		boolean direct = byteBuf.isDirect();
		int room = byteBuf.capacity() - offset;
		synchronized (mLock) {
			checkReleased();
			if (offset < 0 || room < 0) {
				throw new IllegalArgumentException();
			}
			byte[] array = direct ? null : byteBuf.array();
			int start = direct ? offset : byteBuf.arrayOffset() + offset;
			int size = mNativeContext != 0 ? native_read(mNativeContext, byteBuf, array, start, room) : -1;
			if (size < -1) {
				throw new IllegalArgumentException();
			}
			if (size >= 0) {
				byteBuf.limit(offset + size);
				byteBuf.position(offset);
			}
			return size;
		}
	}

	// under mLock: one of SAMPLE_*, -1 at the end
	private long sample(int what) {
		return hasSource() && native_sample(mNativeContext, mSample) ? mSample[what] : -1;
	}

	public int getSampleTrackIndex() {
		synchronized (mLock) {
			return (int)sample(SAMPLE_TRACK);
		}
	}

	public long getSampleTime() {
		synchronized (mLock) {
			return sample(SAMPLE_TIME);
		}
	}

	public long getSampleSize() {
		synchronized (mLock) {
			return sample(SAMPLE_SIZE);
		}
	}

	@SampleFlag
	public int getSampleFlags() {
		synchronized (mLock) {
			return (int)sample(SAMPLE_FLAGS);
		}
	}

	/** False, as for a sample that isn't encrypted. */
	public boolean getSampleCryptoInfo(@NonNull MediaCodec.CryptoInfo info) {
		synchronized (mLock) {
			checkReleased();
			return false;
		}
	}

	/** -1, as for every source that isn't cached. */
	public long getCachedDuration() {
		synchronized (mLock) {
			checkReleased();
			return -1;
		}
	}

	public boolean hasCacheReachedEndOfStream() {
		synchronized (mLock) {
			checkReleased();
			return true;
		}
	}

	/** Empty: no backend counts any. */
	public PersistableBundle getMetrics() {
		synchronized (mLock) {
			checkReleased();
			return new PersistableBundle();
		}
	}

	private static native long native_open(String path); // 0: nothing to take apart
	private static native void native_close(long extractor);
	private static native void native_cancel(long extractor); // beside another call
	private static native int native_count(long extractor);
	private static native Object[] native_format(long extractor, int index, long[] numbers); // null: no such track
	private static native boolean native_select(long extractor, int index, boolean selected);
	private static native void native_seek(long extractor, long timeUs, int mode);
	private static native boolean native_advance(long extractor);
	private static native int native_read(long extractor, ByteBuffer direct, byte[] array, int offset, int room);
	private static native boolean native_sample(long extractor, long[] sample);

	public final static class MetricsConstants {
		private MetricsConstants() {}

		public static final String FORMAT = "android.media.mediaextractor.fmt";
		public static final String MIME_TYPE = "android.media.mediaextractor.mime";
		public static final String TRACKS = "android.media.mediaextractor.ntrk";
	}
}
