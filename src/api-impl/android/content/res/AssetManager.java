/* Portions Copyright (C) 2006 The Android Open Source Project, from core/java/android/content/res/AssetManager.java
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.content.res;

import android.atl.ATLLoadedApp;
import android.atl.ATLLoadedAppManager;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import android.util.TypedValue;
import com.android.internal.util.Preconditions;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import sun.misc.Cleaner;

/**
 * Files and resources of a list of sources: class-path entries (APKs and jars), then a directory,
 * then each addAssetPath. Cookie n names source n - 1; -1 means none.
 */
public final class AssetManager implements AutoCloseable {
	private static final String TAG = "AssetManager";

	public static final int ACCESS_UNKNOWN = 0;
	public static final int ACCESS_RANDOM = 1;
	public static final int ACCESS_STREAMING = 2;
	public static final int ACCESS_BUFFER = 3;

	/*package*/ static final int STYLE_NUM_ENTRIES = 7;
	/*package*/ static final int STYLE_TYPE = 0;
	/*package*/ static final int STYLE_DATA = 1;
	/*package*/ static final int STYLE_ASSET_COOKIE = 2;
	/*package*/ static final int STYLE_RESOURCE_ID = 3;
	/*package*/ static final int STYLE_CHANGING_CONFIGURATIONS = 4;
	/*package*/ static final int STYLE_DENSITY = 5;
	/*package*/ static final int STYLE_SOURCE_RESOURCE_ID = 6;

	private static final Object sync = new Object();
	private static AssetManager system;

	private static final class Source {
		final String path;
		final long apk;   // androidfw's ApkAssets, shared by every manager
		final long alone; // a manager of this source only, for opens from it
		StringBlock strings;

		Source(String path, long apk) {
			this.path = path;
			this.apk = apk;
			this.alone = nativeSourceManager(apk);
		}
	}

	// androidfw's AssetManager, which WebView also reads
	private final long mObject;
	private final Users users = new Users();
	private volatile Source[] sources;
	// sources[0, first_added) are the class path and the directory; the directory, when there is one, is last of them
	private final int first_added;
	private final boolean has_dir;
	private final TypedValue value = new TypedValue();

	public AssetManager() {
		this(System.getProperty("java.class.path"), null);
	}

	/** classPath: colon-separated APKs and jars, highest priority first; dir: a directory source or null. */
	public AssetManager(String classPath, String dir) {
		ArrayList<Source> list = new ArrayList<>();
		for (String path : classPath.split(File.pathSeparator)) {
			long apk = path.isEmpty() ? 0 : nativeLoadSource(path, false, false);
			if (apk != 0)
				list.add(new Source(path, apk));
		}
		long dir_apk = dir != null ? nativeLoadSource(dir, true, false) : 0;
		if (dir_apk != 0)
			list.add(new Source(dir, dir_apk));
		has_dir = dir_apk != 0;
		first_added = list.size();
		sources = list.toArray(new Source[0]);
		mObject = nativeCreate();
		freeAfter(this, mObject, users);
		nativeSetApkAssets(mObject, apks(sources));
	}

	public static AssetManager forParsing() {
		return new AssetManager();
	}

	public static AssetManager getSystem() {
		synchronized (sync) {
			if (system == null)
				system = new AssetManager();
			return system;
		}
	}

	private static long[] apks(Source[] sources) {
		long[] apks = new long[sources.length];
		for (int i = 0; i < sources.length; i++)
			apks[i] = sources[i].apk;
		return apks;
	}

	/** @return the path's cookie, or 0 when it doesn't load */
	public int addAssetPath(String path) {
		if (path == null)
			return 0;
		synchronized (this) {
			Source[] old = sources;
			for (int i = 0; i < old.length; i++)
				if (old[i].path.equals(path))
					return i + 1;
			long apk = nativeLoadSource(path, false, false);
			if (apk == 0)
				return 0;
			Source[] grown = new Source[old.length + 1];
			System.arraycopy(old, 0, grown, 0, old.length);
			grown[old.length] = new Source(path, apk);
			nativeSetApkAssets(mObject, apks(grown));
			sources = grown;
			return grown.length;
		}
	}

	/** Does nothing yet: the native manager goes at a collection, once no theme uses it either (:=bug-tracker::ATL-82=:). */
	@Override
	public void close() {}

