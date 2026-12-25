// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;

public class FileDescriptorTest extends android.test.InstrumentationTestCase {
	private Context context;
	private File file;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		file = new File(context.getFilesDir(), "document.txt");
		try (OutputStream out = new FileOutputStream(file)) {
			out.write("a longer text".getBytes("UTF-8"));
		}
	}

	private String text() throws Exception {
		return new String(Files.readAllBytes(file.toPath()), "UTF-8");
	}

	public void testAShorterTextLeavesNoOldTail() throws Exception {
		try (OutputStream out = context.getContentResolver().openOutputStream(Uri.fromFile(file))) {
			out.write("short".getBytes("UTF-8"));
		}
		assertEquals("short", text());
	}

	public void testReadWriteKeepsTheRest() throws Exception {
		ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode("rw"));
		try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(fd)) {
			out.write("b".getBytes("UTF-8"));
		}
		assertEquals("b longer text", text());
	}
}
