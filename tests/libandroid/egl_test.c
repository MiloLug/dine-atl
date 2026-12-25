/* SPDX-License-Identifier: MIT */
/* EGL for apps (src/libandroid/egl.c) on a real display: what a GL thread draws and swaps is what the
 * SurfaceView's widget gets, read back from its GdkTexture. The widget and the window are the test's. */

#define _GNU_SOURCE
#include <dlfcn.h>
#include <gdk/wayland/gdkwayland.h>
#include <gtk/gtk.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/api-impl-jni/widgets/android_view_SurfaceView.h"
#include "src/libandroid/native_window.h"

#include "src/libandroid/egl.h"

#define WIDTH   64
#define HEIGHT  48
#define RED     0xffff0000u
#define GREEN   0xff00ff00u
#define BLUE    0xff0000ffu
#define TIMEOUT (5 * G_TIME_SPAN_SECOND)

static int failed;
#define CHECK(condition) do { \
		if (!(condition)) { \
			printf("%s:%d: %s\n", __FILE__, __LINE__, #condition); \
			failed = 1; \
		} \
	} while (0)

GThread *main_thread_id;

// the widget, as android_view_SurfaceView.h describes it

G_DEFINE_TYPE(SurfaceViewWidget, surface_view_widget, GTK_TYPE_WIDGET)

static void surface_view_widget_snapshot(GtkWidget *widget, GtkSnapshot *snapshot)
{
	SurfaceViewWidget *self = SURFACE_VIEW_WIDGET(widget);
	if (self->texture)
		gtk_snapshot_append_texture(snapshot, self->texture, &GRAPHENE_RECT_INIT(0, 0, WIDTH, HEIGHT));
	void (*callback)(SurfaceViewWidget *) = self->frame_callback;
	self->frame_callback = NULL;
	if (callback)
		callback(self);
}

static void surface_view_widget_dispose(GObject *object)
{
	g_clear_object(&SURFACE_VIEW_WIDGET(object)->texture);
	G_OBJECT_CLASS(surface_view_widget_parent_class)->dispose(object);
}

static void surface_view_widget_class_init(SurfaceViewWidgetClass *class)
{
	GTK_WIDGET_CLASS(class)->snapshot = surface_view_widget_snapshot;
	G_OBJECT_CLASS(class)->dispose = surface_view_widget_dispose;
}

static void surface_view_widget_init(SurfaceViewWidget *self) {}

static int textures_set;

void surface_view_widget_set_texture(SurfaceViewWidget *self, GdkTexture *texture, gboolean needs_flip)
{
	CHECK(g_thread_self() == main_thread_id);
	g_clear_object(&self->texture);
	self->texture = texture;
	self->needs_flip = needs_flip;
	gtk_widget_queue_draw(GTK_WIDGET(self));
	g_atomic_int_inc(&textures_set);
}

static struct ANativeWindow window;

void ANativeWindow_acquire(struct ANativeWindow *native_window) { g_atomic_int_inc(&native_window->refcount); }
void ANativeWindow_release(struct ANativeWindow *native_window) { g_atomic_int_add(&native_window->refcount, -1); }
int32_t ANativeWindow_getWidth(struct ANativeWindow *native_window) { return native_window->width; }
int32_t ANativeWindow_getHeight(struct ANativeWindow *native_window) { return native_window->height; }

struct gl {
	EGLDisplay display;
	EGLConfig config;
	EGLContext context;
	EGLSurface surface;
};

static struct gl gl;
static int thread_done; // g_atomic_int

/* egl.c's calls of these come here first. */

static int finish_count;     // g_atomic_int
static bool app_flushed;     // since draw_many reset it
static bool destroy_in_swap; // between the copy and the app's context

static void *destroy_surface(void *data)
{
	CHECK(bionic_eglDestroySurface(gl.display, gl.surface));
	return NULL;
}

static void after_copy(void)
{
	if (!destroy_in_swap)
		return;
	destroy_in_swap = false;
	pthread_t thread;
	pthread_create(&thread, NULL, destroy_surface, NULL);
	pthread_join(thread, NULL);
}

