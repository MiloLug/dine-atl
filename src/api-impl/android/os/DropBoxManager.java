/*
 * Copyright (C) 2009 The Android Open Source Project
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
 * From core/java/android/os/DropBoxManager.java at android-17.0.0_r2, modified: the public API; no drop box service.
 */

package android.os;

import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Enqueues chunks of data (from various sources -- application crashes, kernel
 * log records, etc.).  The queue is size bounded and will drop old data if the
 * enqueued data exceeds the maximum size.  You can think of this as a
 * persistent, system-wide, blob-oriented "logcat".
 *
 * <p>DropBoxManager entries are not sent anywhere directly, but other system
 * services and debugging tools may scan and upload entries for processing.
 */
public class DropBoxManager {

    /** Flag value: Entry's content was deleted to save space. */
    public static final int IS_EMPTY = 1;

    /** Flag value: Content is human-readable UTF-8 text (can be combined with IS_GZIPPED). */
    public static final int IS_TEXT = 2;

    /** Flag value: Content can be decompressed with java.util.zip.GZIPOutputStream. */
    public static final int IS_GZIPPED = 4;

    /**
     * Extra for {@link android.os.DropBoxManager#ACTION_DROPBOX_ENTRY_ADDED}:
     * string containing the dropbox tag.
     */
    public static final String EXTRA_TAG = "tag";

    /**
     * Extra for {@link android.os.DropBoxManager#ACTION_DROPBOX_ENTRY_ADDED}:
     * long integer value containing time (in milliseconds since January 1, 1970 00:00:00 UTC)
     * when the entry was created.
     */
    public static final String EXTRA_TIME = "time";

    /**
     * Extra for {@link android.os.DropBoxManager#ACTION_DROPBOX_ENTRY_ADDED}:
     * integer value containing number of broadcasts dropped due to rate limiting on
     * this {@link android.os.DropBoxManager#EXTRA_TAG}
     */
    public static final String EXTRA_DROPPED_COUNT = "android.os.extra.DROPPED_COUNT";

    /** @hide */
    public DropBoxManager() {}

    /** There is no drop box: no tag is enabled, and what is added goes nowhere, as for a tag that is off. */
    public boolean isTagEnabled(String tag) {
        return false;
    }

    public void addText(String tag, String data) {}

    public void addData(String tag, byte[] data, int flags) {
        Objects.requireNonNull(data, "data == null");
    }

    public void addFile(String tag, File file, int flags) throws IOException {
        Objects.requireNonNull(file, "file == null");
    }

    /** An entry: none is ever returned. */
    public static class Entry implements Closeable {
        private final String mTag;
        private final long mTimeMillis;
        private final String mText;

        public Entry(String tag, long millis) {
            this(tag, millis, null);
        }

        public Entry(String tag, long millis, String text) {
            mTag = Objects.requireNonNull(tag, "tag == null");
            mTimeMillis = millis;
            mText = text;
        }

        public String getTag() {
            return mTag;
        }

        public long getTimeMillis() {
            return mTimeMillis;
        }

        public int getFlags() {
            return mText != null ? IS_TEXT : IS_EMPTY;
        }

        public String getText(int maxBytes) {
            return mText == null ? null : mText.substring(0, Math.min(maxBytes, mText.length()));
        }

        public InputStream getInputStream() throws IOException {
            return mText == null ? null : new ByteArrayInputStream(mText.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public void close() {}
    }

    public Entry getNextEntry(String tag, long msec) {
        return null;
    }
}
