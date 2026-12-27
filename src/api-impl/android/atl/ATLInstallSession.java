/*
 * Portions Copyright (C) 2014 The Android Open Source Project, from
 * services/core/java/com/android/server/pm/PackageInstallerSession.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
package android.atl;

import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageInstaller.SessionInfo;
import android.content.pm.PackageInstaller.SessionParams;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.MathUtils;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * The state behind {@link PackageInstaller.Session}. Sessions are the process's, as an installed
 * package is, and stay when their app ends: they name it by its package.
 */
public final class ATLInstallSession {
	private static final Map<Integer, ATLInstallSession> sessions = new TreeMap<>(); // guarded by itself
	private static final Random random = new Random();

	public final String owner;
	/** What the system's installer sees; its dialog compares it by identity. */
	public final PackageInstaller.Session forInstaller = new PackageInstaller.Session(this);
	private final Object committing = new Object(); // taken before this
	private final int id;
	private final SessionParams params;
	private final List<String> names = new ArrayList<>(); // names.get(i)'s bytes are in written(i)
	private File dir; // null until the first open()
	private int opened;
	private int writing;
	private boolean sealed;
	private boolean finished;
	private ATLInstaller.Staged staged;
	private IntentSender receiver;
	private float clientProgress;
	private float internalProgress;
	private float progress;
	private float reportedProgress = -1;
	private long updated = System.currentTimeMillis();

	private ATLInstallSession(int id, String owner, SessionParams params) {
		this.id = id;
		this.owner = owner;
		this.params = params;
	}

	public static int create(String owner, SessionParams params) {
		if (params.mode != SessionParams.MODE_FULL_INSTALL && params.mode != SessionParams.MODE_INHERIT_EXISTING)
			throw new IllegalArgumentException("Invalid install mode: " + params.mode);
		if (params.isMultiPackage || params.isStaged)
			throw new IllegalArgumentException("Multi-package and staged sessions aren't supported");
		if (params.installerPackageName != null && !params.installerPackageName.equals(owner))
			throw new SecurityException("Package " + params.installerPackageName + " does not belong to " + owner);
		int id;
		synchronized (sessions) {
			do {
				id = random.nextInt(Integer.MAX_VALUE - 1) + 1;
			} while (sessions.containsKey(id));
			sessions.put(id, new ATLInstallSession(id, owner, params.copy()));
		}
		int created = id;
		PackageInstaller.notifySessionCallbacks(callback -> callback.onCreated(created));
		return id;
	}

	/** Null for a session that ended or never was. */
	public static ATLInstallSession get(int id) {
		synchronized (sessions) {
			return sessions.get(id);
		}
	}

	/** It gets no status any more: nothing starts the app again for one (:=multi-app::MA4=:). */
	private static void appEnded(ATLLoadedApp app) {
		List<ATLInstallSession> all;
		synchronized (sessions) {
			all = new ArrayList<>(sessions.values());
		}
		for (ATLInstallSession session : all) {
			synchronized (session) {
				if (session.receiver != null && session.receiver.atlApp() == app)
					session.receiver = null;
			}
		}
	}

	/** owner: null for every app's. */
	public static List<SessionInfo> infos(String owner) {
		List<ATLInstallSession> found = new ArrayList<>();
		synchronized (sessions) {
			for (ATLInstallSession session : sessions.values())
				if (owner == null || owner.equals(session.owner))
					found.add(session);
		}
		List<SessionInfo> infos = new ArrayList<>();
		for (ATLInstallSession session : found)
			infos.add(session.info());
		return infos;
	}

	public synchronized SessionInfo info() {
		SessionInfo info = new SessionInfo();
		info.sessionId = id;
		info.installerPackageName = owner;
		info.progress = progress;
		info.sealed = sealed;
		info.isCommitted = sealed;
		info.active = opened > 0;
		info.mode = params.mode;
		info.installReason = params.installReason;
		info.sizeBytes = params.sizeBytes;
		info.appPackageName = params.appPackageName;
		info.appIcon = params.appIcon;
		info.appLabel = params.appLabel;
		info.installLocation = params.installLocation;
		info.originatingUri = params.originatingUri;
		info.originatingUid = params.originatingUid;
		info.referrerUri = params.referrerUri;
		info.installFlags = params.installFlags;
		info.updatedMillis = updated;
		return info;
	}

	public synchronized void setAppIcon(Bitmap icon) {
		params.appIcon = icon;
		badgingChanged();
	}

	public synchronized void setAppLabel(String label) {
		params.appLabel = label;
		badgingChanged();
	}

	private void badgingChanged() {
		updated = System.currentTimeMillis();
		PackageInstaller.notifySessionCallbacks(callback -> callback.onBadgingChanged(id));
	}

	public synchronized void open() throws IOException {
		if (dir == null && !finished) {
			dir = ATLInstaller.newStagingDir();
			internalProgress = 0.25f;
			computeProgress(true);
		}
		if (opened++ == 0)
			PackageInstaller.notifySessionCallbacks(callback -> callback.onActiveChanged(id, true));
	}