void glFlush(void)
{
	((void (*)(void))eglGetProcAddress("glFlush"))();
	if (eglGetCurrentContext() == gl.context)
		app_flushed = true;
	else
		after_copy();
}

void glFinish(void)
{
	((void (*)(void))eglGetProcAddress("glFinish"))();
	g_atomic_int_inc(&finish_count);
	if (eglGetCurrentContext() != gl.context)
		after_copy();
}

gboolean g_cond_wait_until(GCond *cond, GMutex *mutex, gint64 end_time)
{
	if (eglGetCurrentContext() != EGL_NO_CONTEXT && eglGetCurrentContext() == gl.context) {
		CHECK(app_flushed); // a swap's wait lets the GPU work meanwhile
	}
	return ((gboolean (*)(GCond *, GMutex *, gint64))dlsym(RTLD_NEXT, "g_cond_wait_until"))(cond, mutex, end_time);
}

static void run_until(bool (*condition)(void))
{
	gint64 end = g_get_monotonic_time() + TIMEOUT;
	while (!condition() && g_get_monotonic_time() < end) {
		while (g_main_context_iteration(NULL, FALSE)) {
		}
		g_usleep(1000);
	}
	CHECK(condition());
}

static bool is_thread_done(void)
{
	return g_atomic_int_get(&thread_done);
}

static void *thread_main(void *function)
{
	((void (*)(void))function)();
	CHECK(bionic_eglMakeCurrent(gl.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT));
	g_atomic_int_set(&thread_done, true);
	return NULL;
}

// with the main loop running, or with it standing still
static void on_gl_thread(void (*function)(void), bool main_loop)
{
	g_atomic_int_set(&thread_done, false);
	pthread_t thread;
	pthread_create(&thread, NULL, thread_main, function);
	if (main_loop)
		run_until(is_thread_done);
	pthread_join(thread, NULL);
}

static void settle(void)
{
	for (gint64 end = g_get_monotonic_time() + 100 * G_TIME_SPAN_MILLISECOND; g_get_monotonic_time() < end; g_usleep(1000))
		while (g_main_context_iteration(NULL, FALSE)) {
		}
}

// the shown texture's pixel, y from the top as on the screen
static guint32 shown_pixel(int x, int y)
{
	SurfaceViewWidget *widget = SURFACE_VIEW_WIDGET(window.surface_view_widget);
	if (!widget->texture || gdk_texture_get_width(widget->texture) != WIDTH || gdk_texture_get_height(widget->texture) != HEIGHT)
		return 0;
	static guint32 pixels[WIDTH * HEIGHT];
	gdk_texture_download(widget->texture, (guchar *)pixels, WIDTH * 4);
	return pixels[(widget->needs_flip ? HEIGHT - 1 - y : y) * WIDTH + x];
}

static bool is_shown(int x, int y, guint32 expected)
{
	if (!SURFACE_VIEW_WIDGET(window.surface_view_widget)->texture)
		return false;
	guint32 pixel = shown_pixel(x, y);
	for (int shift = 0; shift < 32; shift += 8)
		if (abs((int)(pixel >> shift & 0xff) - (int)(expected >> shift & 0xff)) > 1)
			return false;
	return true;
}

// the frame with it may be under way still
#define CHECK_SHOWN(x, y, expected) do { \
		gint64 end = g_get_monotonic_time() + TIMEOUT; \
		while (!is_shown(x, y, expected) && g_get_monotonic_time() < end) \
			g_main_context_iteration(NULL, FALSE); \
		CHECK(is_shown(x, y, expected)); \
	} while (0)

static void make_current(void)
{
	CHECK(bionic_eglMakeCurrent(gl.display, gl.surface, gl.surface, gl.context));
}

static void clear(float red, float green, float blue)
{
	glClearColor(red, green, blue, 1);
	glClear(GL_COLOR_BUFFER_BIT);
}

static GLint get_integer(GLenum pname)
{
	GLint value = -1;
	glGetIntegerv(pname, &value);
	return value;
}

