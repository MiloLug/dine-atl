// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.opengl.EGL14;
import android.opengl.GLES10;
import android.opengl.GLES20;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLSurface;
import javax.microedition.khronos.opengles.GL10;
import javax.microedition.khronos.opengles.GL11;
import junit.framework.TestCase;

/** Pixels drawn through each GL binding into a pbuffer. */
public class GLTest extends TestCase {
	private static final int SIZE = 8;
	private static final int RED = 0xff0000ff; // as glReadPixels' bytes in a little-endian int
	private static final int GREEN = 0xff00ff00;
	private static final int BLUE = 0xffff0000;
	// the left half
	private static final float[] QUAD = {-1, -1, 0, -1, -1, 1, 0, 1};
	private static final short[] INDICES = {0, 1, 2, 2, 1, 3};

	private EGL10 egl;
	private EGLDisplay display;
	private EGLConfig config;
	private EGLContext context;
	private EGLSurface surface;

	public void testClassesInitialize() throws Exception {
		for (String name : new String[] {"android.opengl.EGL14", "android.opengl.GLES10", "com.google.android.gles_jni.EGLImpl",
		                                 "com.google.android.gles_jni.GLImpl"})
			Class.forName(name);
	}

	public void testEgl10AndEgl14ShareWhatIsCurrent() {
		makeCurrent(2);
		assertEquals(egl.eglGetCurrentContext(), context);
		assertTrue(egl.eglGetCurrentContext() != EGL10.EGL_NO_CONTEXT);

		android.opengl.EGLDisplay display14 = EGL14.eglGetCurrentDisplay();
		android.opengl.EGLContext context14 = EGL14.eglGetCurrentContext();
		android.opengl.EGLSurface surface14 = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW);
		assertTrue(context14 != EGL14.EGL_NO_CONTEXT);
		int[] value = new int[2];
		assertTrue(EGL14.eglQuerySurface(display14, surface14, EGL14.EGL_WIDTH, value, 1));
		assertEquals(SIZE, value[1]);

