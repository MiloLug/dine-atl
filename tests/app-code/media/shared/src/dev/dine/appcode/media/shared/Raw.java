// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.shared;

import android.content.Context;
import android.content.res.AssetFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;

/* The calling suite's res/raw files, by name. */
public final class Raw {
	private Raw() {}

	private static int id(Context context, String name) {
		int id = context.getResources().getIdentifier(name, "raw", context.getPackageName());
		if (id == 0)
			throw new IllegalArgumentException("no res/raw/" + name);
		return id;
	}

	public static AssetFileDescriptor fd(Context context, String name) {
		return context.getResources().openRawResourceFd(id(context, name));
	}

	public static byte[] bytes(Context context, String name) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (InputStream in = context.getResources().openRawResource(id(context, name))) {
			byte[] part = new byte[8192];
			for (int n; (n = in.read(part)) > 0;)
				out.write(part, 0, n);
		}
		return out.toByteArray();
	}

	public static File file(Context context, String name, byte[] bytes) throws IOException {
		File file = new File(context.getCacheDir(), name);
		Files.write(file.toPath(), bytes);
		return file;
	}
}
