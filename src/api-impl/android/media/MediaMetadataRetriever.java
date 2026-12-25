/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from
 * media/java/android/media/MediaMetadataRetriever.java and
 * media/jni/android_media_MediaMetadataRetriever.cpp at android-16.0.0_r4, Apache License 2.0; see
 * licensing/AOSP.md.
 */
package android.media;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.atl.ATLMediaSource;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.net.Uri;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AOSP's MediaMetadataRetriever over the media slot's metadata (src/slots/media.h): local sources only
 * (:=general-todo::ATL-389=:), and no frames of a video (:=atl-port::M9=:).
 */
public class MediaMetadataRetriever implements AutoCloseable {
	/* Copyright (C) 2008 The Android Open Source Project */
	public static final int OPTION_PREVIOUS_SYNC = 0x00;
	public static final int OPTION_NEXT_SYNC = 0x01;
	public static final int OPTION_CLOSEST_SYNC = 0x02;
	public static final int OPTION_CLOSEST = 0x03;

	public static final int METADATA_KEY_CD_TRACK_NUMBER = 0;
	public static final int METADATA_KEY_ALBUM = 1;
	public static final int METADATA_KEY_ARTIST = 2;
	public static final int METADATA_KEY_AUTHOR = 3;
	public static final int METADATA_KEY_COMPOSER = 4;
	public static final int METADATA_KEY_DATE = 5;
	public static final int METADATA_KEY_GENRE = 6;
	public static final int METADATA_KEY_TITLE = 7;
	public static final int METADATA_KEY_YEAR = 8;
	public static final int METADATA_KEY_DURATION = 9;
	public static final int METADATA_KEY_NUM_TRACKS = 10;
	public static final int METADATA_KEY_WRITER = 11;
	public static final int METADATA_KEY_MIMETYPE = 12;
	public static final int METADATA_KEY_ALBUMARTIST = 13;
	public static final int METADATA_KEY_DISC_NUMBER = 14;
	public static final int METADATA_KEY_COMPILATION = 15;
	public static final int METADATA_KEY_HAS_AUDIO = 16;
	public static final int METADATA_KEY_HAS_VIDEO = 17;
	public static final int METADATA_KEY_VIDEO_WIDTH = 18;
	public static final int METADATA_KEY_VIDEO_HEIGHT = 19;
	public static final int METADATA_KEY_BITRATE = 20;
	public static final int METADATA_KEY_TIMED_TEXT_LANGUAGES = 21;
	public static final int METADATA_KEY_IS_DRM = 22;
	public static final int METADATA_KEY_LOCATION = 23;
	public static final int METADATA_KEY_VIDEO_ROTATION = 24;
	public static final int METADATA_KEY_CAPTURE_FRAMERATE = 25;
	public static final int METADATA_KEY_HAS_IMAGE = 26;
	public static final int METADATA_KEY_IMAGE_COUNT = 27;
	public static final int METADATA_KEY_IMAGE_PRIMARY = 28;
	public static final int METADATA_KEY_IMAGE_WIDTH = 29;
	public static final int METADATA_KEY_IMAGE_HEIGHT = 30;
	public static final int METADATA_KEY_IMAGE_ROTATION = 31;
	public static final int METADATA_KEY_VIDEO_FRAME_COUNT = 32;
	public static final int METADATA_KEY_EXIF_OFFSET = 33;
	public static final int METADATA_KEY_EXIF_LENGTH = 34;
	public static final int METADATA_KEY_COLOR_STANDARD = 35;
	public static final int METADATA_KEY_COLOR_TRANSFER = 36;
	public static final int METADATA_KEY_COLOR_RANGE = 37;
	public static final int METADATA_KEY_SAMPLERATE = 38;
	public static final int METADATA_KEY_BITS_PER_SAMPLE = 39;
	public static final int METADATA_KEY_VIDEO_CODEC_MIME_TYPE = 40;
	public static final int METADATA_KEY_XMP_OFFSET = 41;
	public static final int METADATA_KEY_XMP_LENGTH = 42;

	private static final String SOURCE_FAILED = "setDataSource failed: status = 0x80000000";
	private static final int METADATA_KEYS = METADATA_KEY_VIDEO_ROTATION + 1; // the ones native_read may know

