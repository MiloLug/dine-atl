// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.atl.ATLTestHooks;
import android.os.Process;
import java.lang.reflect.InvocationTargetException;
import junit.framework.TestCase;

// what a failure's report says of an uncaught exception
public class FailureTest extends TestCase {
	private static final String EXCEPTION = "A01", OUT_OF_MEMORY = "A02", NO_NATIVE_CODE = "A09";

	private static String code(Throwable exception) {
		return ATLTestHooks.describeFailure(exception)[0];
	}

	public void testAnException() {
		Exception cause = new IllegalStateException("é\n\uD83D\uDE00");
		String[] failure = ATLTestHooks.describeFailure(new RuntimeException("outer", cause));
		assertEquals(EXCEPTION, failure[0]);
		assertEquals("java.lang.RuntimeException: outer", failure[1]);
		assertTrue(failure[2], failure[2].startsWith("java.lang.RuntimeException: outer\n\tat dev.dine.framework.basics.FailureTest.testAnException("));
		assertTrue(failure[2], failure[2].contains("\nCaused by: java.lang.IllegalStateException: é\n\uD83D\uDE00\n"));
	}

	public void testOutOfMemoryAmongTheCauses() {
		OutOfMemoryError error = new OutOfMemoryError("full");
		assertEquals(OUT_OF_MEMORY, code(error));
		assertEquals(OUT_OF_MEMORY, code(new RuntimeException(new IllegalStateException(error))));
		assertEquals(OUT_OF_MEMORY, code(new InvocationTargetException(error)));
		assertEquals(OUT_OF_MEMORY, code(new ExceptionInInitializerError(error)));
		Exception suppressing = new Exception();
		suppressing.addSuppressed(error);
		assertEquals(EXCEPTION, code(suppressing));
	}

	public void testCausesInACircle() {
		for (int length = 2; length <= 5; length++) {
			Exception first = new Exception("first"), last = first;
			for (int i = 1; i < length; i++)
				last = new Exception("next", last);
			assertEquals(EXCEPTION, code(new Exception(last)));
			first.initCause(last);
			assertEquals(EXCEPTION, code(last));
			String trace = ATLTestHooks.describeFailure(last)[2];
			assertTrue(trace, trace.contains("\nCaused by: java.lang.Exception: "));
			assertEquals(EXCEPTION, code(new Exception(new Exception(last))));
		}
	}

	private static class Endless extends RuntimeException {
		@Override
		public Throwable getCause() {
			return new Endless();
		}
	}

	public void testCausesWithoutAnEnd() {
		String[] failure = ATLTestHooks.describeFailure(new Endless());
		assertEquals(EXCEPTION, failure[0]);
		assertEquals(Endless.class.getName(), failure[1]);
		assertTrue(failure[2], failure[2].startsWith(Endless.class.getName() + " (it has too many causes)\n\tat "));
		assertTrue(failure[2], failure[2].contains("\n\tat dev.dine.framework.basics.FailureTest.testCausesWithoutAnEnd("));
	}

	private static class LoadsAMissingLibrary {
		static {
			System.loadLibrary("dine_isnt_there");
		}
		static void use() {}
	}

	public void testALibraryThatIsntThere() {
		for (int i = 0; i < 2; i++) { // the class fails first, then its uses do
			try {
				LoadsAMissingLibrary.use();
				fail();
			} catch (LinkageError e) {
				assertEquals(e.toString(), NO_NATIVE_CODE, code(e));
			}
		}
		try {
			System.load("/proc/self/status"); // a file that is no library
			fail();
		} catch (UnsatisfiedLinkError e) {
			assertEquals(e.toString(), NO_NATIVE_CODE, code(e));
		}
	}

	private static native void missing();

	public void testANativeMethodWithoutCode() {
		try {
			missing();
			fail();
		} catch (UnsatisfiedLinkError e) {
			assertEquals(e.toString(), NO_NATIVE_CODE, code(e));
		}
		try {
			Process.sendSignal(Process.myPid(), 0);
			fail("ATL has its C: take another native method without any");
		} catch (UnsatisfiedLinkError e) {
			assertEquals(e.toString(), EXCEPTION, code(e));
		}
		UnsatisfiedLinkError error = new UnsatisfiedLinkError();
		StackTraceElement window = new StackTraceElement("android.view.Window", "take_input_queue", null, -2);
		error.setStackTrace(new StackTraceElement[] {window, new StackTraceElement("android.app.NativeActivity", "onCreate", null, 1)});
		assertEquals(NO_NATIVE_CODE, code(error));
		error.setStackTrace(new StackTraceElement[0]);
		assertEquals(NO_NATIVE_CODE, code(error));
	}

	private static class Unprintable extends RuntimeException {
		@Override
		public String getMessage() {
			throw new IllegalStateException("no message");
		}
	}

	private static class Unreadable extends Unprintable {
		@Override
		public Throwable getCause() {
			throw new IllegalStateException("no cause");
		}
		@Override
		public StackTraceElement[] getStackTrace() {
			throw new IllegalStateException("no trace");
		}
	}

	public void testExceptionsWhoseOwnCodeThrows() {
		String[] failure = ATLTestHooks.describeFailure(new Unprintable());
		assertEquals(EXCEPTION, failure[0]);
		assertEquals(Unprintable.class.getName(), failure[1]);
		assertTrue(failure[2], failure[2].contains("(its text failed with java.lang.IllegalStateException)\n\tat dev.dine.framework.basics.FailureTest.testExc"));
		failure = ATLTestHooks.describeFailure(new Unreadable());
		assertEquals(EXCEPTION, failure[0]);
		assertEquals(Unreadable.class.getName(), failure[1]);
		assertTrue(failure[2], failure[2].endsWith("\nits stack trace failed with java.lang.IllegalStateException\n"));
	}
}
