// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.os.MemoryFile;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

public class MemoryFileTest extends android.test.InstrumentationTestCase {
	private static final byte[] DATA = {1, 2, 3, 4, 5, 6, 7, 8};

	public void testReadsWhatWasWritten() throws IOException {
		MemoryFile file = new MemoryFile("dine test", 100);
		try {
			assertEquals(100, file.length());
			file.writeBytes(DATA, 2, 50, 4);
			byte[] read = new byte[6];
			assertEquals(4, file.readBytes(read, 50, 1, 4));
			assertEquals("[0, 3, 4, 5, 6, 0]", Arrays.toString(read));
		} finally {
			file.close();
		}
	}

	public void testStreams() throws IOException {
		MemoryFile file = new MemoryFile(null, DATA.length);
		try {
			file.getOutputStream().write(DATA);
			InputStream in = file.getInputStream();
			assertEquals(DATA.length, in.available());
			byte[] read = new byte[DATA.length];
			assertEquals(DATA.length, in.read(read));
			assertTrue(Arrays.toString(read), Arrays.equals(DATA, read));
			assertEquals(-1, in.read());
		} finally {
			file.close();
		}
	}

	public void testSizeOfItsDescriptor() throws IOException {
		MemoryFile file = new MemoryFile("size", 12345);
		try {
			assertEquals(12345, MemoryFile.getSize(file.getFileDescriptor()));
		} finally {
			file.close();
		}
	}

	public void testRangesOutsideAreRefused() throws IOException {
		MemoryFile file = new MemoryFile("range", 8);
		try {
			file.writeBytes(DATA, 0, 4, 5);
			fail("wrote past the end");
		} catch (IndexOutOfBoundsException expected) {
		} finally {
			file.close();
		}
	}

	public void testAClosedFileThrows() throws IOException {
		MemoryFile file = new MemoryFile("closed", 8);
		file.close();
		try {
			file.readBytes(new byte[8], 0, 0, 8);
			fail("read a closed file");
		} catch (IOException expected) {
		}
	}
}