	private boolean mReleased;
	private String[] mMetadata; // by METADATA_KEY_*; null: no source
	private byte[] mPicture;
	private ATLMediaSource mSource; // an app's MediaDataSource is closed with it: not before the next source or the release

	public MediaMetadataRetriever() {
	}

	private interface Source {
		ATLMediaSource open() throws IOException;
	}

	private void setSource(Source source) {
		ATLMediaSource opened = null, unused = null;
		try {
			synchronized (this) {
				checkRetriever();
				unused = mSource;
				mSource = null;
				mMetadata = null;
				mPicture = null;
				opened = source.open();
				byte[][] picture = new byte[1][];
				mMetadata = native_read(opened.open(), picture);
				if (mMetadata == null)
					throw new RuntimeException(SOURCE_FAILED);
				mPicture = picture[0];
				mSource = opened;
				opened = null;
			}
		} catch (IOException e) {
			throw new RuntimeException(SOURCE_FAILED, e);
		} finally {
			close(unused);
			close(opened);
		}
	}

	// calls the app: outside the lock
	private static void close(ATLMediaSource source) {
		if (source != null)
			source.close();
	}

	private static native String[] native_read(String path, byte[][] picture);

	private void checkRetriever() {
		if (mReleased)
			throw new IllegalStateException("No retriever available");
	}

	public void setDataSource(String path) throws IllegalArgumentException {
		if (path == null) {
			throw new IllegalArgumentException("null path");
		}

		final Uri uri = Uri.parse(path);
		final String scheme = uri.getScheme();
		if ("file".equals(scheme)) {
			path = uri.getPath();
		} else if (scheme != null) {
			setDataSource(path, new HashMap<String, String>());
			return;
		}

		try (FileInputStream is = new FileInputStream(path)) {
			setDataSource(is.getFD());
		} catch (FileNotFoundException fileEx) {
			throw new IllegalArgumentException(path + " does not exist");
		} catch (IOException ioEx) {
			throw new IllegalArgumentException("couldn't open " + path);
		}
	}

	/** Always throws: only local sources are read (:=general-todo::ATL-389=:). */
	public void setDataSource(String uri, Map<String, String> headers) throws IllegalArgumentException {
		throw new IllegalArgumentException("couldn't open " + uri);
	}

	public void setDataSource(FileDescriptor fd, long offset, long length) throws IllegalArgumentException {
		if (fd == null || offset < 0 || length < 0 || !fd.valid())
			throw new IllegalArgumentException();
		setSource(() -> ATLMediaSource.of(fd, offset, length));
	}

	public void setDataSource(FileDescriptor fd) throws IllegalArgumentException {
		// intentionally less than LONG_MAX
		setDataSource(fd, 0, 0x7ffffffffffffffL);
	}

	public void setDataSource(Context context, Uri uri) throws IllegalArgumentException, SecurityException {
		if (uri == null) {
			throw new IllegalArgumentException("null uri");
		}

		String scheme = uri.getScheme();
		if (scheme == null || scheme.equals("file")) {
			setDataSource(uri.getPath());
			return;
		}

		ContentResolver resolver = context.getContentResolver();
		try (AssetFileDescriptor fd = resolver.openAssetFileDescriptor(uri, "r")) {
			if (fd == null) {
				throw new IllegalArgumentException("got null FileDescriptor for " + uri);
			}
			FileDescriptor descriptor = fd.getFileDescriptor();
			if (!descriptor.valid()) {
				throw new IllegalArgumentException("got invalid FileDescriptor for " + uri);
			}
			// Note: using getDeclaredLength so that our behavior is the same
			// as previous versions when the content provider is returning
			// a full file.
			if (fd.getDeclaredLength() < 0) {
				setDataSource(descriptor);
			} else {
				setDataSource(descriptor, fd.getStartOffset(), fd.getDeclaredLength());
			}
			return;
		} catch (FileNotFoundException e) {
			throw new IllegalArgumentException("could not access " + uri);
		} catch (SecurityException | IOException ex) {
		}
		setDataSource(uri.toString());
	}

	public void setDataSource(MediaDataSource dataSource) throws IllegalArgumentException {
		if (dataSource == null)
			throw new IllegalArgumentException();
		setSource(() -> ATLMediaSource.of(dataSource));
	}