static void create(const EGLint *config_attribs, int version)
{
	EGLint count = 0;
	CHECK(bionic_eglChooseConfig(gl.display, config_attribs, &gl.config, 1, &count) && count == 1);
	EGLenum api = eglQueryAPI();
	eglBindAPI(EGL_OPENGL_API);
	gl.context = bionic_eglCreateContext(gl.display, gl.config, EGL_NO_CONTEXT, (EGLint[]){EGL_CONTEXT_CLIENT_VERSION, version, EGL_NONE});
	CHECK(gl.context != EGL_NO_CONTEXT);
	CHECK(eglQueryAPI() == EGL_OPENGL_API);
	eglBindAPI(api);
	EGLint type = 0;
	CHECK(eglQueryContext(gl.display, gl.context, EGL_CONTEXT_CLIENT_TYPE, &type) && type == EGL_OPENGL_ES_API);
	gl.surface = bionic_eglCreateWindowSurface(gl.display, gl.config, &window, NULL);
	CHECK(gl.surface != EGL_NO_SURFACE);
	CHECK(window.refcount == 2);
	g_clear_object(&SURFACE_VIEW_WIDGET(window.surface_view_widget)->texture); // the last test's picture
}

static void destroy(void)
{
	CHECK(bionic_eglDestroySurface(gl.display, gl.surface));
	CHECK(bionic_eglGetError() == EGL_SUCCESS);
	CHECK(window.refcount == 1);
	CHECK(eglDestroyContext(gl.display, gl.context));
	CHECK(!bionic_eglSwapBuffers(gl.display, gl.surface));
	CHECK(bionic_eglGetError() == EGL_BAD_SURFACE);
}

// red above, blue below, over a green frame before it
static void draw_halves(void)
{
	make_current();
	EGLint width = 0, height = 0;
	CHECK(eglQuerySurface(gl.display, gl.surface, EGL_WIDTH, &width) && width == WIDTH);
	CHECK(eglQuerySurface(gl.display, gl.surface, EGL_HEIGHT, &height) && height == HEIGHT);
	CHECK(eglGetCurrentSurface(EGL_DRAW) == gl.surface);
	clear(0, 1, 0);
	CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
	CHECK(bionic_eglGetError() == EGL_SUCCESS);

	clear(1, 0, 0);
	glEnable(GL_SCISSOR_TEST);
	glScissor(0, 0, WIDTH, HEIGHT / 2);
	clear(0, 0, 1);
	GLuint texture;
	glGenTextures(1, &texture);
	glBindTexture(GL_TEXTURE_2D, texture);
	make_current(); // as GLSurfaceView does; what was drawn stays
	glEnable(0xdead);
	CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
	CHECK(eglGetCurrentContext() == gl.context);
	CHECK(eglGetCurrentSurface(EGL_READ) == gl.surface);
	CHECK(glGetError() == GL_INVALID_ENUM);
	CHECK(glGetError() == GL_NO_ERROR);
	CHECK((GLuint)get_integer(GL_TEXTURE_BINDING_2D) == texture);
	CHECK(glIsEnabled(GL_SCISSOR_TEST));
	glDisable(GL_SCISSOR_TEST);
}

static void check_halves(void)
{
	CHECK_SHOWN(WIDTH / 2, 1, RED);
	CHECK_SHOWN(WIDTH / 2, HEIGHT - 2, BLUE);
}

static bool is_callback_gone(void)
{
	return SURFACE_VIEW_WIDGET(window.surface_view_widget)->frame_callback == NULL;
}

static void test_window(const EGLint *config_attribs, int version)
{
	create(config_attribs, version);
	on_gl_thread(draw_halves, true);
	check_halves();
	destroy();
	run_until(is_callback_gone);
	CHECK(shown_pixel(WIDTH / 2, 1) == RED); // the last frame outlives its surface
}

// a config without alpha is opaque whatever the app wrote there
static void draw_transparent_red(void)
{
	make_current();
	glClearColor(1, 0, 0, 0);
	glClear(GL_COLOR_BUFFER_BIT);
	CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
}

