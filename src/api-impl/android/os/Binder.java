/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/os/Binder.java at android-security-10.0.0_r75,
 * Apache License 2.0; see licensing/AOSP.md.
 */
package android.os;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;

/**
 * A local binder object. There is one process and no driver: {@link #transact} runs
 * {@link #onTransact} on the caller's thread, and the calling identity is always this process's.
 */
public class Binder implements IBinder {
	private IInterface mOwner;
	private String mDescriptor;

	public Binder() {
		this(null);
	}

	public Binder(String descriptor) {
		mDescriptor = descriptor;
	}

	public static final int getCallingPid() {
		return Process.myPid();
	}

	public static final int getCallingUid() {
		return Process.myUid();
	}

	public static final UserHandle getCallingUserHandle() {
		return new UserHandle(UserHandle.getUserId(getCallingUid()));
	}

	private static final ThreadLocal<int[]> sTransactionDepth = ThreadLocal.withInitial(() -> new int[1]);

	/** @hide True inside an {@link #onTransact} that {@link #transact} runs. */
	public static final boolean isHandlingTransaction() {
		return sTransactionDepth.get()[0] > 0;
	}

	public static final int getCallingUidOrThrow() {
		if (!isHandlingTransaction())
			throw new IllegalStateException("Thread is not in a binder transcation");
		return getCallingUid();
	}

	public static final long clearCallingIdentity() {
		return ((long)getCallingUid() << 32) | (getCallingPid() & 0xffffffffL);
	}

	public static final void restoreCallingIdentity(long token) {}

	public static final void flushPendingCommands() {}

	/* Copyright (C) 2006 The Android Open Source Project: attachInterface to linkToDeath */
	public void attachInterface(IInterface owner, String descriptor) {
		mOwner = owner;
		mDescriptor = descriptor;
	}

	public String getInterfaceDescriptor() {
		return mDescriptor;
	}

	public boolean pingBinder() {
		return true;
	}

	public boolean isBinderAlive() {
		return true;
	}

	public IInterface queryLocalInterface(String descriptor) {
		if (mDescriptor != null && mDescriptor.equals(descriptor))
			return mOwner;
		return null;
	}

	protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
		if (code == INTERFACE_TRANSACTION) {
			reply.writeString(getInterfaceDescriptor());
			return true;
		} else if (code == DUMP_TRANSACTION) {
			ParcelFileDescriptor fd = data.readFileDescriptor();
			String[] args = data.readStringArray();
			if (fd != null) {
				try {
					dump(fd.getFileDescriptor(), args);
				} finally {
					try {
						fd.close();
					} catch (IOException e) {
					}
				}
			}
			if (reply != null)
				reply.writeNoException();
			return true;
		}
		return false;
	}

	public void dump(FileDescriptor fd, String[] args) {
		PrintWriter pw = new PrintWriter(new FileOutputStream(fd));
		try {
			dump(fd, pw, args);
		} catch (SecurityException e) {
			pw.println("Security exception: " + e.getMessage());
			throw e;
		} catch (Throwable e) {
			pw.println();
			pw.println("Exception occurred while dumping:");
			e.printStackTrace(pw);
		} finally {
			pw.flush();
		}
	}

	public void dumpAsync(final FileDescriptor fd, final String[] args) {
		final PrintWriter pw = new PrintWriter(new FileOutputStream(fd));
		new Thread("Binder.dumpAsync") {
			public void run() {
				try {
					dump(fd, pw, args);
				} finally {
					pw.flush();
				}
			}
		}.start();
	}

	protected void dump(FileDescriptor fd, PrintWriter fout, String[] args) {}

	/** The driver's copy, in-process: onTransact reads data from its start, the caller reads reply from its start. */
	public final boolean transact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
		if (data != null)
			data.setDataPosition(0);
		int[] depth = sTransactionDepth.get();
		depth[0]++;
		boolean r;
		try {
			r = onTransact(code, data, reply, flags);
		} finally {
			depth[0]--;
		}
		if (reply != null)
			reply.setDataPosition(0);
		return r;
	}

	public void linkToDeath(DeathRecipient recipient, int flags) {}

	public boolean unlinkToDeath(DeathRecipient recipient, int flags) {
		return true;
	}
}
