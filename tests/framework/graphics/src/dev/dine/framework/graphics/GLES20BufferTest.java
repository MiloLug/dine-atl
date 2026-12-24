// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.opengl.GLES20;
import com.google.android.gles_jni.EGLImpl;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import junit.framework.TestCase;

// pixels through every kind of NIO buffer, each at a position of its own
public class GLES20BufferTest extends TestCase {
	private static final int EGL_CONTEXT_CLIENT_VERSION = 0x3098;
	private static final int EGL_OPENGL_ES2_BIT = 4;
	private static final int[] PIXELS = {0xff102030, 0xff405060};
	private static final int GUARD = 0x5a5a5a5a;

	private final EGL10 egl = new EGLImpl();
	private EGLDisplay display;
	private EGLContext context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		display = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);
		assertTrue(egl.eglInitialize(display, new int[2]));
		int[] attributes = {EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8,
		                    EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8, EGL10.EGL_NONE};
		EGLConfig[] configs = new EGLConfig[1];
		int[] count = new int[1];
		assertTrue(egl.eglChooseConfig(display, attributes, configs, 1, count));
		assertEquals(1, count[0]);
		context = egl.eglCreateContext(display, configs[0], EGL10.EGL_NO_CONTEXT,
		                               new int[] {EGL_CONTEXT_CLIENT_VERSION, 2, EGL10.EGL_NONE});
		// no surface: Wayland has no pbuffers, and the test draws into a framebuffer object
		assertTrue(egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, context));

		int[] name = new int[1];
		GLES20.glGenTextures(1, name, 0);
		GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, name[0]);
		int texture = name[0];
		GLES20.glGenFramebuffers(1, name, 0);
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, name[0]);
		upload(null);
		GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0);
		assertEquals(GLES20.GL_FRAMEBUFFER_COMPLETE, GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER));
	}

	@Override
	protected void tearDown() throws Exception {
		egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
		egl.eglDestroyContext(display, context);
		super.tearDown();
	}

	private static void upload(Buffer pixels) {
		GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 2, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
		assertEquals(GLES20.GL_NO_ERROR, GLES20.glGetError());
	}

	private static void read(Buffer pixels) {
		GLES20.glReadPixels(0, 0, 2, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
		assertEquals(GLES20.GL_NO_ERROR, GLES20.glGetError());
	}

	private static ByteBuffer direct(int bytes) {
		return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
	}

	/* What `from` holds at its position is uploaded, read back at the position of `to`, and nothing
	 * around it is written; a buffer is given as the ints it shows. */
	private static void check(Buffer from, IntBuffer fromInts, Buffer to, IntBuffer toInts) {
		int at = fromInts.position();
		fromInts.put(at, PIXELS[0]).put(at + 1, PIXELS[1]);
		int position = from.position();
		upload(from);
		assertEquals("the position stays", position, from.position());

		at = toInts.position();
		for (int i = 0; i < toInts.limit(); i++)
			toInts.put(i, GUARD);
		position = to.position();
		read(to);
		assertEquals("the position stays", position, to.position());
		for (int i = 0; i < toInts.limit(); i++)
			assertEquals("int " + i, i < at || i > at + 1 ? GUARD : PIXELS[i - at], toInts.get(i));
	}

	private static IntBuffer positioned(IntBuffer buffer, int position) {
		buffer.position(position);
		return buffer;
	}

	private static void checkInts(IntBuffer from, IntBuffer to) {
		check(from, from.duplicate(), to, to.duplicate());
	}

	private static ByteBuffer positioned(ByteBuffer buffer, int position) {
		buffer.position(position);
		return buffer;
	}

	public void testIntArrays() {
		checkInts(positioned(IntBuffer.allocate(5), 2), positioned(IntBuffer.allocate(6), 3));
	}

	// an array offset besides the position
	public void testSlices() {
		checkInts(positioned(positioned(IntBuffer.allocate(8), 2).slice(), 1),
		          positioned(positioned(IntBuffer.allocate(8), 1).slice(), 2));
	}

	public void testDirectBytes() {
		ByteBuffer from = direct(20), to = direct(24);
		check(positioned(from, 8), positioned(positioned(from.duplicate().order(from.order()), 0).asIntBuffer(), 2),
		      positioned(to, 12), positioned(positioned(to.duplicate().order(to.order()), 0).asIntBuffer(), 3));
	}

	// a view of a direct buffer that starts inside it
	public void testDirectViews() {
		checkInts(positioned(positioned(direct(24), 4).asIntBuffer(), 1), positioned(positioned(direct(28), 8).asIntBuffer(), 2));
	}
}