		assertTrue(EGL14.eglMakeCurrent(display14, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT));
		assertSame(EGL10.EGL_NO_CONTEXT, egl.eglGetCurrentContext());
		assertSame(EGL14.EGL_NO_CONTEXT, EGL14.eglGetCurrentContext());
		assertTrue(EGL14.eglMakeCurrent(display14, surface14, surface14, context14));
		assertEquals(context, egl.eglGetCurrentContext());
	}

	public void testFailedCreationGivesNoContext() {
		makeCurrent(2);
		int[] version9 = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 9, EGL10.EGL_NONE};
		assertSame(EGL10.EGL_NO_CONTEXT, egl.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, version9));
		assertTrue(egl.eglGetError() != EGL10.EGL_SUCCESS);
		assertEquals(EGL10.EGL_SUCCESS, egl.eglGetError());
	}

	public void testGLES20Draws() {
		makeCurrent(2);
		int program = GLES20.glCreateProgram();
		GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER,
		                                      "attribute vec2 position; uniform mat4 matrix; void main() { gl_Position = matrix * vec4(position, 0.0, 1.0); }"));
		GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER,
		                                      "precision mediump float; uniform vec4 color; void main() { gl_FragColor = color; }"));
		GLES20.glLinkProgram(program);
		int[] status = new int[1];
		GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0);
		assertEquals(GLES20.glGetProgramInfoLog(program), GLES20.GL_TRUE, status[0]);
		GLES20.glUseProgram(program);

		GLES20.glUniform4fv(GLES20.glGetUniformLocation(program, "color"), 1, new float[] {9, 1, 0, 0, 1}, 1);
		float[] mirror = {-1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
		GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "matrix"), 1, false, FloatBuffer.wrap(mirror));
		int position = GLES20.glGetAttribLocation(program, "position");
		GLES20.glEnableVertexAttribArray(position);
		GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, floats(QUAD));
		GLES20.glClearColor(0, 0, 1, 1);
		GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
		GLES20.glDrawElements(GLES20.GL_TRIANGLES, INDICES.length, GLES20.GL_UNSIGNED_SHORT, ShortBuffer.wrap(INDICES));
		assertEquals(GLES20.GL_NO_ERROR, GLES20.glGetError());
		assertEquals(BLUE, pixel(1, 4));
		assertEquals(RED, pixel(6, 4));
	}

	public void testGLES10Draws() {
		makeCurrent(1);
		GLES10.glClearColorx(0, 0, 0x10000, 0x10000);
		GLES10.glClear(GLES10.GL_COLOR_BUFFER_BIT);
		GLES10.glMatrixMode(GLES10.GL_MODELVIEW);
		GLES10.glLoadMatrixf(new float[] {-1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1}, 0);
		GLES10.glColor4f(1, 0, 0, 1);
		GLES10.glEnableClientState(GLES10.GL_VERTEX_ARRAY);
		GLES10.glVertexPointer(2, GLES10.GL_FLOAT, 0, floats(QUAD));
		GLES10.glDrawArrays(GLES10.GL_TRIANGLE_STRIP, 0, 4);
		assertEquals(GLES10.GL_NO_ERROR, GLES10.glGetError());
		assertEquals(BLUE, pixel(1, 4));
		assertEquals(RED, pixel(6, 4));
	}

	public void testGL10Draws() {
		makeCurrent(1);
		GL10 gl = (GL10)context.getGL();
		gl.glClearColor(0, 0, 1, 1);
		gl.glClear(GL10.GL_COLOR_BUFFER_BIT);
		gl.glEnableClientState(GL10.GL_VERTEX_ARRAY);
		gl.glEnableClientState(GL10.GL_COLOR_ARRAY);
		gl.glVertexPointer(2, GL10.GL_FLOAT, 0, floats(QUAD));
		gl.glColorPointer(4, GL10.GL_FLOAT, 0, floats(new float[] {0, 1, 0, 1, 0, 1, 0, 1, 0, 1, 0, 1, 0, 1, 0, 1}));
		gl.glDrawElements(GL10.GL_TRIANGLES, INDICES.length, GL10.GL_UNSIGNED_SHORT, ShortBuffer.wrap(INDICES));
		assertEquals(GL10.GL_NO_ERROR, gl.glGetError());
		assertEquals(GREEN, pixel(1, 4));
		assertEquals(BLUE, pixel(6, 4));

		int[] buffers = new int[3];
		((GL11)gl).glGenBuffers(2, buffers, 1);
		assertTrue(buffers[0] == 0 && buffers[1] != 0 && buffers[2] != 0);
	}

	public void testShortArraysAreRefused() {
		makeCurrent(2);
		try {
			GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, new int[4], 1);
			fail("room for 3 of 4 values");
		} catch (IllegalArgumentException expected) {
		}
		try {
			GLES20.glUniform4fv(0, 1, new float[4], -1);
			fail("negative offset");
		} catch (IllegalArgumentException expected) {
		}
		try {
			GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, IntBuffer.allocate(3));
			fail("room for 3 of 4 values");
		} catch (IllegalArgumentException expected) {
		}
	}

	@Override
	protected void tearDown() throws Exception {
		if (context != null)
			release();
		super.tearDown();
	}

	private void makeCurrent(int version) {
		egl = (EGL10)EGLContext.getEGL();
		display = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);
		assertTrue(egl.eglInitialize(display, new int[2]));
		int[] attributes = {EGL10.EGL_RENDERABLE_TYPE, version == 1 ? EGL14.EGL_OPENGL_ES_BIT : EGL14.EGL_OPENGL_ES2_BIT, EGL10.EGL_SURFACE_TYPE,
		                    EGL10.EGL_PBUFFER_BIT, EGL10.EGL_RED_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8, EGL10.EGL_NONE};
		EGLConfig[] configs = new EGLConfig[1];
		int[] count = new int[1];
		assertTrue(egl.eglChooseConfig(display, attributes, configs, 1, count));
		assertEquals(1, count[0]);
		config = configs[0];
		context = egl.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, version, EGL10.EGL_NONE});
		assertTrue(context != EGL10.EGL_NO_CONTEXT);
		surface = egl.eglCreatePbufferSurface(display, config, new int[] {EGL10.EGL_WIDTH, SIZE, EGL10.EGL_HEIGHT, SIZE, EGL10.EGL_NONE});
		assertTrue(egl.eglMakeCurrent(display, surface, surface, context));
	}

	private void release() {
		egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
		egl.eglDestroySurface(display, surface);
		egl.eglDestroyContext(display, context);
	}

	private static int shader(int type, String source) {
		int shader = GLES20.glCreateShader(type);
		GLES20.glShaderSource(shader, source);
		GLES20.glCompileShader(shader);
		int[] status = new int[1];
		GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
		assertEquals(GLES20.glGetShaderInfoLog(shader), GLES20.GL_TRUE, status[0]);
		return shader;
	}

	private static FloatBuffer floats(float[] values) {
		FloatBuffer buffer = ByteBuffer.allocateDirect(values.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
		buffer.put(values).position(0);
		return buffer;
	}

	private static int pixel(int x, int y) {
		ByteBuffer pixels = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN);
		GLES20.glReadPixels(x, y, 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
		return pixels.getInt(0);
	}
}