// it takes the config's alpha and the holder's format to see through
static void test_opaque(int alpha_size, bool translucent)
{
	SURFACE_VIEW_WIDGET(window.surface_view_widget)->translucent = translucent;
	create((EGLint[]){EGL_RED_SIZE, 8, EGL_ALPHA_SIZE, alpha_size, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_NONE}, 2);
	EGLint alpha = -1;
	eglGetConfigAttrib(gl.display, gl.config, EGL_ALPHA_SIZE, &alpha);
	on_gl_thread(draw_transparent_red, true);
	CHECK_SHOWN(1, 1, alpha && translucent ? RED & 0xffffff : RED);
	destroy();
	SURFACE_VIEW_WIDGET(window.surface_view_widget)->translucent = false;
}

/* The surface has the window's new size, or the buffers' of the app's own, after the next swap. */

static int expected_width, expected_height;

static void draw_and_resize(void)
{
	make_current();
	for (int i = 0; i < 4; i++) {
		EGLint width = 0, height = 0;
		clear(0, 1, 0);
		CHECK(eglQuerySurface(gl.display, gl.surface, EGL_WIDTH, &width) && width == expected_width);
		CHECK(eglQuerySurface(gl.display, gl.surface, EGL_HEIGHT, &height) && height == expected_height);
		glEnable(GL_SCISSOR_TEST);
		glScissor(expected_width - 1, expected_height - 1, 1, 1);
		clear(1, 0, 0);
		glDisable(GL_SCISSOR_TEST);
		if (i == 0) {
			window.width = expected_width = 2 * WIDTH;
			window.height = expected_height = HEIGHT / 2;
		} else if (i == 1) {
			window.buffer_width = expected_width = WIDTH / 2;
			window.buffer_height = expected_height = 2 * HEIGHT;
		} else if (i == 2) {
			window.buffer_width = window.buffer_height = 0;
			window.width = expected_width = WIDTH;
			window.height = expected_height = HEIGHT;
		}
		CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
	}
}

// back to a size whose old buffers still wait for the main thread to free them
static void draw_and_resize_unpaced(void)
{
	make_current();
	CHECK(bionic_eglSwapInterval(gl.display, 0));
	for (int i = 0; i < 24; i++) {
		window.width = i / 3 & 1 ? 2 * WIDTH : WIDTH;
		clear(0, 1, 0);
		CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
	}
	window.width = WIDTH;
}

static void test_resize(const EGLint *config_attribs)
{
	if (!GDK_IS_WAYLAND_DISPLAY(gdk_display_get_default())) // a pbuffer keeps its size
		return;
	create(config_attribs, 2);
	expected_width = WIDTH;
	expected_height = HEIGHT;
	on_gl_thread(draw_and_resize, true);
	CHECK_SHOWN(WIDTH - 1, 0, RED);
	CHECK_SHOWN(WIDTH - 2, 0, GREEN);
	on_gl_thread(draw_and_resize_unpaced, false);
	destroy();
}

/* The app's framebuffer stays bound through a swap, and bionic_glBindFramebuffer's 0 is the window. */

static void draw_with_framebuffer(void)
{
	void (*gen_framebuffers)(GLsizei, GLuint *) = (void (*)(GLsizei, GLuint *))eglGetProcAddress("glGenFramebuffers");
	const GLenum framebuffer_target = 0x8D40, framebuffer_binding = 0x8CA6;
	make_current();
	GLuint framebuffer;
	gen_framebuffers(1, &framebuffer);
	clear(0, 1, 0);
	bionic_glBindFramebuffer(framebuffer_target, framebuffer);
	CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
	CHECK((GLuint)get_integer(framebuffer_binding) == framebuffer);
	bionic_glBindFramebuffer(framebuffer_target, 0);
	clear(0, 0, 1);
	CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
}

static void test_framebuffer(const EGLint *config_attribs)
{
	create(config_attribs, 2);
	on_gl_thread(draw_with_framebuffer, true);
	CHECK_SHOWN(1, 1, BLUE);
	destroy();
}

/* Pacing: a swap waits for the widget to draw the frame before, but never for good. */

static gint64 swaps_took;
static int swap_count, swaps_given_up;

