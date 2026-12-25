/*
 * Portions Copyright (C) 2010 The Android Open Source Project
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
 * The API of core/java/android/app/DownloadManager.java at android-17.0.0_r2.
 */

package android.app;

import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/** A device without the download provider: nothing can be enqueued, so there never is a download. */
public class DownloadManager {
    public static final String COLUMN_ID = "_id";
    public static final String COLUMN_TITLE = "title";
    public static final String COLUMN_DESCRIPTION = "description";
    public static final String COLUMN_URI = "uri";
    public static final String COLUMN_MEDIA_TYPE = "media_type";
    public static final String COLUMN_TOTAL_SIZE_BYTES = "total_size";
    public static final String COLUMN_LOCAL_URI = "local_uri";
    @Deprecated
    public static final String COLUMN_LOCAL_FILENAME = "local_filename";
    public static final String COLUMN_STATUS = "status";
    public static final String COLUMN_REASON = "reason";
    public static final String COLUMN_BYTES_DOWNLOADED_SO_FAR = "bytes_so_far";
    public static final String COLUMN_LAST_MODIFIED_TIMESTAMP = "last_modified_timestamp";
    public static final String COLUMN_MEDIAPROVIDER_URI = "mediaprovider_uri";
    public static final String COLUMN_MEDIASTORE_URI = "mediastore_uri";
    public static final int STATUS_PENDING = 1 << 0;
    public static final int STATUS_RUNNING = 1 << 1;
    public static final int STATUS_PAUSED = 1 << 2;
    public static final int STATUS_SUCCESSFUL = 1 << 3;
    public static final int STATUS_FAILED = 1 << 4;
    public static final int ERROR_UNKNOWN = 1000;
    public static final int ERROR_FILE_ERROR = 1001;
    public static final int ERROR_UNHANDLED_HTTP_CODE = 1002;
    public static final int ERROR_HTTP_DATA_ERROR = 1004;
    public static final int ERROR_TOO_MANY_REDIRECTS = 1005;
    public static final int ERROR_INSUFFICIENT_SPACE = 1006;
    public static final int ERROR_DEVICE_NOT_FOUND = 1007;
    public static final int ERROR_CANNOT_RESUME = 1008;
    public static final int ERROR_FILE_ALREADY_EXISTS = 1009;
    public static final int PAUSED_WAITING_TO_RETRY = 1;
    public static final int PAUSED_WAITING_FOR_NETWORK = 2;
    public static final int PAUSED_QUEUED_FOR_WIFI = 3;
    public static final int PAUSED_UNKNOWN = 4;
    public static final String ACTION_DOWNLOAD_COMPLETE = "android.intent.action.DOWNLOAD_COMPLETE";
    public static final String ACTION_NOTIFICATION_CLICKED = "android.intent.action.DOWNLOAD_NOTIFICATION_CLICKED";
    public static final String ACTION_VIEW_DOWNLOADS = "android.intent.action.VIEW_DOWNLOADS";
    public static final String INTENT_EXTRAS_SORT_BY_SIZE = "android.app.DownloadManager.extra_sortBySize";
    public static final String EXTRA_DOWNLOAD_ID = "extra_download_id";
    public static final String EXTRA_NOTIFICATION_CLICK_DOWNLOAD_IDS = "extra_click_download_ids";
    public static final String ACTION_DOWNLOAD_COMPLETED = "android.intent.action.DOWNLOAD_COMPLETED";

    private static final String[] COLUMNS = {
        COLUMN_ID,
        "local_filename",
        COLUMN_MEDIAPROVIDER_URI,
        "destination",
        COLUMN_TITLE,
        COLUMN_DESCRIPTION,
        COLUMN_URI,
        COLUMN_STATUS,
        "hint",
        COLUMN_MEDIA_TYPE,
        COLUMN_TOTAL_SIZE_BYTES,
        COLUMN_LAST_MODIFIED_TIMESTAMP,
        COLUMN_BYTES_DOWNLOADED_SO_FAR,
        "allow_write",
        COLUMN_LOCAL_URI,
        COLUMN_REASON,
    };