	// a Cleaner and no finalizer: a Theme's own finalizer still needs the manager
	private static void freeAfter(AssetManager assets, long ptr, Users users) {
		Cleaner.create(assets, () -> {
			if (!users.nativeCode)
				nativeDestroy(ptr);
		});
	}

	private static final class Users {
		// set by libandroid's AAssetManager_fromJava: from then on never freed, as a native thread of the app may use
		// it after the app's end
		volatile boolean nativeCode;
	}

	/*package*/ void xmlBlockGone(int id) {}

	public boolean isUpToDate() {
		return true;
	}

	public String getCookieName(int cookie) {
		Source[] sources = this.sources;
		if (cookie <= 0 || cookie > sources.length)
			throw new IndexOutOfBoundsException("Empty cookie name");
		return sources[cookie - 1].path;
	}

	public void setLocale(String locale) {
		nativeSetLocale(mObject, locale);
	}

	public void setConfiguration(int mcc, int mnc, String locale, int orientation, int touchscreen,
	                             int density, int keyboard, int keyboardHidden, int navigation,
	                             int screenWidth, int screenHeight, int smallestScreenWidthDp,
	                             int screenWidthDp, int screenHeightDp, int screenLayout, int uiMode,
	                             int majorVersion) {
		nativeSetConfiguration(mObject, mcc, mnc, locale, orientation, touchscreen, density, keyboard,
		                       keyboardHidden, navigation, screenWidth, screenHeight, smallestScreenWidthDp,
		                       screenWidthDp, screenHeightDp, screenLayout, uiMode, majorVersion);
	}