// the last frame is blue
static void draw_many(void)
{
	make_current();
	gint64 start = g_get_monotonic_time();
	for (int i = 0; i < swap_count; i++) {
		clear(0, i & 1 && i < swap_count - 1, i == swap_count - 1);
		app_flushed = false;
		gint64 swap_start = g_get_monotonic_time();
		CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
		if (g_get_monotonic_time() - swap_start >= 100 * G_TIME_SPAN_MILLISECOND)
			swaps_given_up++;
	}
	swaps_took = g_get_monotonic_time() - start;
}

static void draw_many_unpaced(void)
{
	make_current();
	CHECK(bionic_eglSwapInterval(gl.display, 0));
	draw_many();
}

static void test_pacing(const EGLint *config_attribs)
{
	create(config_attribs, 2);
	swap_count = 30;
	textures_set = 0;
	swaps_given_up = 0;
	on_gl_thread(draw_many, true);
	CHECK(swaps_took > 200 * G_TIME_SPAN_MILLISECOND); // 30 frames at 60 Hz: 500 ms
	CHECK_SHOWN(1, 1, BLUE);
	// a swap that gives up its wait may replace a frame
	CHECK(textures_set <= swap_count && textures_set >= swap_count - swaps_given_up);

	swap_count = 4;
	on_gl_thread(draw_many, false);
	CHECK(swaps_took > 200 * G_TIME_SPAN_MILLISECOND && swaps_took < TIMEOUT);

	settle();
	g_clear_object(&SURFACE_VIEW_WIDGET(window.surface_view_widget)->texture);
	swap_count = 100;
	on_gl_thread(draw_many_unpaced, false);
	CHECK(swaps_took < 2 * G_TIME_SPAN_SECOND);
	destroy(); // with a frame waiting for the main loop
	CHECK_SHOWN(1, 1, BLUE);
}

static void draw_and_lose_surface(void)
{
	make_current();
	clear(1, 0, 0);
	destroy_in_swap = true;
	CHECK(!bionic_eglSwapBuffers(gl.display, gl.surface));
	CHECK(bionic_eglGetError() == EGL_BAD_SURFACE);
	CHECK(!destroy_in_swap);
	CHECK(eglGetCurrentContext() == gl.context || eglGetCurrentContext() == EGL_NO_CONTEXT);
	CHECK(eglGetCurrentSurface(EGL_DRAW) == EGL_NO_SURFACE);
}

static void test_surface_lost_in_swap(const EGLint *config_attribs)
{
	create(config_attribs, 2);
	on_gl_thread(draw_and_lose_surface, true);
	CHECK(window.refcount == 1);
	CHECK(eglDestroyContext(gl.display, gl.context));

	create(config_attribs, 2);
	draw_and_lose_surface();
	EGLContext left = eglGetCurrentContext();
	gtk_widget_queue_draw(window.surface_view_widget);
	settle();
	CHECK(left == EGL_NO_CONTEXT || eglGetCurrentContext() == left); // past GTK's work
	CHECK(bionic_eglMakeCurrent(gl.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT));
	CHECK(eglDestroyContext(gl.display, gl.context));
	settle();
}

static void test_fences(void)
{
	const char *extensions = eglQueryString(gl.display, EGL_EXTENSIONS);
	if (strstr(extensions, "EGL_KHR_fence_sync") && strstr(extensions, "EGL_KHR_wait_sync"))
		CHECK(finish_count == 0); // which would hold the app's thread
}

// an app may draw on the main thread, where its context stays current past GTK's work
static void test_main_thread(const EGLint *config_attribs)
{
	create(config_attribs, 2);
	make_current();
	for (int i = 0; i < 3; i++) {
		clear(0, i & 1, !(i & 1));
		CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
		settle();
		CHECK(eglGetCurrentContext() == gl.context);
	}
	CHECK_SHOWN(1, 1, BLUE); // it makes GDK's context current
	make_current();
	CHECK(bionic_eglReleaseThread());
	gtk_widget_queue_draw(window.surface_view_widget);
	settle();
	CHECK(eglGetCurrentContext() != gl.context);
	destroy();
	settle();
}