	public synchronized @Nullable String extractMetadata(int keyCode) {
		checkRetriever();
		return mMetadata != null && keyCode >= 0 && keyCode < METADATA_KEYS ? mMetadata[keyCode] : null;
	}

	public @Nullable Bitmap getFrameAtTime(long timeUs, int option) {
		if (option < OPTION_PREVIOUS_SYNC || option > OPTION_CLOSEST) {
			throw new IllegalArgumentException("Unsupported option: " + option);
		}
		return noPicture();
	}

	public @Nullable Bitmap getFrameAtTime(long timeUs, int option, @NonNull BitmapParams params) {
		return getFrameAtTime(timeUs, option);
	}

	public @Nullable Bitmap getScaledFrameAtTime(long timeUs, int option, int dstWidth, int dstHeight) {
		if (option < OPTION_PREVIOUS_SYNC || option > OPTION_CLOSEST) {
			throw new IllegalArgumentException("Unsupported option: " + option);
		}
		if (dstWidth <= 0) {
			throw new IllegalArgumentException("Invalid width: " + dstWidth);
		}
		if (dstHeight <= 0) {
			throw new IllegalArgumentException("Invalid height: " + dstHeight);
		}
		return noPicture();
	}

	public @Nullable Bitmap getScaledFrameAtTime(long timeUs, int option, int dstWidth, int dstHeight, @NonNull BitmapParams params) {
		return getScaledFrameAtTime(timeUs, option, dstWidth, dstHeight);
	}

	public @Nullable Bitmap getFrameAtTime(long timeUs) {
		return getFrameAtTime(timeUs, OPTION_CLOSEST_SYNC);
	}

	public @Nullable Bitmap getFrameAtTime() {
		return noPicture();
	}

	private synchronized Bitmap noPicture() {
		checkRetriever();
		return null;
	}

	public static final class BitmapParams {
		private Bitmap.Config inPreferredConfig = Bitmap.Config.ARGB_8888;
		private Bitmap.Config outActualConfig = Bitmap.Config.ARGB_8888;

		public BitmapParams() {
		}

		public void setPreferredConfig(@NonNull Bitmap.Config config) {
			if (config == null) {
				throw new IllegalArgumentException("preferred config can't be null");
			}
			inPreferredConfig = config;
		}

		public @NonNull Bitmap.Config getPreferredConfig() {
			return inPreferredConfig;
		}

		public @NonNull Bitmap.Config getActualConfig() {
			return outActualConfig;
		}
	}

	public @Nullable Bitmap getFrameAtIndex(int frameIndex, @NonNull BitmapParams params) {
		return getFrameAtIndex(frameIndex);
	}

	public @Nullable Bitmap getFrameAtIndex(int frameIndex) {
		return getFramesAtIndex(frameIndex, 1).get(0);
	}

	public @NonNull List<Bitmap> getFramesAtIndex(int frameIndex, int numFrames, @NonNull BitmapParams params) {
		return getFramesAtIndex(frameIndex, numFrames);
	}

	public @NonNull List<Bitmap> getFramesAtIndex(int frameIndex, int numFrames) {
		throw new IllegalStateException("Does not contain video or image sequences");
	}

	public @Nullable Bitmap getImageAtIndex(int imageIndex, @NonNull BitmapParams params) {
		return getImageAtIndex(imageIndex);
	}

	public @Nullable Bitmap getImageAtIndex(int imageIndex) {
		throw new IllegalStateException("Does not contain still images");
	}

	public @Nullable Bitmap getPrimaryImage(@NonNull BitmapParams params) {
		return getImageAtIndex(-1);
	}

	public @Nullable Bitmap getPrimaryImage() {
		return getImageAtIndex(-1);
	}

	public synchronized @Nullable byte[] getEmbeddedPicture() {
		checkRetriever();
		return mPicture != null ? mPicture.clone() : null;
	}

	@Override
	public void close() {
		release();
	}

	@Override
	protected void finalize() {
		release();
	}

	public void release() {
		ATLMediaSource source;
		synchronized (this) {
			mReleased = true;
			mMetadata = null;
			mPicture = null;
			source = mSource;
			mSource = null;
		}
		close(source);
	}
}
