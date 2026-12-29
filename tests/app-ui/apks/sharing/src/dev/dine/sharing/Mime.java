// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/* The mime section: files the app wrote, granted to it through the test hook as the host's picker
 * grants them, on the machine's shell, whose type registry answers their types (MimeTypeMap where
 * it has none). Each file logs its URI's authority and name, getType, then query's display name,
 * type and size. */
class Mime extends Section {
	// a PNG's signature and IHDR chunk; the rest of the image isn't needed for its type
	private static final byte[] PNG = {(byte)0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R',
	                                   0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0, 0x1f, 0x15, (byte)0xc4, (byte)0x89};
	// NULs make it binary to a content sniffer, which then knows no type for it
	private static final byte[] BINARY = {0, 1, 2, 0, (byte)0xfe, (byte)0xff, 0, 3};

	Mime(Activity activity, Handler handler, Runnable next) {
		super("mime", activity, handler, next);
	}

	private File write(String name, byte[] bytes) {
		File file = new File(activity.getFilesDir(), name);
		try (OutputStream out = new FileOutputStream(file)) {
			out.write(bytes);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		return file;
	}

	private void file(String name, byte[] bytes) {
		File file = write(name, bytes);
		Uri uri = ATLTestHooks.grantPicked(activity, file.getPath(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
		String line = name + " " + uri.getAuthority() + " " + uri.getLastPathSegment() + " " + activity.getContentResolver().getType(uri);
		try (Cursor cursor = activity.getContentResolver().query(uri, null, null, null, null)) {
			cursor.moveToFirst();
			line += " " + cursor.getString(cursor.getColumnIndex("_display_name")) + " " + cursor.getString(cursor.getColumnIndex("mime_type")) + " " +
			        cursor.getLong(cursor.getColumnIndex("_size"));
		}
		log(line);
		advance();
	}

	@Override
	void run() {
		steps.add(() -> file("a.png", PNG));
		steps.add(() -> file("b.txt", "dine text\n".getBytes()));
		steps.add(() -> file("c.zzz", BINARY));
		// MimeTypeMap knows .cdy, desktop Linux's registry doesn't: which of them answered
		steps.add(() -> file("d.cdy", BINARY));
		advance();
	}
}