// GL encodes what it writes into an sRGB surface
static void draw_half_red(void)
{
	make_current();
	clear(0.5, 0, 0);
	CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
}

static void test_srgb(void)
{
	create((EGLint[]){EGL_BUFFER_SIZE, 32, EGL_RED_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_NONE}, 2);
	CHECK(bionic_eglDestroySurface(gl.display, gl.surface));
	gl.surface = bionic_eglCreateWindowSurface(gl.display, gl.config, &window, (EGLint[]){EGL_GL_COLORSPACE, EGL_GL_COLORSPACE_SRGB, EGL_NONE});
	CHECK(gl.surface != EGL_NO_SURFACE);
	on_gl_thread(draw_half_red, true);
	CHECK_SHOWN(1, 1, 0xffbc0000);
	destroy();
}

// a surface destroyed while current lives until another one is
static void draw_after_destroy(void)
{
	make_current();
	clear(1, 0, 0);
	CHECK(bionic_eglDestroySurface(gl.display, gl.surface));
	clear(0, 1, 0);
	glFinish();
	gl.surface = bionic_eglCreateWindowSurface(gl.display, gl.config, &window, NULL);
	make_current();
	clear(0, 0, 1);
	CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
}

static void test_destroy_current(const EGLint *config_attribs)
{
	create(config_attribs, 2);
	on_gl_thread(draw_after_destroy, true);
	CHECK_SHOWN(1, 1, BLUE);
	destroy();
}

static void draw_blue(void)
{
	make_current();
	clear(0, 0, 1);
	glFlush();
	CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
}

static void test_context_without_config(const EGLint *config_attribs)
{
	if (!strstr(eglQueryString(gl.display, EGL_EXTENSIONS), "EGL_KHR_no_config_context"))
		return;
	create(config_attribs, 2);
	eglDestroyContext(gl.display, gl.context);
	gl.context = bionic_eglCreateContext(gl.display, EGL_NO_CONFIG_KHR, EGL_NO_CONTEXT, (EGLint[]){EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE});
	on_gl_thread(draw_blue, true);
	CHECK_SHOWN(1, 1, BLUE);
	destroy();
}

static void test_platform_window(const EGLint *config_attribs)
{
	CHECK(bionic_eglGetPlatformDisplay(EGL_PLATFORM_ANDROID_KHR, EGL_DEFAULT_DISPLAY, NULL) == gl.display);
	EGLint count = 0, width = 0;
	CHECK(bionic_eglChooseConfig(gl.display, config_attribs, &gl.config, 1, &count) && count == 1);
	EGLSurface surface = bionic_eglCreatePlatformWindowSurface(gl.display, gl.config, &window, (EGLAttrib[]){EGL_RENDER_BUFFER, EGL_BACK_BUFFER, EGL_NONE});
	CHECK(eglQuerySurface(gl.display, surface, EGL_WIDTH, &width) && width == WIDTH);

	CHECK(!bionic_eglDestroySurface(EGL_NO_DISPLAY, surface));
	CHECK(bionic_eglGetError() == EGL_BAD_DISPLAY);
	CHECK(window.refcount == 2);
	CHECK(bionic_eglDestroySurface(gl.display, surface));
	CHECK(window.refcount == 1);
}

