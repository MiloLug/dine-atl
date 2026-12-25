/*
 * Portions Copyright (C) 2008 The Android Open Source Project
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
 * The API, the constants and convert() of core/java/android/os/storage/StorageManager.java at android-17.0.0_r2.
 */

package android.os.storage;

import android.atl.ATLLoadedApp;
import android.content.Context;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Environment;
import android.os.Process;
import android.os.StatFs;
import android.provider.MediaStore;
import android.system.ErrnoException;
import android.system.Os;

import android.system.OsConstants;
import com.android.internal.R;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * One primary volume: the calling app's data directory, which is also its external storage. There
 * is no storage service, so nothing is ever mounted, unmounted or reserved.
 */
public class StorageManager {
    // NOTE: See comments around #convert for more details.
    private static final String FAT_UUID_PREFIX = "fafafafa-fafa-5afa-8afa-fafa";

    /** @hide */
    public static final String UUID_PRIVATE_INTERNAL = null;

    /** @hide */
    public static final String UUID_PRIMARY_PHYSICAL = "primary_physical";

    /** @hide */
    public static final String UUID_SYSTEM = "system";

    /**
     * UUID representing the default internal storage of this device which
     * provides {@link Environment#getDataDirectory()}.
     * <p>
     * This value is constant across all devices and it will never change, and
     * thus it cannot be used to uniquely identify a particular physical device.
     *
     * @see #getUuidForPath(File)
     * @see ApplicationInfo#storageUuid
     */
    public static final UUID UUID_DEFAULT = UUID
            .fromString("41217664-9172-527a-b3d5-edabb50a7d69");

    /** @hide */
    public static final UUID UUID_PRIMARY_PHYSICAL_ = UUID
            .fromString("0f95a519-dae7-5abf-9519-fbd6209e05fd");

    /** @hide */
    public static final UUID UUID_SYSTEM_ = UUID
            .fromString("5d258386-e60d-59e3-826d-0089cdd42cc0");

    /**
     * Activity Action: Allows the user to manage their storage. This activity
     * provides the ability to free up space on the device by deleting data such
     * as apps.
     * <p>
     * If the sending application has a specific storage device or allocation
     * size in mind, they can optionally define {@link #EXTRA_UUID} or
     * {@link #EXTRA_REQUESTED_BYTES}, respectively.
     * <p>
     * This intent should be launched using
     * {@link Activity#startActivityForResult(Intent, int)} so that the user
     * knows which app is requesting the storage space. The returned result will
     * be {@link Activity#RESULT_OK} if the requested space was made available,
     * or {@link Activity#RESULT_CANCELED} otherwise.
     */
    public static final String ACTION_MANAGE_STORAGE = "android.os.storage.action.MANAGE_STORAGE";

    /**
     * Activity Action: Allows the user to free up space by clearing app external cache directories.
     * The intent doesn't automatically clear cache, but shows a dialog and lets the user decide.
     * <p>
     * This intent should be launched using
     * {@link Activity#startActivityForResult(Intent, int)} so that the user
     * knows which app is requesting to clear cache. The returned result will be:
     * {@link Activity#RESULT_OK} if the activity was launched and all cache was cleared,
     * {@link OsConstants#EIO} if an error occurred while clearing the cache or
     * {@link Activity#RESULT_CANCELED} otherwise.
     */
    public static final String ACTION_CLEAR_APP_CACHE = "android.os.storage.action.CLEAR_APP_CACHE";

    /**
     * Extra {@link UUID} used to indicate the storage volume where an
     * application is interested in allocating or managing disk space.
     *
     * @see #ACTION_MANAGE_STORAGE
     * @see #UUID_DEFAULT
     * @see #getUuidForPath(File)
     * @see Intent#putExtra(String, java.io.Serializable)
     */
    public static final String EXTRA_UUID = "android.os.storage.extra.UUID";

    /**
     * Extra used to indicate the total size (in bytes) that an application is
     * interested in allocating.
     * <p>
     * When defined, the management UI will help guide the user to free up
     * enough disk space to reach this requested value.
     *
     * @see #ACTION_MANAGE_STORAGE
     */
    public static final String EXTRA_REQUESTED_BYTES = "android.os.storage.extra.REQUESTED_BYTES";