    /** Its values go nowhere, but a bad one throws. */
    public static class Request {
        public static final int NETWORK_MOBILE = 1 << 0;
        public static final int NETWORK_WIFI = 1 << 1;
        public static final int VISIBILITY_VISIBLE = 0;
        public static final int VISIBILITY_VISIBLE_NOTIFY_COMPLETED = 1;
        public static final int VISIBILITY_HIDDEN = 2;
        public static final int VISIBILITY_VISIBLE_NOTIFY_ONLY_COMPLETION = 3;

        public Request(Uri uri) {
            if (uri == null) {
                throw new NullPointerException();
            }
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equals("http") && !scheme.equals("https"))) {
                throw new IllegalArgumentException("Can only download HTTP/HTTPS URIs: " + uri);
            }
        }

        public Request setDestinationUri(Uri uri) {
            return this;
        }

        public Request setDestinationInExternalFilesDir(Context context, String dirType, String subPath) {
            File file = context.getExternalFilesDir(dirType);
            if (file == null) {
                throw new IllegalStateException("Failed to get external storage files directory");
            }
            return setDestination(file, subPath);
        }

        public Request setDestinationInExternalPublicDir(String dirType, String subPath) {
            return setDestination(Environment.getExternalStoragePublicDirectory(dirType), subPath);
        }

        private Request setDestination(File base, String subPath) {
            if (subPath == null) {
                throw new NullPointerException("subPath cannot be null");
            }
            return setDestinationUri(Uri.withAppendedPath(Uri.fromFile(base), subPath));
        }

        public void allowScanningByMediaScanner() {
        }

        public Request addRequestHeader(String header, String value) {
            if (header == null) {
                throw new NullPointerException("header cannot be null");
            }
            if (header.contains(":")) {
                throw new IllegalArgumentException("header may not contain ':'");
            }
            return this;
        }

        public Request setTitle(CharSequence title) {
            return this;
        }

        public Request setDescription(CharSequence description) {
            return this;
        }

        public Request setMimeType(String mimeType) {
            return this;
        }

        @Deprecated
        public Request setShowRunningNotification(boolean show) {
            return this;
        }

        public Request setNotificationVisibility(int visibility) {
            return this;
        }

        public Request setAllowedNetworkTypes(int flags) {
            return this;
        }

        public Request setAllowedOverRoaming(boolean allowed) {
            return this;
        }

        public Request setAllowedOverMetered(boolean allow) {
            return this;
        }

        public Request setRequiresCharging(boolean requiresCharging) {
            return this;
        }

        public Request setRequiresDeviceIdle(boolean requiresDeviceIdle) {
            return this;
        }

        @Deprecated
        public Request setVisibleInDownloadsUi(boolean isVisible) {
            return this;
        }
    }

    /** Matches nothing, whatever the filter. */
    public static class Query {
        public Query setFilterById(long... ids) {
            return this;
        }

        public Query setFilterByStatus(int flags) {
            return this;
        }
    }

    private static IllegalArgumentException noProvider() {
        return new IllegalArgumentException("Unknown URL content://downloads/my_downloads");
    }

    /** Throws what Android throws when the download provider is disabled. */
    public long enqueue(Request request) {
        throw noProvider();
    }

    public long addCompletedDownload(String title, String description, boolean isMediaScannerScannable,
            String mimeType, String path, long length, boolean showNotification) {
        throw noProvider();
    }

    public int remove(long... ids) {
        if (ids == null || ids.length == 0) {
            throw new IllegalArgumentException("input param 'ids' can't be null");
        }
        return 0;
    }

    public Cursor query(Query query) {
        return new MatrixCursor(COLUMNS);
    }

    public ParcelFileDescriptor openDownloadedFile(long id) throws FileNotFoundException {
        throw new FileNotFoundException("no download " + id);
    }

    public Uri getUriForDownloadedFile(long id) {
        return null;
    }

    public String getMimeTypeForDownloadedFile(long id) {
        return null;
    }

    public static Long getMaxBytesOverMobile(Context context) {
        return null;
    }

    public static Long getRecommendedMaxBytesOverMobile(Context context) {
        return null;
    }
}