	public String[] getLocales() {
		return nativeGetLocales(mObject, false);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public String[] list(String path) throws IOException {
		if (path == null)
			throw new NullPointerException("path");
		String[] names = nativeList(mObject, path);
		if (names == null)
			throw new FileNotFoundException(path);
		return names;
	}

	private int[] openOrder(int cookie, int count) {
		int own = cookie > 0 && cookie <= count ? cookie - 1 : -1;
		int[] order = new int[count];
		int n = 0;
		if (own >= 0)
			order[n++] = own;
		for (int i = count - 1; i >= first_added; i--)
			if (i != own)
				order[n++] = i;
		if (has_dir && first_added - 1 != own)
			order[n++] = first_added - 1;
		for (int i = 0; i < first_added - (has_dir ? 1 : 0); i++)
			if (i != own)
				order[n++] = i;
		return order;
	}

	private static void checkAccessMode(int mode) {
		if (mode < ACCESS_UNKNOWN || mode > ACCESS_BUFFER)
			throw new IllegalArgumentException("Bad access mode");
	}

	private long openAsset(int cookie, String name, int mode) {
		checkAccessMode(mode);
		Source[] sources = this.sources;
		for (int i : openOrder(cookie, sources.length)) {
			long asset = nativeOpen(sources[i].alone, name, mode);
			if (asset != 0)
				return asset;
		}
		return 0;
	}

	public InputStream open(String fileName) throws IOException {
		return open(fileName, ACCESS_STREAMING);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public InputStream open(String fileName, int accessMode) throws IOException {
		Preconditions.checkNotNull(fileName, "fileName");
		long asset = openAsset(0, "assets/" + fileName, accessMode);
		if (asset == 0)
			throw new FileNotFoundException("Asset file: " + fileName);
		return new AssetInputStream(asset);
	}

	public AssetFileDescriptor openFd(String fileName) throws IOException {
		Preconditions.checkNotNull(fileName, "fileName");
		AssetFileDescriptor fd = openAssetFd(0, "assets/" + fileName);
		if (fd == null)
			throw new FileNotFoundException("Asset file: " + fileName);
		return fd;
	}

	public InputStream openNonAsset(String fileName) throws IOException {
		return openNonAsset(0, fileName, ACCESS_STREAMING);
	}

	public InputStream openNonAsset(String fileName, int accessMode) throws IOException {
		return openNonAsset(0, fileName, accessMode);
	}

	public InputStream openNonAsset(int cookie, String fileName) throws IOException {
		return openNonAsset(cookie, fileName, ACCESS_STREAMING);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public InputStream openNonAsset(int cookie, String fileName, int accessMode) throws IOException {
		Preconditions.checkNotNull(fileName, "fileName");
		long asset = openAsset(cookie, fileName, accessMode);
		if (asset == 0)
			throw new FileNotFoundException("Asset absolute file: " + fileName);
		return new AssetInputStream(asset);
	}

	public AssetFileDescriptor openNonAssetFd(String fileName) throws IOException {
		return openNonAssetFd(0, fileName);
	}

	public AssetFileDescriptor openNonAssetFd(int cookie, String fileName) throws IOException {
		Preconditions.checkNotNull(fileName, "fileName");
		AssetFileDescriptor fd = openAssetFd(cookie, fileName);
		if (fd == null)
			throw new FileNotFoundException("Asset absolute file: " + fileName);
		return fd;
	}

	// null: no source has the name
	private AssetFileDescriptor openAssetFd(int cookie, String name) throws IOException {
		Source[] sources = this.sources;
		long[] offsets = new long[2];
		for (int i : openOrder(cookie, sources.length)) {
			int fd = nativeOpenFd(sources[i].alone, name, offsets);
			if (fd == -2)
				throw new FileNotFoundException("This file can not be opened as a file descriptor; it is probably compressed");
			if (fd >= 0)
				return new AssetFileDescriptor(ParcelFileDescriptor.adoptFd(fd), offsets[0], offsets[1]);
		}
		return null;
	}

	public XmlResourceParser openXmlResourceParser(String fileName) throws IOException {
		return openXmlResourceParser(0, fileName);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public XmlResourceParser openXmlResourceParser(int cookie, String fileName) throws IOException {
		try (XmlBlock block = openXmlBlockAsset(cookie, fileName)) {
			XmlResourceParser parser = block.newParser();
			if (parser == null)
				throw new AssertionError("block.newParser() returned a null parser");
			return parser;
		}
	}

	/** The tree's references resolve through the source that held the file, whatever cookie asked. */
	/*package*/ XmlBlock openXmlBlockAsset(int cookie, String fileName) throws IOException {
		Preconditions.checkNotNull(fileName, "fileName");
		Source[] sources = this.sources;
		for (int i : openOrder(cookie, sources.length)) {
			long tree = nativeOpenXml(mObject, i, sources[i].alone, fileName);
			if (tree == -1)
				throw new FileNotFoundException("Corrupt XML binary file");
			if (tree != 0)
				return new XmlBlock(this, tree);
		}
		throw new FileNotFoundException("Asset XML file: " + fileName);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	/*package*/ CharSequence getPooledString(int cookie, int index) {
		Source[] sources = this.sources;
		if (cookie <= 0 || cookie > sources.length)
			return null;
		Source source = sources[cookie - 1];
		synchronized (source) {
			if (source.strings == null) {
				long pool = nativeGetStringPool(mObject, cookie - 1);
				if (pool == 0)
					return null;
				source.strings = new StringBlock(pool, true);
			}
		}
		return source.strings.get(index);
	}

	private void setString(int cookie, TypedValue outValue) {
		outValue.string = outValue.type == TypedValue.TYPE_STRING ? getPooledString(cookie, outValue.data) : null;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	/*package*/ boolean getResourceValue(int resId, int densityDpi, TypedValue outValue, boolean resolveRefs) {
		int cookie = nativeGetResourceValue(mObject, resId, (short)densityDpi, outValue, resolveRefs);
		if (cookie <= 0)
			return false;
		setString(cookie, outValue);
		return true;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	/*package*/ CharSequence getResourceText(int resId) {
		synchronized (this) {
			if (getResourceValue(resId, 0, value, true))
				return value.coerceToString();
			return null;
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	/*package*/ CharSequence getResourceBagText(int resId, int bagEntryId) {
		synchronized (this) {
			int cookie = nativeGetResourceBagValue(mObject, resId, bagEntryId, value);
			if (cookie <= 0)
				return null;
			if (value.type == TypedValue.TYPE_STRING)
				return getPooledString(cookie, value.data);
			value.string = null;
			return value.coerceToString();
		}
	}

	/*package*/ String[] getResourceStringArray(int resId) {
		return nativeGetResourceStringArray(mObject, resId);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	/*package*/ CharSequence[] getResourceTextArray(int resId) {
		int[] info = nativeGetResourceStringArrayInfo(mObject, resId);
		if (info == null)
			return null;
		CharSequence[] texts = new CharSequence[info.length / 2];
		for (int i = 0; i < texts.length; i++) {
			int cookie = info[i * 2];
			int index = info[i * 2 + 1];
			texts[i] = index >= 0 && cookie > 0 ? getPooledString(cookie, index) : null;
		}
		return texts;
	}

	/*package*/ int[] getArrayIntResource(int resId) {
		return nativeGetResourceIntArray(mObject, resId);
	}

	/*package*/ int getArraySize(int resId) {
		return nativeGetResourceArraySize(mObject, resId);
	}

	/** Fills outData with STYLE_NUM_ENTRIES ints per entry; returns the entry count or -1. */
	/*package*/ int retrieveArray(int resId, int[] outData) {
		return nativeGetResourceArray(mObject, resId, outData);
	}

	public int getResourceIdentifier(String name, String defType, String defPackage) {
		return nativeGetResourceIdentifier(mObject, name, defType, defPackage);
	}

	/* Copyright (C) 2006 The Android Open Source Project; ToFormattedResourceString's
	 * "package:type/entry" */
	public String getResourceName(int resId) {
		String[] parts = nativeGetResourceNameParts(mObject, resId);
		if (parts == null)
			return null;
		StringBuilder name = new StringBuilder();
		if (parts[0] != null)
			name.append(parts[0]);
		if (parts[1] != null) {
			if (name.length() > 0)
				name.append(':');
			name.append(parts[1]);
		}
		if (parts[2] != null) {
			if (name.length() > 0)
				name.append('/');
			name.append(parts[2]);
		}
		return name.toString();
	}

	/*package*/ String getResourcePackageName(int resId) {
		String[] parts = nativeGetResourceNameParts(mObject, resId);
		return parts != null ? parts[0] : null;
	}

	/*package*/ String getResourceTypeName(int resId) {
		String[] parts = nativeGetResourceNameParts(mObject, resId);
		return parts != null ? parts[1] : null;
	}

	/*package*/ String getResourceEntryName(int resId) {
		String[] parts = nativeGetResourceNameParts(mObject, resId);
		return parts != null ? parts[2] : null;
	}

	/** parser: XmlBlock.Parser's parse state or 0; out addresses: native memory of STYLE_NUM_ENTRIES ints per attr and of the indices. */
	/*package*/ void applyStyle(long theme, long parser, int defStyleAttr, int defStyleRes, int[] attrs,
	                            int attrsLength, long outValuesAddress, long outIndicesAddress) {
		nativeApplyStyle(mObject, theme, defStyleAttr, defStyleRes, parser, attrs, attrsLength,
		                 outValuesAddress, outIndicesAddress);
	}

	/*package*/ boolean resolveAttrs(long theme, int defStyleAttr, int defStyleRes, int[] inValues,
	                                 int[] attrs, int[] outValues, int[] outIndices) {
		return nativeResolveAttrs(mObject, theme, defStyleAttr, defStyleRes, inValues, attrs, outValues, outIndices);
	}

	/*package*/ boolean retrieveAttributes(long parser, int[] attrs, int attrsLength, long outValuesAddress,
	                                       long outIndicesAddress) {
		return nativeRetrieveAttributes(mObject, parser, attrs, attrsLength, outValuesAddress, outIndicesAddress);
	}

	/*package*/ long createTheme() {
		return nativeThemeCreate(mObject);
	}

	/*package*/ void releaseTheme(long theme) {
		nativeThemeDestroy(mObject, theme);
	}

	/*package*/ void applyThemeStyle(long theme, int resId, boolean force) {
		nativeThemeApplyStyle(mObject, theme, resId, force);
	}

	/*package*/ void copyTheme(long dstTheme, long srcTheme) {
		nativeThemeCopy(mObject, dstTheme, srcTheme);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	/*package*/ boolean getThemeValue(long theme, int resId, TypedValue outValue, boolean resolveRefs) {
		int cookie = nativeThemeGetAttributeValue(mObject, theme, resId, outValue, resolveRefs);
		if (cookie <= 0)
			return false;
		setString(cookie, outValue);
		return true;
	}

	/** androidfw's C API has no theme dump. */
	/*package*/ static void dumpTheme(long theme, int priority, String tag, String prefix) {
		Log.println(priority, tag, prefix + "theme dump is not available (ATL-300)");
	}

	public static int getGlobalAssetCount() {
		return nativeGetGlobalAssetCount();
	}

	public static String getAssetAllocations() {
		return null;
	}

	public static int getGlobalAssetManagerCount() {
		return nativeGetGlobalAssetManagerCount();
	}

	/** C's extract_from_apk (src/api-impl-jni/util.h), into the data dir of the app these APKs are. A
	 * path ending in '/' takes every entry under it from each APK; any other path is one file. */
	public static void extractFromAPK(String apks, String path, String target) throws IOException {
		File data_dir = new File(appOf(apks).dataDir()).getCanonicalFile();
		boolean whole_dir = path.endsWith("/");
		for (String apk_path : apks.split(File.pathSeparator)) {
			File apk = new File(apk_path);
			if (!apk.isFile())
				continue;
			try (ZipFile zip = new ZipFile(apk)) {
				if (!whole_dir) {
					ZipEntry entry = zip.getEntry(path);
					if (entry == null)
						continue;
					File out = inside(data_dir, target);
					if (!out.exists() || out.lastModified() < apk.lastModified())
						write(zip.getInputStream(entry), out);
					return;
				}
				for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements();) {
					ZipEntry entry = entries.nextElement();
					if (entry.isDirectory() || !entry.getName().startsWith(path))
						continue;
					File out = inside(data_dir, target + entry.getName().substring(path.length()));
					if (!out.exists() || out.lastModified() < apk.lastModified())
						write(zip.getInputStream(entry), out);
				}
			}
		}
		if (whole_dir)
			return;
		InputStream resource = ClassLoader.getSystemClassLoader().getResourceAsStream(path);
		if (resource != null)
			write(resource, inside(data_dir, target));
	}

	// gtk's main.c extracts an app's libraries while its thread belongs to no app yet
	private static ATLLoadedApp appOf(String apks) {
		ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
		if (app != null)
			return app;
		for (ATLLoadedApp loaded : ATLLoadedAppManager.loaded())
			if (loaded.classPath().equals(apks))
				return loaded;
		throw new IllegalStateException("no loaded app has the APKs " + apks);
	}

	private static File inside(File dir, String name) throws IOException {
		File file = new File(dir, name).getCanonicalFile();
		if (!file.getPath().startsWith(dir.getPath() + File.separator))
			throw new IOException("entry outside the data dir: " + name);
		return file;
	}

	// through a temporary file, so a reader never sees half of it
	private static void write(InputStream in, File out) throws IOException {
		File dir = out.getParentFile();
		dir.mkdirs();
		File tmp = File.createTempFile("extract", ".tmp", dir);
		try (InputStream source = in; OutputStream sink = new FileOutputStream(tmp)) {
			byte[] buffer = new byte[65536];
			for (int n; (n = source.read(buffer)) > 0;)
				sink.write(buffer, 0, n);
		} catch (IOException e) {
			tmp.delete();
			throw e;
		}
		if (!tmp.renameTo(out)) {
			tmp.delete();
			throw new IOException("can't write " + out);
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public final class AssetInputStream extends InputStream {
		private long mAssetNativePtr;
		private final long mLength;
		private long mMarkPos;

		private AssetInputStream(long assetNativePtr) {
			mAssetNativePtr = assetNativePtr;
			mLength = nativeAssetGetLength(assetNativePtr);
		}

		@Override
		public final int read() throws IOException {
			ensureOpen();
			return nativeAssetReadChar(mAssetNativePtr);
		}

		@Override
		public final int read(byte[] b) throws IOException {
			ensureOpen();
			if (b == null)
				throw new NullPointerException("b");
			return nativeAssetRead(mAssetNativePtr, b, 0, b.length);
		}

		@Override
		public final int read(byte[] b, int off, int len) throws IOException {
			ensureOpen();
			if (b == null)
				throw new NullPointerException("b");
			return nativeAssetRead(mAssetNativePtr, b, off, len);
		}

		@Override
		public final long skip(long n) throws IOException {
			ensureOpen();
			long pos = nativeAssetSeek(mAssetNativePtr, 0, 0);
			if ((pos + n) > mLength)
				n = mLength - pos;
			if (n > 0)
				nativeAssetSeek(mAssetNativePtr, n, 0);
			return n;
		}

		@Override
		public final int available() throws IOException {
			ensureOpen();
			long len = nativeAssetGetRemainingLength(mAssetNativePtr);
			return len > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int)len;
		}

		@Override
		public final boolean markSupported() {
			return true;
		}

		@Override
		public final void mark(int readlimit) {
			ensureOpen();
			mMarkPos = nativeAssetSeek(mAssetNativePtr, 0, 0);
		}

		@Override
		public final void reset() throws IOException {
			ensureOpen();
			nativeAssetSeek(mAssetNativePtr, mMarkPos, -1);
		}

		@Override
		public final void close() throws IOException {
			if (mAssetNativePtr != 0) {
				nativeAssetDestroy(mAssetNativePtr);
				mAssetNativePtr = 0;
			}
		}

		@Override
		protected void finalize() throws Throwable {
			close();
		}

		private void ensureOpen() {
			if (mAssetNativePtr == 0)
				throw new IllegalStateException("AssetInputStream is closed");
		}
	}

	private static native long nativeLoadSource(String path, boolean dir, boolean system);
	private static native long nativeSourceManager(long apk);
	private static native long nativeCreate();
	private static native void nativeDestroy(long ptr);
	// not static: the object, and with it the native manager, stays for the time of the call
	private native void nativeSetApkAssets(long ptr, long[] apks);
	private native void nativeSetConfiguration(long ptr, int mcc, int mnc, String locale, int orientation,
	                                                  int touchscreen, int density, int keyboard, int keyboardHidden,
	                                                  int navigation, int screenWidth, int screenHeight,
	                                                  int smallestScreenWidthDp, int screenWidthDp, int screenHeightDp,
	                                                  int screenLayout, int uiMode, int majorVersion);
	private native void nativeSetLocale(long ptr, String locale);
	private native String[] nativeList(long ptr, String path);
	// 0: the manager has no such file
	private static native long nativeOpen(long manager, String name, int mode);
	// -1: no such file, -2: compressed
	private static native int nativeOpenFd(long manager, String name, long[] outOffsets);
	// cookie: native, of ptr's source that manager reads; 0: no such file, -1: not compiled XML
	private native long nativeOpenXml(long ptr, int cookie, long manager, String name);
	private static native void nativeAssetDestroy(long asset);
	private static native int nativeAssetReadChar(long asset);
	private static native int nativeAssetRead(long asset, byte[] buffer, int offset, int len);
	// whence: 0 from the position, -1 from the start, 1 from the end
	private static native long nativeAssetSeek(long asset, long offset, int whence);
	private static native long nativeAssetGetLength(long asset);
	private static native long nativeAssetGetRemainingLength(long asset);
	private native int nativeGetResourceValue(long ptr, int resid, short density, TypedValue outValue, boolean resolveRefs);
	private native int nativeGetResourceBagValue(long ptr, int resid, int bagEntryId, TypedValue outValue);
	private native long nativeGetStringPool(long ptr, int cookie);
	private native String[] nativeGetResourceStringArray(long ptr, int resid);
	private native int[] nativeGetResourceStringArrayInfo(long ptr, int resid);
	private native int[] nativeGetResourceIntArray(long ptr, int resid);
	private native int nativeGetResourceArraySize(long ptr, int resid);
	private native int nativeGetResourceArray(long ptr, int resid, int[] outData);
	private native int nativeGetResourceIdentifier(long ptr, String name, String defType, String defPackage);
	private native String[] nativeGetResourceNameParts(long ptr, int resid);
	private native String[] nativeGetLocales(long ptr, boolean excludeSystem);
	private native void nativeApplyStyle(long ptr, long theme, int defStyleAttr, int defStyleRes, long parser,
	                                            int[] attrs, int attrsLength, long outValuesAddress, long outIndicesAddress);
	private native boolean nativeResolveAttrs(long ptr, long theme, int defStyleAttr, int defStyleRes,
	                                                 int[] inValues, int[] attrs, int[] outValues, int[] outIndices);
	private native boolean nativeRetrieveAttributes(long ptr, long parser, int[] attrs, int attrsLength,
	                                                       long outValuesAddress, long outIndicesAddress);
	private native long nativeThemeCreate(long ptr);
	private native void nativeThemeDestroy(long ptr, long theme);
	private native void nativeThemeApplyStyle(long ptr, long theme, int resid, boolean force);
	private native void nativeThemeCopy(long ptr, long dstTheme, long srcTheme);
	private native int nativeThemeGetAttributeValue(long ptr, long theme, int resid, TypedValue outValue, boolean resolveRefs);
	private static native int nativeGetGlobalAssetCount();
	private static native int nativeGetGlobalAssetManagerCount();
}