    public StorageManager() {}

    private static File dataDir() {
        return Environment.getDataDirectory();
    }

    private static boolean contains(File dir, File file) {
        String dirPath = dir.getPath();
        return file.getPath().equals(dirPath) || file.getPath().startsWith(dirPath + File.separator);
    }

    private static StatFs statFs(UUID storageUuid) throws IOException {
        if (!UUID_DEFAULT.equals(storageUuid)) {
            throw new FileNotFoundException("No storage device with UUID " + storageUuid);
        }
        return new StatFs(dataDir().getPath());
    }

    public UUID getUuidForPath(File path) throws IOException {
        if (contains(dataDir().getCanonicalFile(), path.getCanonicalFile())) {
            return UUID_DEFAULT;
        }
        throw new FileNotFoundException("Failed to find a storage device for " + path);
    }

    public StorageVolume getStorageVolume(File file) {
        if (file == null) {
            return null;
        }
        StorageVolume primary = getPrimaryStorageVolume();
        try {
            return contains(primary.getPathFile().getCanonicalFile(), file.getCanonicalFile())
                    ? primary : null;
        } catch (IOException e) {
            return null;
        }
    }

    public StorageVolume getStorageVolume(Uri uri) {
        String volumeName = MediaStore.getVolumeName(uri);
        if (MediaStore.VOLUME_EXTERNAL.equals(volumeName)
                || MediaStore.VOLUME_EXTERNAL_PRIMARY.equals(volumeName)) {
            return getPrimaryStorageVolume();
        }
        throw new IllegalStateException("Unknown volume for " + uri);
    }

    public List<StorageVolume> getStorageVolumes() {
        return Collections.singletonList(getPrimaryStorageVolume());
    }

    public List<StorageVolume> getRecentStorageVolumes() {
        return getStorageVolumes();
    }

    public StorageVolume getPrimaryStorageVolume() {
        File dir = Environment.getExternalStorageDirectory();
        return new StorageVolume("primary", dir, dir,
                Resources.getSystem().getString(R.string.storage_internal), true,
                Environment.isExternalStorageRemovable(), Environment.isExternalStorageEmulated(),
                false, false, 0, Process.myUserHandle(), UUID_DEFAULT, null,
                Environment.getExternalStorageState());
    }

    /** @hide */
    public StorageVolume[] getVolumeList() {
        return new StorageVolume[] {getPrimaryStorageVolume()};
    }

    /** @hide */
    public String[] getVolumePaths() {
        return new String[] {getPrimaryStorageVolume().getPath()};
    }

    public static class StorageVolumeCallback {
        public void onStateChanged(StorageVolume volume) {}
    }

    /** The one volume never changes its state. */
    public void registerStorageVolumeCallback(Executor executor, StorageVolumeCallback callback) {}

    public void unregisterStorageVolumeCallback(StorageVolumeCallback callback) {}

    /** No service has set a quota: a tenth of the free space. */
    public long getCacheQuotaBytes(UUID storageUuid) throws IOException {
        return statFs(storageUuid).getAvailableBytes() / 10;
    }

    public long getCacheSizeBytes(UUID storageUuid) throws IOException {
        statFs(storageUuid);
        Context context = ATLLoadedApp.ofCurrentThreadOrThrow().getApplication();
        return size(context.getCacheDir()) + size(context.getCodeCacheDir());
    }

    private static long size(File file) {
        File[] children = file.listFiles();
        if (children == null) {
            return file.length();
        }
        long total = 0;
        for (File child : children) {
            total += size(child);
        }
        return total;
    }

    public long getAllocatableBytes(UUID storageUuid) throws IOException {
        return statFs(storageUuid).getAvailableBytes();
    }

    public void allocateBytes(UUID storageUuid, long bytes) throws IOException {
        long free = getAllocatableBytes(storageUuid);
        if (bytes > free) {
            throw new IOException("Failed to allocate " + bytes + " because only " + free
                    + " allocatable");
        }
    }