	public synchronized void close() {
		if (--opened == 0)
			PackageInstaller.notifySessionCallbacks(callback -> callback.onActiveChanged(id, false));
	}

	/* Copyright (C) 2014 The Android Open Source Project */
	public synchronized void setClientProgress(float progress) {
		// Always publish first staging movement
		boolean forcePublish = clientProgress == 0;
		clientProgress = progress;
		computeProgress(forcePublish);
	}

	public synchronized void addClientProgress(float progress) {
		setClientProgress(clientProgress + progress);
	}

	private void computeProgress(boolean forcePublish) {
		progress = MathUtils.constrain(clientProgress * 0.8f, 0f, 0.8f)
		    + MathUtils.constrain(internalProgress * 0.2f, 0f, 0.2f);
		// Only publish when meaningful change
		if (forcePublish || Math.abs(progress - reportedProgress) >= 0.01) {
			float reported = reportedProgress = progress;
			PackageInstaller.notifySessionCallbacks(callback -> callback.onProgressChanged(id, reported));
		}
	}

	private void assertNotSealed(String cookie) {
		if (sealed)
			throw new SecurityException(cookie + " not allowed after commit");
		if (finished || dir == null)
			throw new SecurityException(cookie + " not allowed after the session's end");
	}

	private File written(int i) {
		return new File(dir, "written" + i);
	}

	public synchronized OutputStream openWrite(String name, long offset, long length) throws IOException {
		if (name.isEmpty() || name.startsWith(".") || name.indexOf('/') >= 0 || name.indexOf('\0') >= 0)
			throw new IllegalArgumentException("Invalid name: " + name);
		assertNotSealed("openWrite");
		int i = names.indexOf(name);
		boolean added = i < 0;
		if (added)
			i = names.size();
		ParcelFileDescriptor fd = ParcelFileDescriptor.open(written(i),
		    ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_WRITE_ONLY);
		if (offset > 0) {
			try {
				Os.lseek(fd.getFileDescriptor(), offset, OsConstants.SEEK_SET);
			} catch (ErrnoException e) {
				fd.close();
				throw e.rethrowAsIOException();
			}
		}
		if (added)
			names.add(name);
		writing++;
		return new Written(fd);
	}

	private final class Written extends ParcelFileDescriptor.AutoCloseOutputStream {
		private boolean closed;

		Written(ParcelFileDescriptor fd) {
			super(fd);
		}

		@Override
		public void close() throws IOException {
			synchronized (ATLInstallSession.this) {
				if (!closed) {
					closed = true;
					writing--;
				}
			}
			super.close();
		}
	}

	public void fsync(OutputStream out) throws IOException {
		if (!(out instanceof Written))
			throw new IllegalArgumentException("Unrecognized stream");
		((Written)out).getFD().sync();
	}

	public synchronized String[] getNames() {
		return names.toArray(new String[0]);
	}

	public synchronized InputStream openRead(String name) throws IOException {
		assertNotSealed("openRead");
		int i = names.indexOf(name);
		if (i < 0)
			throw new FileNotFoundException(name);
		return new ParcelFileDescriptor.AutoCloseInputStream(
		    ParcelFileDescriptor.open(written(i), ParcelFileDescriptor.MODE_READ_ONLY));
	}

	public synchronized void removeSplit(String name) {
		assertNotSealed("removeSplit");
		throw new IllegalStateException("Must inherit an existing package to remove a split");
	}

	public void transfer(String packageName) throws PackageManager.NameNotFoundException {
		ATLLoadedApp.ofCurrentThreadOrThrow().getPackageManager().getApplicationInfo(packageName, 0);
		throw new SecurityException("Destination package " + packageName
		                            + " does not have the android.permission.INSTALL_PACKAGES permission");
	}

