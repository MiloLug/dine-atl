// SPDX-License-Identifier: MIT
package android.atl;

import dalvik.annotation.optimization.FastNative;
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

	/* Makes the n-th Get*Chars, Get*ArrayElements or Get*Critical of native code on this thread from
	 * now on fail as without memory; 0: none. Whether the one asked for before has failed. */
	public static native boolean failGet(int n);

	/* What AConfiguration_fromAssetManager gives an app's native code, each getter's answer as
	 * "name=value"; in builds with libandroid (gtk) only. */
	public static native String ndkConfiguration(android.content.res.AssetManager assets);
	/* The first count events native code gets of the sensor at that index (addSensor), as
	 * "timestamp type status v0 v1 v2": a queue on an ALooper of the calling thread, at periodUs,
	 * until they came or none did for timeoutMs; null when ASensorManager doesn't list the sensor. In builds
	 * with libandroid (gtk) only. */
	public static native String[] ndkSensorEvents(int index, int periodUs, int count, int timeoutMs);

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
	/* That frame's text color, ARGB; 0: none or no frame yet. */
	public static native int frameText(android.content.Context context);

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

	public static final int PROVIDER_REQUIRES_NETWORK = 1, PROVIDER_REQUIRES_SATELLITE = 2, PROVIDER_REQUIRES_CELL = 4,
	                        PROVIDER_HAS_MONETARY_COST = 8, PROVIDER_SUPPORTS_ALTITUDE = 16, PROVIDER_SUPPORTS_SPEED = 32,
	                        PROVIDER_SUPPORTS_BEARING = 64;
	/* A test location provider after the machine's (at most 4, never removed): its index, -1 when
	 * the list is full. It takes the place of the machine's provider of its name, as AOSP's
	 * addTestProvider; accuracy and power are Criteria's; it runs no hardware (see locationLog). */
	public static native int addLocationProvider(String name, int accuracy, int power, int flags);
	/* A fix of the test provider at index, as a backend sends it: has is a set of Location's HAS_*
	 * masks (the device slot's DEVICE_FIX_*), elapsedNs on SystemClock.elapsedRealtimeNanos's clock.
	 * -1 for an index that isn't a test provider's. */
	public static native int locationFix(int index, double latitude, double longitude, double altitude, float speed,
	                                     float bearing, float accuracy, float verticalAccuracy, float speedAccuracy,
	                                     float bearingAccuracy, int has, long timeMs, long elapsedNs);
	/* The location switch the device slot answers from now on (1 on, 0 off), -1 the machine's again;
	 * either way, as the backend's switch change. Taken with takeAccess. */
	public static native void setLocationEnabled(int enabled);
	/* The test providers' starts and stops since the last call, a line each: "start <index> <ms>",
	 * "stop <index>". */
	public static native String locationLog();

	/* The network the device slot answers from now on instead of the machine's; transports has a
	 * bit per NetworkCapabilities.TRANSPORT_*, iface is cut to 15 bytes. */
	public static native void setNetwork(boolean connected, boolean validated, boolean metered, boolean restricted,
	                                     int transports, String iface, int id);
	/* The machine's network again. */
	private static native void clearNetwork();
	/* The device slot's network changed, as its backend says it (atl_upcall_network_changed). */
	public static native void networkChanged();
	/* Runs job that many times, one run after the other, on the calling app's device delivery thread, or
	 * (ofApp false) on the one of no app. */
	public static native void deliver(Runnable job, int times, boolean ofApp);
	/* Makes file, which a slow finalizer of shared code deletes: an ended app's own ones no longer run. */
	public static Object slowlyFinalized(java.io.File file) throws java.io.IOException {
		requireHooks();
		file.createNewFile();
		return new Object() {
			@Override
			protected void finalize() {
				android.os.SystemClock.sleep(500);
				file.delete();
			}
		};
	}

	/* A job of shared code, which a stop doesn't end: it takes ms, without a wait. */
	public static Runnable busy(int ms) {
		return () -> {
			for (long end = System.nanoTime() + ms * 1000000L; System.nanoTime() < end;)
				;
		};
	}

	/* Whether the calling thread's app has ended or failed. */
	public static native boolean appHasEnded();

	/* The Java clean-up at the end of the calling thread's app hangs until unblock. */
	public static native void hangCleanUp();
	/* The end of the calling thread's app isn't over until unblock. */
	public static native void holdEnd();
	/* Waits in native code until any app calls unblock. */
	public static native void block();
	/** Keeps the calling thread runnable for ms: no thread gets past a collection or a pause of all until then. */
	@FastNative
	public static native void holdVm(int ms);
	public static native void unblock();

	/** One for all apps, with code of an app's under its locks. */
	public static final java.util.concurrent.ConcurrentHashMap<String, Object> shared = new java.util.concurrent.ConcurrentHashMap<>();
	/* Makes n global references that nothing deletes. */
	public static native void leakGlobals(int n);

	/* What the VM has once and a test sets: one app at a time has it, until it released each take of its. */
	private static final class Turn {
		private static final java.util.List<Turn> all = new java.util.concurrent.CopyOnWriteArrayList<>();
		private final Runnable restore;
		private int takes;
		private ATLLoadedApp by;

		Turn(Runnable restore) {
			this.restore = restore;
			all.add(this);
		}

		synchronized void take() throws InterruptedException {
			ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
			while (takes > 0 && by != app)
				wait();
			by = app;
			takes++;
		}

		void release() {
			try {
				restore.run();
			} finally {
				free();
			}
		}

		private synchronized void free() {
			if (takes == 0 || --takes > 0)
				return;
			by = null;
			notifyAll();
		}

		private synchronized boolean isOf(ATLLoadedApp app) {
			return takes > 0 && by == app;
		}

		static void giveBack(ATLLoadedApp app) {
			for (Turn turn : all) {
				while (turn.isOf(app))
					turn.release();
			}
		}
	}

	/* All of them; the vibrator's and the rest's test backends are in place then. */
	public static void takeAll() throws InterruptedException {
		takeNetwork();
		takeVibrator(false, 0);
		takeClipboard();
		takeWallpaper();
		takeShell();
		takeAccess();
		takeMediaSink();
	}

	private static final java.util.Map<String, java.lang.ref.WeakReference<Object>> let_go = new java.util.LinkedHashMap<>();
	private static int runs_let_go;
	private static final java.util.List<String> posted_after_end = new java.util.ArrayList<>();

	/* From C, before the end lets go of the run. */
	private static void letGo(ATLLoadedApp app) {
		String name = app.packageName();
		if (app.main_looper != null && new android.os.Handler(app.main_looper).post(() -> {})) {
			synchronized (let_go) {
				posted_after_end.add(name + "'s main thread takes a post");
			}
		}
		Object[] parts = {"record", app, "group", app.group, "domain", app.cleanup_domain, "loader", app.class_loader, "application", app.application};
		synchronized (let_go) {
			String run = name + " (run " + ++runs_let_go + ")";
			for (int i = 0; i < parts.length; i += 2) {
				if (parts[i + 1] != null)
					let_go.put(run + "'s " + parts[i], new java.lang.ref.WeakReference<>(parts[i + 1]));
			}
		}
	}

	/* What is still there of the runs that ended, after collections for up to that long; empty: all is garbage. Null:
	 * no run was let go. */
	public static java.util.List<String> leftOfRuns(int ms) throws InterruptedException {
		for (long end = android.os.SystemClock.uptimeMillis() + ms;; Thread.sleep(100)) {
			Runtime.getRuntime().gc();
			java.util.List<String> left;
			synchronized (let_go) {
				if (let_go.isEmpty())
					left = null;
				else {
					left = new java.util.ArrayList<>(posted_after_end);
					for (java.util.Map.Entry<String, java.lang.ref.WeakReference<Object>> part : let_go.entrySet())
						if (part.getValue().get() != null)
							left.add(part.getKey());
				}
			}
			if ((left != null && left.isEmpty()) || android.os.SystemClock.uptimeMillis() > end)
				return left;
		}
	}

	/* From C, at the end of app. */
	private static void appEnded(ATLLoadedApp app) {
		Turn.giveBack(app);
	}

	/* The machine's own network, vibrator, clipboard, wallpaper, shell, access and output, until releaseMachine: no other app of the
	 * run puts a test one in their place meanwhile. */
	public static void takeMachine() throws InterruptedException {
		for (Turn turn : machine())
			turn.take();
	}
	public static void releaseMachine() {
		for (Turn turn : machine())
			turn.free();
	}
	private static Turn[] machine() {
		return new Turn[] {network_turn, vibrator_turn, clipboard_turn, wallpaper_turn, shell_turn, access_turn, media_sink_turn};
	}

	private static final Turn network_turn = new Turn(ATLTestHooks::restoreNetwork);
	/* The VM has one network: the apps of a run take turns setting it, until releaseNetwork, which
	 * gives back the machine's and tells the watching managers. */
	public static void takeNetwork() throws InterruptedException {
		network_turn.take();
	}
	public static void releaseNetwork() {
		network_turn.release();
	}
	private static void restoreNetwork() {
		clearNetwork();
		networkChanged();
	}

	private static final Turn vibrator_turn = new Turn(ATLTestHooks::clearVibrator);
	/* A present test vibrator replaces the machine's in the device slot until releaseVibrator; it
	 * logs its calls (vibratorLog). The VM has one vibrator: the apps of a run take turns. */
	public static void takeVibrator(boolean amplitudeControl, int performMs) throws InterruptedException {
		vibrator_turn.take();
		setVibrator(amplitudeControl, performMs);
	}
	public static void releaseVibrator() {
		vibrator_turn.release();
	}
	/* The test vibrator's calls since the last read, a line each: "on <ms>", "amplitude <1-255>",
	 * "off", "perform <effect> <strength>"; "overflow" ends a log that outgrew its buffer. */
	public static native String vibratorLog();
	private static native void setVibrator(boolean amplitudeControl, int performMs);
	private static native void clearVibrator();

	private static final Turn clipboard_turn = new Turn(() -> setClipboard(false));
	/* An empty test host clipboard replaces the machine's in the system slot until releaseClipboard.
	 * Each switch tells the watching managers, as a copy would. The VM has one clipboard: the apps of
	 * a run take turns. */
	public static void takeClipboard() throws InterruptedException {
		clipboard_turn.take();
		setClipboard(true);
	}
	public static void releaseClipboard() {
		clipboard_turn.release();
	}
	/* Another app's copy on the test host clipboard: its item (null fields absent), as the host's
	 * text, HTML and URI. */
	public static native void hostCopy(String text, String html, String uri);
	/* The test host clipboard's item, what Dine last wrote unless hostCopy came since: {text, html,
	 * uri}; null when empty. */
	public static native String[] hostItem();
	private static native void setClipboard(boolean test);

	private static final Turn wallpaper_turn = new Turn(() -> setWallpaper(false));
	/* A test wallpaper replaces the machine's in the system slot until releaseWallpaper: allowed, it
	 * keeps what is set instead of setting it. The VM has one wallpaper: the apps of a run take turns. */
	public static void takeWallpaper() throws InterruptedException {
		wallpaper_turn.take();
		setWallpaper(true);
	}
	public static void releaseWallpaper() {
		wallpaper_turn.release();
	}
	/* The PNG last set on the test wallpaper since the take; null: none. */
	public static native byte[] wallpaperPng();
	private static native void setWallpaper(boolean test);

	/* What the system slot's backend calls when the host's distributor answers
	 * (atl_upcall_push_endpoint, atl_upcall_push_message): the app that exported pkg gets it. */
	public static native void pushEndpoint(String pkg, String token, String endpoint);
	public static native void pushMessage(String pkg, String token, byte[] message);

	private static final Turn shell_turn = new Turn(() -> setShell(false));
	/* A test shell replaces the machine's in the shell slot until releaseShell: it opens nothing
	 * until shellOpens and shares nothing until shellShares, and logs its calls (shellLog) instead of
	 * making them. The VM has one shell: the apps of a run take turns. */
	public static void takeShell() throws InterruptedException {
		shell_turn.take();
		setShell(true);
	}
	public static void releaseShell() {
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

	/* The device slot's access for kind (ATLPermissions.KIND_*) from now on: a test host that asks
	 * as iOS does, its answer access (ATLPermissions.ACCESS_*); a set to a determined access ends
	 * the requests waiting on it. */
	public static native void setAccess(int kind, int access);
	private static native void clearAccess(int kind);
	/* Dine on the test host in the foreground or not: the background ends every waiting request. */
	public static native void setForeground(boolean foreground);
	/* The test host's requests for kind since the last call. */
	public static native int accessRequests(int kind);

	private static final Turn access_turn = new Turn(ATLTestHooks::restoreAccess);
	/* The VM has one host: the apps of a run take turns setting it and the location switch, until
	 * releaseAccess, which gives back the machine's access for each kind and switch, with Dine in
	 * the foreground. */
	public static void takeAccess() throws InterruptedException {
		access_turn.take();
	}
	public static void releaseAccess() {
		access_turn.release();
	}
	private static void restoreAccess() {
		for (int kind = 0; kind < ATLPermissions.KINDS; kind++)
			clearAccess(kind);
		setForeground(true);
		setLocationEnabled(-1);
	}

	private static final Turn media_sink_turn = new Turn(ATLTestHooks::releaseMediaSinkNative);
	/* The test sink in stepped mode takes the output streams, sounds and players opened from now on
	 * until releaseMediaSink: silent, they play only stepMediaClock's frames. A sink sound or
	 * player is its file's bytes as 16-bit stereo frames; a sound loads at the next step. An
	 * AudioRecord opened meanwhile records from the test microphone. The VM has one output: the
	 * apps of a run take turns. */
	public static void takeMediaSink() throws InterruptedException {
		media_sink_turn.take();
		takeMediaSinkNative();
	}
	public static void releaseMediaSink() {
		media_sink_turn.release();
	}
	/* Each started stream of the stepped sink plays up to frames more of what it holds, and each
	 * playing voice or player of it frames more. */
	public static native void stepMediaClock(int frames);
	/* Each recording AudioRecord of the test microphone captures samples, frames of its channels,
	 * as many as its buffer has room for; a float one gets each sample / 32768. */
	public static native void feedMicrophone(short[] samples);
	/* The test sink's output streams not closed yet. */
	public static native int openMediaStreams();
	/* The test sink's voices playing now: not paused, not ended, not stopped. */
	public static native int playingMediaVoices();
	/* The left and right gain of the test sink's player opened last, its app's duck in them; null: none
	 * is open. */
	public static native float[] mediaPlayerGain();
	/* The test sink's players playing now. */
	public static native int playingMediaPlayers();
	/* The audio decoders open now, every app's. */
	public static native int openMediaCodecs();
	/* The MediaExtractors with a file open now, every app's. */
	public static native int openMediaExtractors();
	/* The test sink holds frames as a device's queue until releaseMediaSink: its streams'
	 * timestamps trail their played frames by them. */
	public static native void setMediaSinkLatency(int frames);
	/* The frames the backend's render blocks rendered since the process started. */
	public static native long renderedFrames();
	/* Asks the machine's output device for passes of frames, of its own again with 0: the
	 * frames of a pass it runs now, 0 where the backend has no say. */
	public static native int setMediaDevicePass(int frames);
	/* Ends what the calling thread's app says on the stepped test sink, done or failed; false: it
	 * says nothing. */
	public static native boolean endSpeech(boolean ok);
	/* The last the test sink's speech got from the calling thread's app: "voice rate pitch volume
	 * text"; null: nothing. */
	public static native String lastSpeech();
	private static native void takeMediaSinkNative();
	private static native void releaseMediaSinkNative();
	/* An interruption of the host begins, its entry holding gain (AudioManager's AUDIOFOCUS_GAIN_*;
	 * the media slot's upcall gives GAIN_TRANSIENT), or ends with or without shouldResume, as the
	 * upcall: ATLAudioFocus hears of it on the joined apps' main threads. */
	public static native void mediaHostEvent(boolean began, boolean shouldResume, int gain);
	/* The last session policy given to the media slot (its enum media_session_policy), + 4 while
	 * recording; -1 before the first. */
	public static native int mediaSession();
	/* The sessions given to the media slot since the process started, unchanged ones included. */
	public static native int mediaSessionSets();
	/* How the host answers a focus request during its interruption from now on: 1 it gives way
	 * (its end without shouldResume comes), 0 it doesn't, 2 it had ended with shouldResume (that
	 * end comes), -1 the media slot's answer. */
	public static native void setMediaActivation(int answer);
	/* The duck factor the tracks of the calling thread's app play at: 1 while not ducked. */
	public static native float mediaDuck();

	/* One more app of pkg's code, which no host runs: it has no main thread, and the threads made in
	 * its group are its. endApp ends what the C services hold of it, as its window's close does first. */
	public static ATLLoadedApp newApp(android.content.pm.PackageParser.Package pkg) {
		requireHooks();
		ATLLoadedApp app = ATLLoadedApp.load(pkg);
		app.native_app = newAppNative(app);
		return app;
	}
	public static void endApp(ATLLoadedApp app) {
		endAppNative(app.native_app);
	}
	private static native long newAppNative(ATLLoadedApp record);
	/* The app that a native thread gets when it attaches to the VM and names no thread group; null: none. */
	public static native ATLLoadedApp attachedApp();
	private static native void endAppNative(long app);

	/* What a failure's report says of an uncaught exception: its code, its summary, its stack trace. */
	public static native String[] describeFailure(Throwable exception);
	/* The report of it as the calling thread's app's failure. It makes no Java object of its own, so
	 * the heap may be full; lastFailureReport is the path of the last one, null when it wasn't written. */
	public static native void reportFailure(Throwable exception);
	public static native String lastFailureReport();
	/* gtk: the crash window over this report, once the process has ended; false: turned off, or it can't be started. */
	public static native boolean showCrashWindow(String report);
	/* Until the next report, or an app's start: its stack trace then needs room in the heap. */
	public static void dropFailureReserve() {
		requireHooks();
		ATLFailures.reserve = null;
	}

	// runtime permissions: the Java ones call it first, as this class ships in every build
	private static native void requireHooks();
	private static final java.util.HashMap<String, java.util.ArrayDeque<String>> permission_answers = new java.util.HashMap<>();
	private static final java.util.HashMap<String, java.util.ArrayList<String>> permission_dialogs = new java.util.HashMap<>();

	/* The package's next permission questions are answered with these button labels, in order,
	 * in place of any earlier script; resetPermissions ends the script. */
	public static void answerPermissions(String pkg, String... labels) {
		requireHooks();
		synchronized (permission_answers) {
			permission_answers.put(pkg, new java.util.ArrayDeque<>(java.util.Arrays.asList(labels)));
			permission_dialogs.put(pkg, new java.util.ArrayList<>());
		}
	}

	/* The questions shown to the package since the last call, once it has had answers, each as
	 * "title | positive | negative | neutral" ("-": no such button), and "missing <label>" when it
	 * lacked the scripted answer, which was then "Deny". */
	public static java.util.List<String> permissionDialogs(String pkg) {
		requireHooks();
		synchronized (permission_answers) {
			java.util.ArrayList<String> dialogs = permission_dialogs.get(pkg);
			if (dialogs == null)
				return new java.util.ArrayList<>();
			java.util.ArrayList<String> taken = new java.util.ArrayList<>(dialogs);
			dialogs.clear();
			return taken;
		}
	}

	// ATLPermissions': the question it shows to pkg; the scripted button's label, or null with no script
	static String permissionShown(String pkg, String title, String positive, String negative, String neutral) {
		synchronized (permission_answers) {
			java.util.ArrayDeque<String> answers = permission_answers.get(pkg);
			if (answers == null)
				return null;
			java.util.ArrayList<String> dialogs = permission_dialogs.get(pkg);
			dialogs.add(title + " | " + positive + " | " + negative + " | " + (neutral != null ? neutral : "-"));
			String answer = answers.poll();
			if (answer == null || !(answer.equals(positive) || answer.equals(negative) || answer.equals(neutral))) {
				dialogs.add("missing " + answer);
				return negative;
			}
			return answer;
		}
	}

	/* Deletes the package's stored permission answers and its answer script. */
	public static void resetPermissions(String pkg) {
		requireHooks();
		synchronized (permission_answers) {
			permission_answers.remove(pkg);
			permission_dialogs.remove(pkg);
		}
		ATLInstaller.clearPermissions(pkg);
		permissionsChanged(pkg);
	}

	/* Stores flags (ATLPermissions.GRANTED, PackageManager.FLAG_PERMISSION_*) for the package's permission. */
	public static void setPermissionFlags(String pkg, String permission, int flags) {
		requireHooks();
		ATLInstaller.setPermissionFlags(pkg, java.util.Collections.singletonMap(permission, flags));
		permissionsChanged(pkg);
	}

	// as Android's grant and revoke reach the app's location records at once
	private static void permissionsChanged(String pkg) {
		ATLLoadedApp app = ATLLoadedAppManager.peekAppFromPackageName(pkg);
		if (app != null)
			app.permissionsChanged();
	}

	/* Temporary (:=general-todo::DINE-18=:): what Dine's launcher button does, the reset marker in the prefix, by ATL's C. */
	public static native void writePermissionsReset();
}
