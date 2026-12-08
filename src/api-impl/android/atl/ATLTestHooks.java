package android.atl;

import android.graphics.Bitmap;

/**
 * @hide Natives for the test suites, in builds with the test_hooks option; elsewhere they throw
 * UnsatisfiedLinkError.
 */
public final class ATLTestHooks {
	private ATLTestHooks() {}

	/* A copy of what AndroidBitmap_lockPixels gives an app, the pixels in the config's NDK format
	 * (ARGB_8888: R, G, B, A bytes, premultiplied), rows getRowBytes() apart; null: it failed. Builds
	 * without libandroid (all but gtk) use the conversions it uses. */
	public static native byte[] lockPixels(Bitmap bitmap);
	/* pixels written into the locked buffer, then AndroidBitmap_unlockPixels. */
	public static native void unlockPixels(Bitmap bitmap, byte[] pixels);

	/* A canvas that records as a view's does, for drawViewCanvas. */
	public static ATLCanvas newViewCanvas(int width, int height) {
		return new ATLCanvas(nativeNewViewCanvas(), width, height);
	}
	/* The recording drawn into target as the window would show it (gsk: on the main thread, with
	 * the display's renderer; coregraphics: its replay into the pixels); false: the backend draws
	 * views nowhere it can read (headless). The canvas is used up. */
	public static boolean drawViewCanvas(ATLCanvas canvas, Bitmap target) {
		return drawViewCanvas(canvas, target, 1);
	}
	/* The same as a layer of scale px per point draws it (coregraphics; the others draw at 1 only and
	 * return false for another scale). */
	public static boolean drawViewCanvas(ATLCanvas canvas, Bitmap target, float scale) {
		long handle = canvas.handle;
		canvas.handle = 0;
		return nativeDrawViewCanvas(handle, target, scale);
	}
	private static native long nativeNewViewCanvas();

	/* The frame the context's app last sent its ui backend: fullscreen, cover top, hide
	 * navigation, immersive; null before the first. */
	public static native boolean[] frame(android.content.Context context);
	/* That frame's background, ARGB; 0: none or no frame yet. */
	public static native int frameBackground(android.content.Context context);

	/* atl_nav_set_night for the context's app only: Configuration.UI_MODE_NIGHT_YES or _NO. */
	public static native void setNight(android.content.Context context, int night);
	/* atl_nav_front for the context's app: its task, moved to the back, comes to the front. */
	public static native void taskToFront(android.content.Context context);
	private static native boolean nativeDrawViewCanvas(long canvas, Bitmap target, float scale);

	/* A test sensor after the machine's in the device slot's list: its index there, -1 when the
	 * list is full. It starts no hardware. */
	public static native int addSensor(int type, String name, String vendor, int version, float maxRange,
	                                   float resolution, float powerMa, int minDelayUs, int maxDelayUs);
	/* An event of the sensor at that index, as the device slot's backend sends it
	 * (atl_upcall_sensor_event): timestampNs on SystemClock.elapsedRealtimeNanos's clock, a
	 * SensorManager.SENSOR_STATUS_* accuracy, at most 16 values. */
	public static native void sensorEvent(int index, long timestampNs, int accuracy, float[] values);
	/* How many listener queues, of every app, have the sensor at that index enabled. */
	public static native int sensorQueues(int index);

	/* The network the device slot answers from now on instead of the machine's; transports has a
	 * bit per NetworkCapabilities.TRANSPORT_*, iface is cut to 15 bytes. */
	public static native void setNetwork(boolean connected, boolean validated, boolean metered, boolean restricted,
	                                     int transports, String iface, int id);
	/* The machine's network again. */
	private static native void clearNetwork();
	/* The device slot's network changed, as its backend says it (atl_upcall_network_changed). */
	public static native void networkChanged();

	private static final java.util.concurrent.Semaphore network_turn = new java.util.concurrent.Semaphore(1);
	/* The VM has one network: the apps of a run take turns setting it, until releaseNetwork, which
	 * gives back the machine's and tells the watching managers. */
	public static void takeNetwork() throws InterruptedException {
		network_turn.acquire();
	}
	public static void releaseNetwork() {
		clearNetwork();
		networkChanged();
		network_turn.release();
	}

