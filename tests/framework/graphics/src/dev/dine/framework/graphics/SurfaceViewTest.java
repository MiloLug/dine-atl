// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.opengl.EGL14;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.os.SystemClock;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import java.nio.ByteBuffer;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** The surface's life as the holder's callbacks and a GLSurfaceView see it. */
public class SurfaceViewTest extends android.test.InstrumentationTestCase {
	private static final int WAIT_S = 20;

	private final LinkedBlockingQueue<String> log = new LinkedBlockingQueue<>();
	private SurfaceActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Intent intent = new Intent(getInstrumentation().getTargetContext(), SurfaceActivity.class);
		activity = (SurfaceActivity)getInstrumentation().startActivitySync(intent);
	}

	@Override
	protected void tearDown() throws Exception {
		activity.finish();
		super.tearDown();
	}

	private void expect(String... lines) throws InterruptedException {
		for (String line : lines)
			assertEquals(line, log.poll(WAIT_S, TimeUnit.SECONDS));
	}

	private class Callback implements SurfaceHolder.Callback2 {
		@Override
		public void surfaceCreated(SurfaceHolder holder) {
			log.add("created " + holder.isCreating());
		}

		@Override
		public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
			log.add("changed " + format + " " + width + "x" + height);
		}

		@Override
		public void surfaceRedrawNeeded(SurfaceHolder holder) {
			log.add("redraw " + holder.getSurfaceFrame().width());
		}

		@Override
		public void surfaceDestroyed(SurfaceHolder holder) {
			log.add("destroyed");
		}
	}

	private SurfaceView show(final int width, final int height) throws Throwable {
		final SurfaceView[] view = new SurfaceView[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view[0] = new SurfaceView(activity);
				view[0].getHolder().addCallback(new Callback());
				activity.root.addView(view[0], new FrameLayout.LayoutParams(width, height));
			}
		});
		return view[0];
	}

	public void testFormats() throws Throwable {
		final SurfaceHolder holder = show(120, 80).getHolder();
		expect("created true", "changed 4 120x80", "redraw 120"); // RGB_565
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				holder.setFormat(PixelFormat.OPAQUE); // means RGB_565 here
				holder.setFormat(PixelFormat.TRANSLUCENT);
			}
		});
		expect("destroyed", "created true", "changed -3 120x80", "redraw 120");
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				holder.setFormat(PixelFormat.TRANSLUCENT);
				holder.setFormat(PixelFormat.RGBA_8888);
			}
		});
		expect("destroyed", "created true", "changed 1 120x80", "redraw 120");
	}

	public void testFormatBeforeTheWindow() throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				SurfaceView view = new SurfaceView(activity);
				view.getHolder().addCallback(new Callback());
				view.getHolder().setFormat(PixelFormat.TRANSLUCENT);
				activity.root.addView(view, new FrameLayout.LayoutParams(40, 30));
			}
		});
		expect("created true", "changed -3 40x30", "redraw 40");
	}

	public void testVisibilityAndSize() throws Throwable {
		final SurfaceView view = show(120, 80);
		expect("created true", "changed 4 120x80", "redraw 120");
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view.setLayoutParams(new FrameLayout.LayoutParams(60, 90));
			}
		});
		expect("changed 4 60x90", "redraw 60");
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view.setVisibility(View.INVISIBLE);
				log.add("invisible");
				view.setVisibility(View.VISIBLE);
			}
		});
		expect("destroyed", "invisible", "created true", "changed 4 60x90", "redraw 60");
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view.getHolder().setFixedSize(30, 20);
				activity.root.removeView(view);
				log.add("removed");
			}
		});
		expect("destroyed", "removed");
	}

	public void testCanvas() throws Throwable {
		SurfaceHolder holder = show(120, 80).getHolder();
		expect("created true", "changed 4 120x80", "redraw 120");
		for (int i = 0; i < 3; i++) {
			Canvas canvas = holder.lockCanvas();
			assertEquals(120, canvas.getWidth());
			assertEquals(80, canvas.getHeight());
			canvas.save(); // left open, as an app may
			canvas.drawColor(Color.RED);
			holder.unlockCanvasAndPost(canvas);
		}
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.root.removeAllViews();
			}
		});
		assertNull(holder.lockCanvas());
	}

	// an app's game loop, which only the canvas paces
	private static final class Loop extends Thread {
		private final SurfaceHolder holder;
		final AtomicInteger frames = new AtomicInteger();
		volatile boolean running = true;
		volatile boolean posting;

		Loop(SurfaceHolder holder) {
			this.holder = holder;
		}

		@Override
		public void run() {
			while (running) {
				Canvas canvas = holder.lockCanvas();
				if (canvas == null)
					continue;
				canvas.drawColor(Color.GREEN);
				posting = true;
				holder.unlockCanvasAndPost(canvas);
				posting = false;
				frames.incrementAndGet();
			}
		}
	}

	public void testCanvasPacesALoop() throws Throwable {
		Loop loop = new Loop(show(120, 80).getHolder());
		expect("created true", "changed 4 120x80", "redraw 120");
		loop.start();
		// a machine under load gets more chances; the bound of an undrawn picture alone gives 20 at most
		long frames = 0;
		for (int i = 0; i < 6 && frames < 25; i++) {
			Thread.sleep(200);
			int before = loop.frames.get();
			long start = SystemClock.uptimeMillis();
			Thread.sleep(1000);
			frames = (loop.frames.get() - before) * 1000L / (SystemClock.uptimeMillis() - start);
			assertTrue("fps " + frames, frames <= 150);
		}
		loop.running = false;
		loop.join();
		assertTrue("fps " + frames, frames >= 25);
	}

	// The least of several: a loop that runs on before `running` changes is throttled in lockCanvas.
	public void testCanvasLoopEndsWithTheSurface() throws Throwable {
		final SurfaceView view = show(120, 80);
		expect("created true", "changed 4 120x80", "redraw 120");
		final long[] least = {Long.MAX_VALUE};
		final boolean[] waits = new boolean[1];
		for (int i = 0; i < 12; i++) {
			final Loop loop = new Loop(view.getHolder());
			final SurfaceHolder.Callback join = new Callback() {
				@Override
				public void surfaceDestroyed(SurfaceHolder holder) {
					long start = SystemClock.uptimeMillis();
					loop.running = false;
					try {
						loop.join();
					} catch (InterruptedException e) {
						throw new AssertionError(e);
					}
					if (waits[0])
						least[0] = Math.min(least[0], SystemClock.uptimeMillis() - start);
				}
			};
			runTestOnUiThread(new Runnable() {
				@Override
				public void run() {
					view.getHolder().addCallback(join);
					loop.start();
					SystemClock.sleep(40); // nothing is drawn meanwhile, so the loop waits
					waits[0] = loop.posting;
					view.setVisibility(View.INVISIBLE);
					view.getHolder().removeCallback(join);
					view.setVisibility(View.VISIBLE);
				}
			});
		}
		assertTrue("join took " + least[0] + " ms", least[0] < 25);
	}

	// logs each size's first frame
	private final class Renderer implements GLSurfaceView.Renderer {
		private int width, height;
		private boolean logged;

		@Override
		public void onSurfaceCreated(GL10 gl, EGLConfig config) {}

		@Override
		public void onSurfaceChanged(GL10 gl, int width, int height) {
			this.width = width;
			this.height = height;
			logged = false;
		}

		@Override
		public void onDrawFrame(GL10 gl) {
			if (logged)
				return;
			logged = true;
			int[] size = new int[2];
			EGL14.eglQuerySurface(EGL14.eglGetCurrentDisplay(), EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW), EGL14.EGL_WIDTH, size, 0);
			EGL14.eglQuerySurface(EGL14.eglGetCurrentDisplay(), EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW), EGL14.EGL_HEIGHT, size, 1);
			GLES20.glClearColor(0, 0, 1, 1);
			GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
			ByteBuffer pixel = ByteBuffer.allocateDirect(4);
			GLES20.glReadPixels(width - 1, height - 1, 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixel);
			Bitmap bitmap = Bitmap.createBitmap(new int[] {Color.RED}, 1, 1, Bitmap.Config.ARGB_8888);
			int generation = bitmap.getGenerationId();
			GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
			boolean uploaded = GLES20.glGetError() == GLES20.GL_NO_ERROR && bitmap.getGenerationId() == generation;
			log.add("frame " + width + "x" + height + " surface " + size[0] + "x" + size[1] + " blue " + (pixel.get(2) & 0xff) + " uploaded " + uploaded);
		}
	}

	// its main thread waits for the GL thread, which makes a surface of the new size meanwhile
	public void testGLSurfaceViewFollowsItsSize() throws Throwable {
		final GLSurfaceView[] view = new GLSurfaceView[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view[0] = new GLSurfaceView(activity);
				view[0].setEGLContextClientVersion(2);
				view[0].setRenderer(new Renderer());
				activity.root.addView(view[0], new FrameLayout.LayoutParams(120, 80));
			}
		});
		expect("frame 120x80 surface 120x80 blue 255 uploaded true");
		for (final int[] size : new int[][] {{200, 100}, {90, 160}}) {
			runTestOnUiThread(new Runnable() {
				@Override
				public void run() {
					view[0].setLayoutParams(new FrameLayout.LayoutParams(size[0], size[1]));
				}
			});
			String wanted = size[0] + "x" + size[1];
			expect("frame " + wanted + " surface " + wanted + " blue 255 uploaded true");
		}
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view[0].onPause();
				view[0].onResume();
			}
		});
		expect("frame 90x160 surface 90x160 blue 255 uploaded true");
	}
}