	public void commit(IntentSender statusReceiver) {
		if (statusReceiver == null)
			throw new NullPointerException("statusReceiver");
		String packageName;
		String failure = null;
		// info() must not wait for the parse; a second commit does
		synchronized (committing) {
			boolean first;
			synchronized (this) {
				if (finished)
					throw new SecurityException("commit not allowed after the session's end");
				first = !sealed;
				if (first && writing > 0)
					throw new SecurityException("Files still open");
				ATLLoadedApp app = statusReceiver.atlApp();
				receiver = app == null || !app.hasEnded() ? statusReceiver : null;
				if (first) {
					sealed = true;
					clientProgress = 1;
					computeProgress(true);
				}
			}
			ATLInstaller.Staged checked = null;
			if (first) {
				try {
					checked = stage();
				} catch (IOException | RuntimeException e) {
					failure = "INSTALL_FAILED_INVALID_APK: " + e.getMessage();
				}
			}
			synchronized (this) {
				if (finished) {
					// abandon() reported the end; its delete may have missed a file being renamed
					if (first && dir != null)
						ATLInstaller.deleteDir(dir);
					return;
				}
				if (failure != null) {
					finished = true;
				} else if (first) {
					staged = checked;
					internalProgress = 0.5f;
					computeProgress(true);
				}
				packageName = staged != null ? staged.pkg.packageName : null;
			}
		}
		if (failure != null) {
			if (dir != null)
				ATLInstaller.deleteDir(dir);
			finish(PackageInstaller.STATUS_FAILURE_INVALID, PackageManager.INSTALL_FAILED_INVALID_APK, params.appPackageName, failure);
			return;
		}
		Intent status = new Intent();
		status.putExtra(PackageInstaller.EXTRA_SESSION_ID, id);
		status.putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION);
		status.putExtra(PackageInstaller.EXTRA_PACKAGE_NAME, packageName);
		status.putExtra(Intent.EXTRA_INTENT, new Intent(PackageInstaller.ACTION_CONFIRM_INSTALL)
		                                         .putExtra(PackageInstaller.EXTRA_SESSION_ID, id));
		send(statusReceiver, status);
	}

	/** Gives the files their stored names, the base first, makes them durable and checks the base. */
	private ATLInstaller.Staged stage() throws IOException {
		if (params.mode == SessionParams.MODE_INHERIT_EXISTING)
			throw new IOException("adding to an installed package isn't supported");
		if (names.isEmpty())
			throw new IOException("No packages staged");
		int base = Math.max(names.indexOf("base.apk"), 0);
		String[] files = new String[names.size()];
		files[0] = store(base, 0);
		for (int i = 0, stored = 1; i < names.size(); i++)
			if (i != base)
				files[stored] = store(i, stored++);
		ATLRegistry.fsync(dir);
		ATLInstaller.Staged checked = ATLInstaller.stageDir(dir, files);
		String name = checked.pkg.packageName;
		if (params.appPackageName != null && !params.appPackageName.equals(name))
			throw new IOException("base package " + name + " inconsistent with " + params.appPackageName);
		return checked;
	}

	private String store(int i, int stored) throws IOException {
		String name = ATLInstaller.storedName(stored);
		File file = new File(dir, name);
		if (!written(i).renameTo(file))
			throw new IOException("can't rename " + written(i));
		ATLRegistry.fsync(file);
		return name;
	}

	public synchronized boolean isFinished() {
		return finished;
	}

	public synchronized ATLInstaller.Staged staged() {
		return staged;
	}

	public ATLInstaller.Result confirmed(boolean accepted, boolean allowFakeSignature) {
		ATLInstaller.Staged answered;
		synchronized (this) {
			if (staged == null)
				return null;
			answered = staged;
			staged = null;
			finished = true;
		}
		if (!accepted) {
			ATLInstaller.abandon(answered);
			finish(PackageInstaller.STATUS_FAILURE_ABORTED, PackageManager.INSTALL_FAILED_ABORTED,
			       answered.pkg.packageName, "INSTALL_FAILED_ABORTED: User rejected permissions");
			return null;
		}
		ATLInstaller.Result result = ATLInstaller.commit(answered, true, allowFakeSignature, owner);
		finish(result.status, result.legacyStatus, answered.pkg.packageName, result.message);
		return result;
	}

	public void abandon() {
		File abandoned;
		String packageName;
		synchronized (this) {
			if (finished)
				return;
			finished = true;
			abandoned = dir;
			packageName = staged != null ? staged.pkg.packageName : params.appPackageName;
			staged = null;
		}
		if (abandoned != null)
			ATLInstaller.deleteDir(abandoned);
		finish(PackageInstaller.STATUS_FAILURE_ABORTED, PackageManager.INSTALL_FAILED_ABORTED, packageName,
		       "INSTALL_FAILED_ABORTED: Session was abandoned");
	}

	/** Once per session, by whoever set finished. */
	private void finish(int status, int legacyStatus, String packageName, String message) {
		synchronized (sessions) {
			sessions.remove(id);
		}
		boolean success = status == PackageInstaller.STATUS_SUCCESS;
		IntentSender committed;
		synchronized (this) {
			committed = receiver;
		}
		if (committed != null) {
			Intent ended = new Intent();
			ended.putExtra(PackageInstaller.EXTRA_SESSION_ID, id);
			ended.putExtra(PackageInstaller.EXTRA_STATUS, status);
			ended.putExtra(PackageInstaller.EXTRA_LEGACY_STATUS, legacyStatus);
			ended.putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, message != null ? message : success ? "INSTALL_SUCCEEDED" : "INSTALL_FAILED");
			if (packageName != null)
				ended.putExtra(PackageInstaller.EXTRA_PACKAGE_NAME, packageName);
			send(committed, ended);
		}
		PackageInstaller.notifySessionCallbacks(callback -> callback.onFinished(id, success));
	}

	/** A cancelled receiver wants no status. */
	public static void send(IntentSender receiver, Intent fillIn) {
		try {
			receiver.sendIntent(null, 0, fillIn, null, null);
		} catch (IntentSender.SendIntentException ignored) {
		}
	}
}