	private static final java.util.concurrent.Semaphore vibrator_turn = new java.util.concurrent.Semaphore(1);
	/* A present test vibrator replaces the machine's in the device slot until releaseVibrator; it
	 * logs its calls (vibratorLog). The VM has one vibrator: the apps of a run take turns. */
	public static void takeVibrator(boolean amplitudeControl, int performMs) throws InterruptedException {
		vibrator_turn.acquire();
		setVibrator(amplitudeControl, performMs);
	}
	public static void releaseVibrator() {
		clearVibrator();
		vibrator_turn.release();
	}
	/* The test vibrator's calls since the last read, a line each: "on <ms>", "amplitude <1-255>",
	 * "off", "perform <effect> <strength>"; "overflow" ends a log that outgrew its buffer. */
	public static native String vibratorLog();
	private static native void setVibrator(boolean amplitudeControl, int performMs);
	private static native void clearVibrator();

	private static final java.util.concurrent.Semaphore clipboard_turn = new java.util.concurrent.Semaphore(1);
	/* An empty test host clipboard replaces the machine's in the system slot until releaseClipboard.
	 * Each switch tells the watching managers, as a copy would. The VM has one clipboard: the apps of
	 * a run take turns. */
	public static void takeClipboard() throws InterruptedException {
		clipboard_turn.acquire();
		setClipboard(true);
	}
	public static void releaseClipboard() {
		setClipboard(false);
		clipboard_turn.release();
	}
	/* Another app's copy on the test host clipboard: its item (null fields absent), as the host's
	 * text, HTML and URI. */
	public static native void hostCopy(String text, String html, String uri);
	/* The test host clipboard's item, what Dine last wrote unless hostCopy came since: {text, html,
	 * uri}; null when empty. */
	public static native String[] hostItem();
	private static native void setClipboard(boolean test);

	private static final java.util.concurrent.Semaphore wallpaper_turn = new java.util.concurrent.Semaphore(1);
	/* A test wallpaper replaces the machine's in the system slot until releaseWallpaper: allowed, it
	 * keeps what is set instead of setting it. The VM has one wallpaper: the apps of a run take turns. */
	public static void takeWallpaper() throws InterruptedException {
		wallpaper_turn.acquire();
		setWallpaper(true);
	}
	public static void releaseWallpaper() {
		setWallpaper(false);
		wallpaper_turn.release();
	}
	/* The PNG last set on the test wallpaper since the take; null: none. */
	public static native byte[] wallpaperPng();
	private static native void setWallpaper(boolean test);

	/* What the system slot's backend calls when the host's distributor answers
	 * (atl_upcall_push_endpoint, atl_upcall_push_message): the app that exported pkg gets it. */
	public static native void pushEndpoint(String pkg, String token, String endpoint);
	public static native void pushMessage(String pkg, String token, byte[] message);

	private static final java.util.concurrent.Semaphore shell_turn = new java.util.concurrent.Semaphore(1);
	/* A test shell replaces the machine's in the shell slot until releaseShell: it opens nothing
	 * until shellOpens and shares nothing until shellShares, and logs its calls (shellLog) instead of
	 * making them. The VM has one shell: the apps of a run take turns. */
	public static void takeShell() throws InterruptedException {
		shell_turn.acquire();
		setShell(true);
	}
	public static void releaseShell() {
		setShell(false);
		shell_turn.release();
	}
	/* What the test shell opens from now on: links of these schemes, and files or not. */
	public static native void shellOpens(String[] schemes, boolean files);
	/* Whether the test shell shares from now on. */
	public static native void shellShares(boolean shares);
	/* The test shell's calls since the last read, a line each: "links open <uri>", "files open <path>
	 * <mime or null>"; a share's "share subject <subject or null>", "share file <path> <mime or null>
	 * <name>" per file, "share text <text or null>"; a pick's "pick <open|create> <mimes,
	 * comma-separated, or null> <name or null> <one|multiple>", which waits for shellAnswerPick;
	 * "release <n>" when the nth file the test shell picked is given back; in each value a newline is
	 * \n and a backslash doubled; "overflow" ends a log that outgrew its buffer. */
	public static native String shellLog();
	/* Answers the oldest pick that waits for the test shell with these paths (none: cancelled), as
	 * the host's picker answers. False when no pick waits. releaseShell cancels the ones left. */
	public static native boolean shellAnswerPick(String[] paths);
	private static native void setShell(boolean test);

	/* A grant of the file at path with these Intent FLAG_GRANT_* modes, as the host's picker gives
	 * one, to context's app; a null context grants it to an app that never runs. Its URI. */
	public static android.net.Uri grantPicked(android.content.Context context, String path, int modes) {
		return ATLPickedFiles.uriOf(nativeGrantPicked(context, path, modes), path);
	}
	private static native long nativeGrantPicked(android.content.Context context, String path, int modes);
}
