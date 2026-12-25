/*
 * Copyright (C) 2010 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * From core/java/android/app/SharedPreferencesImpl.java at android-17.0.0_r2, modified: loads and writes on the
 * calling thread, apply() without a sync; listeners run on the main looper of the app.
 */

package android.app;

import static android.system.OsConstants.S_IRGRP;
import static android.system.OsConstants.S_IRUSR;
import static android.system.OsConstants.S_IRWXG;
import static android.system.OsConstants.S_IRWXU;
import static android.system.OsConstants.S_IWGRP;
import static android.system.OsConstants.S_IWUSR;
import static android.system.OsConstants.S_IXOTH;

import android.annotation.Nullable;
import android.atl.ATLLoadedApp;
import android.compat.annotation.UnsupportedAppUsage;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.system.ErrnoException;
import android.system.Os;
import android.util.Log;

import com.android.internal.util.XmlUtils;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.locks.ReentrantLock;

import org.xmlpull.v1.XmlPullParserException;

/** @hide */
public final class SharedPreferencesImpl implements SharedPreferences {
    private static final String TAG = "SharedPreferencesImpl";
    private static final Object CONTENT = new Object();

    // Lock ordering rules:
    //  - acquire SharedPreferencesImpl.mLock before EditorImpl.mLock
    //  - acquire mWritingToDiskLock before EditorImpl.mLock

    @UnsupportedAppUsage
    private final File mFile;
    private final File mBackupFile;
    /** Null until a thread of an app uses this object. */
    private volatile ATLLoadedApp mApp;
    private final Object mLock = new Object();
    private final ReentrantLock mWritingToDiskLock = new ReentrantLock();

    private Map<String, Object> mMap;

    private int mDiskWritesInFlight = 0;

    private boolean mLoaded = false;

    private final WeakHashMap<OnSharedPreferenceChangeListener, Object> mListeners =
            new WeakHashMap<OnSharedPreferenceChangeListener, Object>();

    /** The newest apply() that isn't written yet: a thread that holds mWritingToDiskLock writes it. */
    private MemoryCommitResult mApplied;

    /** Current memory state (always increasing) */
    private long mCurrentMemoryStateGeneration;

    /** Latest memory state that was committed to disk */
    private long mDiskStateGeneration;

    /** Whether the file as last written was synced; under mWritingToDiskLock. */
    private boolean mSynced = true;

    @UnsupportedAppUsage
    public SharedPreferencesImpl(File file, int mode) {
        mFile = file;
        mBackupFile = makeBackupFile(file);
        mLoaded = false;
        mMap = null;
        mApp = ATLLoadedApp.ofCurrentThread();
    }

    private ATLLoadedApp app() {
        if (mApp == null) {
            mApp = ATLLoadedApp.ofCurrentThread();
        }
        return mApp;
    }

    private void loadFromDiskLocked() {
        if (mBackupFile.exists()) {
            mFile.delete();
            mBackupFile.renameTo(mFile);
        }

        if (mFile.exists() && !mFile.canRead()) {
            Log.w(TAG, "Attempt to read preferences file " + mFile + " without permission");
        }

        Map<String, Object> map = null;
        if (mFile.canRead()) {
            try (BufferedInputStream str =
                    new BufferedInputStream(new FileInputStream(mFile), 16 * 1024)) {
                map = (Map<String, Object>) XmlUtils.readMapXml(str);
            } catch (Exception e) {
                Log.w(TAG, "Cannot read " + mFile.getAbsolutePath(), e);
            }
        }
        mMap = map != null ? map : new HashMap<>();
        mLoaded = true;
    }

    public static File makeBackupFile(File prefsFile) {
        return new File(prefsFile.getPath() + ".bak");
    }