static void test_errors(void)
{
	CHECK(bionic_eglCreateContext(gl.display, gl.config, EGL_NO_CONTEXT, (EGLint[]){EGL_CONTEXT_CLIENT_VERSION, 9, EGL_NONE}) == EGL_NO_CONTEXT);
	EGLint error = bionic_eglGetError();
	CHECK(error == EGL_BAD_MATCH || error == EGL_BAD_ATTRIBUTE);

	EGLSurface surface = bionic_eglCreateWindowSurface(gl.display, gl.config, NULL, NULL);
	CHECK(surface == EGL_NO_SURFACE);
	CHECK(bionic_eglGetError() == EGL_BAD_NATIVE_WINDOW);
	CHECK(bionic_eglGetError() == EGL_SUCCESS);

	bionic_eglCreateWindowSurface(gl.display, gl.config, NULL, NULL);
	EGLint value;
	CHECK(eglGetConfigAttrib(gl.display, gl.config, EGL_RED_SIZE, &value));
	CHECK(bionic_eglGetError() == EGL_SUCCESS); // of the last call

	CHECK(!bionic_eglSwapBuffers(gl.display, (EGLSurface)0x1234));
	CHECK(bionic_eglGetError() == EGL_BAD_SURFACE);
	CHECK(bionic_eglPresentationTimeANDROID(gl.display, EGL_NO_SURFACE, 1) == EGL_TRUE);
	CHECK(bionic_eglGetProcAddress("eglSwapBuffers") == (__eglMustCastToProperFunctionPointerType)bionic_eglSwapBuffers);
	CHECK(bionic_eglGetProcAddress("eglPresentationTimeANDROID") != NULL);
	CHECK(bionic_eglGetProcAddress("glClear") == eglGetProcAddress("glClear"));
}

static void test_pbuffer(void)
{
	const EGLint attribs[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_NONE};
	EGLint count = 0, width = 0;
	CHECK(bionic_eglChooseConfig(gl.display, attribs, &gl.config, 1, &count) && count == 1);
	gl.context = bionic_eglCreateContext(gl.display, gl.config, EGL_NO_CONTEXT, (EGLint[]){EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE});
	gl.surface = bionic_eglCreatePbufferSurface(gl.display, gl.config, (EGLint[]){EGL_WIDTH, 7, EGL_HEIGHT, 5, EGL_NONE});
	CHECK(eglQuerySurface(gl.display, gl.surface, EGL_WIDTH, &width) && width == 7);
	make_current();
	clear(0, 0, 1);
	guint8 pixel[4] = {0};
	glReadPixels(6, 4, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
	CHECK(pixel[0] == 0 && pixel[2] == 255);
	CHECK(bionic_eglSwapBuffers(gl.display, gl.surface));
	bionic_eglMakeCurrent(gl.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
	CHECK(bionic_eglDestroySurface(gl.display, gl.surface));
	CHECK(eglDestroyContext(gl.display, gl.context));
}

static void test_terminate(void)
{
	CHECK(bionic_eglTerminate(gl.display));
	EGLint count = 0;
	CHECK(eglGetConfigs(gl.display, NULL, 0, &count) && count > 0); // still GTK's
	CHECK(eglInitialize(gl.display, NULL, NULL));
}

int main(void)
{
	main_thread_id = g_thread_self();
	if (!gtk_init_check()) {
		printf("no display\n");
		return 77; // meson's skip
	}
	GtkWidget *toplevel = gtk_window_new();
	window.surface_view_widget = g_object_new(surface_view_widget_get_type(), NULL);
	window.refcount = 1;
	window.width = WIDTH;
	window.height = HEIGHT;
	gtk_widget_set_size_request(window.surface_view_widget, WIDTH, HEIGHT);
	gtk_window_set_child(GTK_WINDOW(toplevel), window.surface_view_widget);
	gtk_window_present(GTK_WINDOW(toplevel));
	settle();

	gl.display = bionic_eglGetDisplay(EGL_DEFAULT_DISPLAY);
	CHECK(gl.display != EGL_NO_DISPLAY);
	CHECK(eglInitialize(gl.display, NULL, NULL));

	const EGLint es2[] = {EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_DEPTH_SIZE, 16, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_NONE};
	const EGLint es1[] = {EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_DEPTH_SIZE, 16, EGL_NONE};
	test_window(es2, 2);
	test_window(es1, 1);
	test_opaque(0, false);
	test_opaque(8, false);
	test_opaque(8, true);
	test_resize(es2);
	test_framebuffer(es2);
	test_pacing(es2);
	test_surface_lost_in_swap(es2);
	test_fences();
	test_main_thread(es2);
	test_srgb();
	test_destroy_current(es2);
	test_context_without_config(es2);
	test_platform_window(es2);
	test_errors();
	test_pbuffer();
	test_terminate();
	test_window(es2, 2);

	gtk_window_destroy(GTK_WINDOW(toplevel));
	settle();
	return failed;
}