    public void allocateBytes(FileDescriptor fd, long bytes) throws IOException {
        try {
            try {
                Os.posix_fallocate(fd, 0, bytes);
            } catch (ErrnoException e) {
                if (e.errno != OsConstants.ENOSYS && e.errno != OsConstants.ENOTSUP) {
                    throw e;
                }
                if (Os.fstat(fd).st_size < bytes) {
                    Os.ftruncate(fd, bytes);
                }
            }
        } catch (ErrnoException e) {
            throw e.rethrowAsIOException();
        }
    }

    /** Nothing mounts an OBB; false is AOSP's answer for a mount that wasn't queued. */
    public boolean mountObb(String rawPath, String key, OnObbStateChangeListener listener) {
        return false;
    }

    public boolean unmountObb(String rawPath, boolean force, OnObbStateChangeListener listener) {
        return false;
    }

    public boolean isObbMounted(String rawPath) {
        return false;
    }

    public String getMountedObbPath(String rawPath) {
        return null;
    }

    public boolean isEncrypted(File file) {
        return false;
    }

    public boolean isCheckpointSupported() {
        return false;
    }

    public static UUID convert(String uuid) {
        // UUID_PRIVATE_INTERNAL is null, so this accepts nullable input
        if (Objects.equals(uuid, UUID_PRIVATE_INTERNAL)) {
            return UUID_DEFAULT;
        } else if (Objects.equals(uuid, UUID_PRIMARY_PHYSICAL)) {
            return UUID_PRIMARY_PHYSICAL_;
        } else if (Objects.equals(uuid, UUID_SYSTEM)) {
            return UUID_SYSTEM_;
        } else if (isFatVolumeIdentifier(uuid)) {
            // FAT volume identifiers are not UUIDs but we need to coerce them into
            // UUIDs in order to satisfy apis that take java.util.UUID arguments.
            //
            // We coerce a 32 bit fat volume identifier of the form XXXX-YYYY into
            // a UUID of form "fafafafa-fafa-5afa-8afa-fafaXXXXYYYY". This is an
            // RFC-422 UUID with Version 5, which is a namespaced UUID. The UUIDs we
            // coerce into are not true namespace UUIDs; although FAT storage volume
            // identifiers are unique names within a fixed namespace, this UUID is not
            // based on an SHA-1 hash of the name. We avoid the SHA-1 hash because
            // (a) we need this transform to be reversible (b) it's pointless to generate
            // a 128 bit hash from a 32 bit value.
            return UUID.fromString(FAT_UUID_PREFIX + uuid.replace("-", ""));
        } else {
            return UUID.fromString(uuid);
        }
    }

    public static String convert(UUID storageUuid) {
        if (UUID_DEFAULT.equals(storageUuid)) {
            return UUID_PRIVATE_INTERNAL;
        } else if (UUID_PRIMARY_PHYSICAL_.equals(storageUuid)) {
            return UUID_PRIMARY_PHYSICAL;
        } else if (UUID_SYSTEM_.equals(storageUuid)) {
            return UUID_SYSTEM;
        } else {
            String uuidString = storageUuid.toString();
            // This prefix match will exclude fsUuids from private volumes because
            // (a) linux fsUuids are generally Version 4 (random) UUIDs so the prefix
            // will contain 4xxx instead of 5xxx and (b) we've already matched against
            // known namespace (Version 5) UUIDs above.
            if (uuidString.startsWith(FAT_UUID_PREFIX)) {
                String fatStr = uuidString.substring(FAT_UUID_PREFIX.length())
                        .toUpperCase(Locale.US);
                return fatStr.substring(0, 4) + "-" + fatStr.substring(4);
            }

            return storageUuid.toString();
        }
    }

    /**
     * Returns true if {@code uuid} is a FAT volume identifier. FAT Volume identifiers
     * are 32 randomly generated bits that are represented in string form as AAAA-AAAA.
     */
    private static boolean isFatVolumeIdentifier(String uuid) {
        return uuid.length() == 9 && uuid.charAt(4) == '-';
    }
}