    @Override
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        app();
        synchronized(mLock) {
            mListeners.put(listener, CONTENT);
        }
    }

    @Override
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        synchronized(mLock) {
            mListeners.remove(listener);
        }
    }

    private void ensureLoadedLocked() {
        if (!mLoaded) {
            loadFromDiskLocked();
        }
    }

    @Override
    public Map<String, ?> getAll() {
        synchronized (mLock) {
            ensureLoadedLocked();
            //noinspection unchecked
            return new HashMap<String, Object>(mMap);
        }
    }

    @Override
    @Nullable
    public String getString(String key, @Nullable String defValue) {
        synchronized (mLock) {
            ensureLoadedLocked();
            String v = (String)mMap.get(key);
            return v != null ? v : defValue;
        }
    }

    @Override
    @Nullable
    public Set<String> getStringSet(String key, @Nullable Set<String> defValues) {
        synchronized (mLock) {
            ensureLoadedLocked();
            Set<String> v = (Set<String>) mMap.get(key);
            return v != null ? v : defValues;
        }
    }

    @Override
    public int getInt(String key, int defValue) {
        synchronized (mLock) {
            ensureLoadedLocked();
            Integer v = (Integer)mMap.get(key);
            return v != null ? v : defValue;
        }
    }
    @Override
    public long getLong(String key, long defValue) {
        synchronized (mLock) {
            ensureLoadedLocked();
            Long v = (Long)mMap.get(key);
            return v != null ? v : defValue;
        }
    }
    @Override
    public float getFloat(String key, float defValue) {
        synchronized (mLock) {
            ensureLoadedLocked();
            Float v = (Float)mMap.get(key);
            return v != null ? v : defValue;
        }
    }
    @Override
    public boolean getBoolean(String key, boolean defValue) {
        synchronized (mLock) {
            ensureLoadedLocked();
            Boolean v = (Boolean)mMap.get(key);
            return v != null ? v : defValue;
        }
    }

    @Override
    public boolean contains(String key) {
        synchronized (mLock) {
            ensureLoadedLocked();
            return mMap.containsKey(key);
        }
    }

    @Override
    public Editor edit() {
        synchronized (mLock) {
            ensureLoadedLocked();
        }

        return new EditorImpl();
    }

    // Return value from EditorImpl#commitToMemory()
    private static class MemoryCommitResult {
        final long memoryStateGeneration;
        final boolean keysCleared;
        @Nullable final List<String> keysModified;
        @Nullable final Set<OnSharedPreferenceChangeListener> listeners;
        final Map<String, Object> mapToWriteToDisk;
        boolean writeToDiskResult = false;

        private MemoryCommitResult(long memoryStateGeneration, boolean keysCleared,
                @Nullable List<String> keysModified,
                @Nullable Set<OnSharedPreferenceChangeListener> listeners,
                Map<String, Object> mapToWriteToDisk) {
            this.memoryStateGeneration = memoryStateGeneration;
            this.keysCleared = keysCleared;
            this.keysModified = keysModified;
            this.listeners = listeners;
            this.mapToWriteToDisk = mapToWriteToDisk;
        }

    }

    public final class EditorImpl implements Editor {
        private final Object mEditorLock = new Object();

        private final Map<String, Object> mModified = new HashMap<>();

        private boolean mClear = false;

        @Override
        public Editor putString(String key, @Nullable String value) {
            synchronized (mEditorLock) {
                mModified.put(key, value);
                return this;
            }
        }
        @Override
        public Editor putStringSet(String key, @Nullable Set<String> values) {
            synchronized (mEditorLock) {
                mModified.put(key,
                        (values == null) ? null : new HashSet<String>(values));
                return this;
            }
        }
        @Override
        public Editor putInt(String key, int value) {
            synchronized (mEditorLock) {
                mModified.put(key, value);
                return this;
            }
        }
        @Override
        public Editor putLong(String key, long value) {
            synchronized (mEditorLock) {
                mModified.put(key, value);
                return this;
            }
        }
        @Override
        public Editor putFloat(String key, float value) {
            synchronized (mEditorLock) {
                mModified.put(key, value);
                return this;
            }
        }
        @Override
        public Editor putBoolean(String key, boolean value) {
            synchronized (mEditorLock) {
                mModified.put(key, value);
                return this;
            }
        }

        @Override
        public Editor remove(String key) {
            synchronized (mEditorLock) {
                mModified.put(key, this);
                return this;
            }
        }

        @Override
        public Editor clear() {
            synchronized (mEditorLock) {
                mClear = true;
                return this;
            }
        }

        @Override
        public void apply() {
            final MemoryCommitResult mcr = commitToMemory();
            enqueueApplied(mcr);
            writeApplied();
            notifyListeners(mcr);
        }

        // Returns true if any changes were made
        private MemoryCommitResult commitToMemory() {
            long memoryStateGeneration;
            boolean keysCleared = false;
            List<String> keysModified = null;
            Set<OnSharedPreferenceChangeListener> listeners = null;
            Map<String, Object> mapToWriteToDisk;

            synchronized (SharedPreferencesImpl.this.mLock) {
                // We optimistically don't make a deep copy until
                // a memory commit comes in when we're already
                // writing to disk.
                if (mDiskWritesInFlight > 0) {
                    // We can't modify our mMap as a currently
                    // in-flight write owns it.  Clone it before
                    // modifying it.
                    // noinspection unchecked
                    mMap = new HashMap<String, Object>(mMap);
                }
                mapToWriteToDisk = mMap;
                mDiskWritesInFlight++;

                boolean hasListeners = mListeners.size() > 0;
                if (hasListeners) {
                    keysModified = new ArrayList<String>();
                    listeners = new HashSet<OnSharedPreferenceChangeListener>(mListeners.keySet());
                }

                synchronized (mEditorLock) {
                    boolean changesMade = false;

                    if (mClear) {
                        if (!mapToWriteToDisk.isEmpty()) {
                            changesMade = true;
                            mapToWriteToDisk.clear();
                        }
                        keysCleared = true;
                        mClear = false;
                    }

                    for (Map.Entry<String, Object> e : mModified.entrySet()) {
                        String k = e.getKey();
                        Object v = e.getValue();
                        // "this" is the magic value for a removal mutation. In addition,
                        // setting a value to "null" for a given key is specified to be
                        // equivalent to calling remove on that key.
                        if (v == this || v == null) {
                            if (!mapToWriteToDisk.containsKey(k)) {
                                continue;
                            }
                            mapToWriteToDisk.remove(k);
                        } else {
                            if (mapToWriteToDisk.containsKey(k)) {
                                Object existingValue = mapToWriteToDisk.get(k);
                                if (existingValue != null && existingValue.equals(v)) {
                                    continue;
                                }
                            }
                            mapToWriteToDisk.put(k, v);
                        }

                        changesMade = true;
                        if (hasListeners) {
                            keysModified.add(k);
                        }
                    }

                    mModified.clear();

                    if (changesMade) {
                        mCurrentMemoryStateGeneration++;
                    }

                    memoryStateGeneration = mCurrentMemoryStateGeneration;
                }
            }
            return new MemoryCommitResult(memoryStateGeneration, keysCleared, keysModified,
                    listeners, mapToWriteToDisk);
        }

        @Override
        public boolean commit() {
            final MemoryCommitResult mcr = commitToMemory();
            mWritingToDiskLock.lock();
            try {
                writeToDisk(mcr, true);
            } finally {
                mWritingToDiskLock.unlock();
            }
            writeApplied();
            notifyListeners(mcr);
            return mcr.writeToDiskResult;
        }

        private void notifyListeners(final MemoryCommitResult mcr) {
            if (mcr.listeners == null || (mcr.keysModified == null && !mcr.keysCleared)) {
                return;
            }
            final ATLLoadedApp app = app();
            final Looper main = app != null ? app.main_looper : null;
            if (main != null && Looper.myLooper() != main) {
                new Handler(main).post(() -> notifyListeners(mcr));
                return;
            }
            // Android 11's change for apps that target it.
            if (mcr.keysCleared && app != null
                    && app.pkg.applicationInfo.targetSdkVersion >= Build.VERSION_CODES.R) {
                for (OnSharedPreferenceChangeListener listener : mcr.listeners) {
                    if (listener != null) {
                        listener.onSharedPreferenceChanged(SharedPreferencesImpl.this, null);
                    }
                }
            }
            for (int i = mcr.keysModified.size() - 1; i >= 0; i--) {
                final String key = mcr.keysModified.get(i);
                for (OnSharedPreferenceChangeListener listener : mcr.listeners) {
                    if (listener != null) {
                        listener.onSharedPreferenceChanged(SharedPreferencesImpl.this, key);
                    }
                }
            }
        }
    }

    private void enqueueApplied(MemoryCommitResult mcr) {
        synchronized (mLock) {
            if (mApplied != null) {
                mDiskWritesInFlight--; // of the older one, which is never written
                if (mApplied.memoryStateGeneration > mcr.memoryStateGeneration) {
                    return;
                }
            }
            mApplied = mcr;
        }
    }

    /** Never waits for the lock: a commit() may hold it for a sync, and writes mApplied after that. */
    private void writeApplied() {
        while (true) {
            synchronized (mLock) {
                if (mApplied == null) {
                    return;
                }
            }
            if (!mWritingToDiskLock.tryLock()) {
                return;
            }
            try {
                final MemoryCommitResult mcr;
                synchronized (mLock) {
                    mcr = mApplied;
                    mApplied = null;
                }
                if (mcr != null) {
                    writeToDisk(mcr, false);
                }
            } finally {
                mWritingToDiskLock.unlock();
            }
        }
    }

    /** Under mWritingToDiskLock. */
    private void writeToDisk(MemoryCommitResult mcr, boolean sync) {
        try {
            writeToFile(mcr, sync);
        } finally {
            synchronized (mLock) {
                mDiskWritesInFlight--;
            }
        }
    }

    private static FileOutputStream createFileOutputStream(File file) {
        FileOutputStream str = null;
        try {
            str = new FileOutputStream(file);
        } catch (FileNotFoundException e) {
            File parent = file.getParentFile();
            if (!parent.mkdir()) {
                Log.e(TAG, "Couldn't create directory for SharedPreferences file " + file);
                return null;
            }
            setPermissions(parent, S_IRWXU | S_IRWXG | S_IXOTH);
            try {
                str = new FileOutputStream(file);
            } catch (FileNotFoundException e2) {
                Log.e(TAG, "Couldn't create SharedPreferences file " + file, e2);
            }
        }
        return str;
    }

    private void writeToFile(MemoryCommitResult mcr, boolean sync) {
        boolean fileExists = mFile.exists();

        // Rename the current file so it may be used as a backup during the next read
        if (fileExists) {
            if (mDiskStateGeneration >= mcr.memoryStateGeneration) {
                mcr.writeToDiskResult = !sync || mSynced || syncFile();
                return;
            }

            boolean backupFileExists = mBackupFile.exists();

            if (!backupFileExists) {
                if (!mFile.renameTo(mBackupFile)) {
                    Log.e(TAG, "Couldn't rename file " + mFile
                          + " to backup file " + mBackupFile);
                    mcr.writeToDiskResult = false;
                    return;
                }
            } else {
                mFile.delete();
            }
        }

        // Attempt to write the file, delete the backup and return true as atomically as
        // possible.  If any exception occurs, delete the new file; next time we will restore
        // from the backup.
        try {
            FileOutputStream str = createFileOutputStream(mFile);

            if (str == null) {
                mcr.writeToDiskResult = false;
                return;
            }
            XmlUtils.writeMapXml(mcr.mapToWriteToDisk, str);

            if (sync) {
                Os.fsync(str.getFD());
            }

            str.close();
            setPermissions(mFile, S_IRUSR | S_IWUSR | S_IRGRP | S_IWGRP);

            // Writing was successful, delete the backup file if there is one.
            mBackupFile.delete();

            mDiskStateGeneration = mcr.memoryStateGeneration;
            mSynced = sync;

            mcr.writeToDiskResult = true;

            return;
        } catch (XmlPullParserException e) {
            Log.w(TAG, "writeToFile: Got exception:", e);
        } catch (IOException | ErrnoException e) {
            Log.w(TAG, "writeToFile: Got exception:", e);
        }

        // Clean up an unsuccessfully written file
        if (mFile.exists()) {
            if (!mFile.delete()) {
                Log.e(TAG, "Couldn't clean up partially-written file " + mFile);
            }
        }
        mcr.writeToDiskResult = false;
    }

    /** For a commit() of what an apply() wrote. */
    private boolean syncFile() {
        try (FileInputStream str = new FileInputStream(mFile)) {
            Os.fsync(str.getFD());
            mSynced = true;
        } catch (IOException | ErrnoException e) {
            Log.w(TAG, "Couldn't sync " + mFile, e);
        }
        return mSynced;
    }

    private static void setPermissions(File file, int mode) {
        try {
            Os.chmod(file.getPath(), mode);
        } catch (ErrnoException e) {
            Log.w(TAG, "Failed to chmod(" + file + "): " + e);
        }
    }
}
