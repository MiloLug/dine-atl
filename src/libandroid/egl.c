/* SPDX-License-Identifier: MIT */
#define GL_GLEXT_PROTOTYPES
#include <gdk/wayland/gdkwayland.h>
#include <gdk/x11/gdkx.h>
#include <gtk/gtk.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
#include <wayland-client.h>
#include <wayland-egl.h>

#include "../api-impl-jni/widgets/android_view_SurfaceView.h"
#include "native_window.h"

#include "egl.h"

/* EGL for apps, over the host's on GTK's display. The handle of a window surface is that of a host
 * surface nobody sees, so the host's functions take it and framebuffer 0 is it.
 * A swap copies it into a texture, which reaches GTK's GL context as an EGLImage. */

// longer than a frame of any display; a widget that isn't drawn holds each swap up this long
#define DRAW_TIMEOUT_US (100 * G_TIME_SPAN_MILLISECOND)

extern GThread *main_thread_id; // backends/loop/glib/loop.c

int32_t ANativeWindow_getWidth(struct ANativeWindow *native_window);
int32_t ANativeWindow_getHeight(struct ANativeWindow *native_window);

typedef void (*image_target_texture_fn)(GLenum target, void *image);

struct surface;

struct buffer {
	struct buffer *next;
	struct surface *surface;
	int width, height;
	EGLImage image;
	GLuint texture;     // in the surface's copy_context
	GLuint gdk_texture; // the same storage in gdk_context
	EGLSyncKHR fence;   // after the copy; its owner is who has the buffer: a swap, show_frame, free_surface
	GLsync imported;    // in gdk_context, after its wait for the fence; GTK's renderer waits for it
	bool busy;
	bool retired; // of an old size, for show_frame to free
};

struct surface {
	gint refcount; // the app's, one for each scheduled show_frame and each GdkTexture alive
	EGLDisplay display;
	EGLSurface handle;
	struct wl_surface *wl_surface; // under a handle that isn't a pbuffer
	struct wl_egl_window *wl_egl_window;

	struct ANativeWindow *window; // NULL for the app's own pbuffer
	bool direct;                  // ATL_DIRECT_EGL: the handle is the host's window surface
	SurfaceViewWidget *widget;
	EGLContext copy_context; // of our own, so that no swap touches the app's GL state
	bool opaque;

	GMutex mutex; // what follows, with the buffers' list and busy
	GCond drawn;
	int width, height; // changed by swaps
	struct buffer *buffers;
	struct buffer *pending; // copied, for show_frame
	bool show_scheduled;
	bool in_flight; // a frame was swapped and the widget not drawn since
	int interval;
};

static GMutex surfaces_lock;
static GHashTable *surfaces; // EGLSurface -> struct surface *

/* Errors. The host's can't be set, so a call that fails here leaves a mark in it: as long as the mark
 * is there, no host call came after ours. */

#define ERROR_MARK EGL_BAD_DISPLAY

static _Thread_local EGLint own_error;

static void set_error(EGLint error)
{
	eglInitialize(EGL_NO_DISPLAY, NULL, NULL);
	own_error = error;
}

EGLint bionic_eglGetError(void)
{
	EGLint error = eglGetError();
	if (error == ERROR_MARK && own_error)
		error = own_error;
	own_error = 0;
	return error;
}

static EGLBoolean succeed(void)
{
	eglGetError();
	return EGL_TRUE;
}

static struct {
	PFNEGLCREATESYNCKHRPROC create; // NULL without fences that another context can wait for
	PFNEGLWAITSYNCKHRPROC wait;
	PFNEGLCLIENTWAITSYNCKHRPROC client_wait;
	PFNEGLDESTROYSYNCKHRPROC destroy;
} fences;

static void load_fences(EGLDisplay display)
{
	static gsize loaded;
	if (!g_once_init_enter(&loaded))
		return;
	const char *version = eglQueryString(display, EGL_VERSION);
	const char *extensions = eglQueryString(display, EGL_EXTENSIONS);
	if (strstr(extensions, "EGL_KHR_fence_sync") && strstr(extensions, "EGL_KHR_wait_sync")) {
		fences.wait = (PFNEGLWAITSYNCKHRPROC)eglGetProcAddress("eglWaitSyncKHR");
		fences.client_wait = (PFNEGLCLIENTWAITSYNCKHRPROC)eglGetProcAddress("eglClientWaitSyncKHR");
		fences.destroy = (PFNEGLDESTROYSYNCKHRPROC)eglGetProcAddress("eglDestroySyncKHR");
		fences.create = (PFNEGLCREATESYNCKHRPROC)eglGetProcAddress("eglCreateSyncKHR");
	} else if (g_ascii_strtod(version, NULL) >= 1.5) { // the same but for eglCreateSync's list, NULL here
		fences.wait = (PFNEGLWAITSYNCKHRPROC)eglGetProcAddress("eglWaitSync");
		fences.client_wait = (PFNEGLCLIENTWAITSYNCKHRPROC)eglGetProcAddress("eglClientWaitSync");
		fences.destroy = (PFNEGLDESTROYSYNCKHRPROC)eglGetProcAddress("eglDestroySync");
		fences.create = (PFNEGLCREATESYNCKHRPROC)eglGetProcAddress("eglCreateSync");
	}
	g_once_init_leave(&loaded, 1);
}

static void destroy_fence(struct buffer *buffer)
{
	if (buffer->fence)
		fences.destroy(buffer->surface->display, buffer->fence);
	buffer->fence = EGL_NO_SYNC_KHR;
}

/* GTK's side, all on its main thread */

static GdkGLContext *gdk_context(GdkDisplay *display)
{
	static GdkGLContext *context;
	static bool failed;
	if (!context && !failed) {
		GError *error = NULL;
		context = gdk_display_create_gl_context(display, &error);
		if (!context || !gdk_gl_context_realize(context, &error)) {
			g_warning("no GL context to show app surfaces: %s", error->message);
			g_error_free(error);
			g_clear_object(&context);
			failed = true;
		}
	}
	return context;
}

// what the app made current on this thread, where GTK makes its own contexts current
static struct {
	EGLDisplay display;
	EGLSurface draw, read;
	EGLContext context;
} app_current;

static void set_app_current(EGLDisplay display, EGLSurface draw, EGLSurface read, EGLContext context)
{
	app_current.display = display;
	app_current.draw = draw;
	app_current.read = read;
	app_current.context = context;
}

static void restore_app_current(void)
{
	if (app_current.context == EGL_NO_CONTEXT)
		return;
	if (!eglMakeCurrent(app_current.display, app_current.draw, app_current.read, app_current.context)) {
		app_current.context = EGL_NO_CONTEXT; // the app has destroyed it
		eglGetError();
	}
}

static void restore_after_paint(SurfaceViewWidget *widget)
{
	GdkFrameClock *clock = gtk_widget_get_frame_clock(GTK_WIDGET(widget));
	if (clock && !g_signal_handler_find(clock, G_SIGNAL_MATCH_FUNC, 0, 0, NULL, restore_app_current, NULL))
		g_signal_connect(clock, "after-paint", G_CALLBACK(restore_app_current), NULL);
}

// with gdk_context current, if there is one
static void free_buffer(struct buffer *buffer)
{
	if (buffer->gdk_texture)
		glDeleteTextures(1, &buffer->gdk_texture);
	if (buffer->imported)
		glDeleteSync(buffer->imported);
	destroy_fence(buffer);
	if (buffer->image)
		eglDestroyImage(buffer->surface->display, buffer->image);
	free(buffer);
}

static gboolean free_surface(gpointer data)
{
	struct surface *surface = data;
	GdkGLContext *context = surface->buffers ? gdk_context(gtk_widget_get_display(GTK_WIDGET(surface->widget))) : NULL;
	if (context)
		gdk_gl_context_make_current(context);
	while (surface->buffers) {
		struct buffer *buffer = surface->buffers;
		surface->buffers = buffer->next;
		free_buffer(buffer);
	}
	if (context)
		restore_app_current();
	g_clear_object(&surface->widget);
	g_mutex_clear(&surface->mutex);
	g_cond_clear(&surface->drawn);
	free(surface);
	return G_SOURCE_REMOVE;
}

static void surface_unref(struct surface *surface)
{
	if (g_atomic_int_dec_and_test(&surface->refcount))
		g_idle_add_full(G_PRIORITY_DEFAULT, free_surface, surface, NULL);
}

static void release_buffer(gpointer data)
{
	struct buffer *buffer = data;
	struct surface *surface = buffer->surface;
	g_mutex_lock(&surface->mutex);
	buffer->busy = false;
	g_mutex_unlock(&surface->mutex);
	surface_unref(surface);
}

static void frame_done(struct surface *surface)
{
	g_mutex_lock(&surface->mutex);
	surface->in_flight = false;
	g_cond_signal(&surface->drawn);
	g_mutex_unlock(&surface->mutex);
}

static void on_drawn(SurfaceViewWidget *widget)
{
	frame_done(widget->frame_callback_data);
}

// with gdk_context current: orders its commands, and through imported those of GTK's renderer, after the copy
static void wait_for_copy(struct buffer *buffer)
{
	if (buffer->imported)
		glDeleteSync(buffer->imported);
	buffer->imported = NULL;
	if (!buffer->fence)
		return;
	if (!fences.wait(buffer->surface->display, buffer->fence, 0))
		fences.client_wait(buffer->surface->display, buffer->fence, 0, EGL_FOREVER_KHR);
	destroy_fence(buffer);
	buffer->imported = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
	glFlush(); // or another context could wait for it for ever
}

// the swapped picture as a texture of gdk_context, which is made current; 0 when that fails
static GLuint import_buffer(struct buffer *buffer, GdkGLContext *context)
{
	static image_target_texture_fn image_target_texture;
	if (!image_target_texture)
		image_target_texture = (image_target_texture_fn)eglGetProcAddress("glEGLImageTargetTexture2DOES");
	gdk_gl_context_make_current(context);
	wait_for_copy(buffer);
	if (buffer->gdk_texture) {
		// another context's changes are visible only after a new bind
		glBindTexture(GL_TEXTURE_2D, buffer->gdk_texture);
		return buffer->gdk_texture;
	}
	while (glGetError() != GL_NO_ERROR) {
	}
	glGenTextures(1, &buffer->gdk_texture);
	glBindTexture(GL_TEXTURE_2D, buffer->gdk_texture);
	glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
	glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
	image_target_texture(GL_TEXTURE_2D, buffer->image);
	GLenum error = glGetError();
	if (error != GL_NO_ERROR) {
		g_warning("GTK's GL context can't take an app's frame: 0x%x", error);
		glDeleteTextures(1, &buffer->gdk_texture);
		buffer->gdk_texture = 0;
	}
	return buffer->gdk_texture;
}

static void free_retired_buffers(struct surface *surface)
{
	g_mutex_lock(&surface->mutex);
	for (struct buffer **link = &surface->buffers; *link;) {
		struct buffer *buffer = *link;
		if (buffer->retired) {
			*link = buffer->next;
			free_buffer(buffer);
		} else {
			link = &buffer->next;
		}
	}
	g_mutex_unlock(&surface->mutex);
}

static gboolean show_frame(gpointer data)
{
	struct surface *surface = data;
	g_mutex_lock(&surface->mutex);
	struct buffer *buffer = surface->pending;
	surface->pending = NULL;
	surface->show_scheduled = false;
	g_mutex_unlock(&surface->mutex);

	GdkGLContext *context = gdk_context(gtk_widget_get_display(GTK_WIDGET(surface->widget)));
	GLuint id = context ? import_buffer(buffer, context) : 0;
	if (context)
		free_retired_buffers(surface);
	restore_app_current();
	if (!id) {
		frame_done(surface);
		release_buffer(buffer); // with show_frame's reference
		return G_SOURCE_REMOVE;
	}
	GdkGLTextureBuilder *builder = gdk_gl_texture_builder_new();
	gdk_gl_texture_builder_set_context(builder, context);
	gdk_gl_texture_builder_set_id(builder, id);
	gdk_gl_texture_builder_set_sync(builder, buffer->imported);
	gdk_gl_texture_builder_set_width(builder, buffer->width);
	gdk_gl_texture_builder_set_height(builder, buffer->height);
	gdk_gl_texture_builder_set_format(builder, surface->opaque ? GDK_MEMORY_R8G8B8X8 : GDK_MEMORY_R8G8B8A8_PREMULTIPLIED);
	GdkTexture *texture = gdk_gl_texture_builder_build(builder, release_buffer, buffer); // takes show_frame's reference
	g_object_unref(builder);

	surface->widget->frame_callback = on_drawn;
	surface->widget->frame_callback_data = surface;
	surface_view_widget_set_texture(surface->widget, texture, TRUE);
	return G_SOURCE_REMOVE;
}

// after the last show_frame, since idle sources of one priority run in order
static gboolean end_surface(gpointer data)
{
	struct surface *surface = data;
	if (surface->widget->frame_callback_data == surface) {
		surface->widget->frame_callback = NULL;
		surface->widget->frame_callback_data = NULL;
	}
	surface_unref(surface);
	return G_SOURCE_REMOVE;
}

static struct surface *surface_new(EGLDisplay display)
{
	struct surface *surface = calloc(1, sizeof(*surface));
	surface->refcount = 1;
	surface->display = display;
	surface->interval = 1;
	g_mutex_init(&surface->mutex);
	g_cond_init(&surface->drawn);
	return surface;
}

static void surface_add(struct surface *surface)
{
	g_mutex_lock(&surfaces_lock);
	if (!surfaces)
		surfaces = g_hash_table_new(NULL, NULL);
	g_hash_table_insert(surfaces, surface->handle, surface);
	g_mutex_unlock(&surfaces_lock);
}

// with a reference, or NULL for a surface that is the host's alone
static struct surface *surface_get(EGLSurface handle)
{
	g_mutex_lock(&surfaces_lock);
	struct surface *surface = surfaces ? g_hash_table_lookup(surfaces, handle) : NULL;
	if (surface)
		g_atomic_int_inc(&surface->refcount);
	g_mutex_unlock(&surfaces_lock);
	return surface;
}

// NULL when GTK draws without EGL
static EGLDisplay gdk_egl_display(void)
{
	GdkDisplay *display = gdk_display_get_default();
	EGLDisplay egl_display = EGL_NO_DISPLAY;
	G_GNUC_BEGIN_IGNORE_DEPRECATIONS // GTK deprecated its X11 backend; it still runs it
	if (GDK_IS_WAYLAND_DISPLAY(display))
		egl_display = gdk_wayland_display_get_egl_display(display);
	else if (GDK_IS_X11_DISPLAY(display))
		egl_display = gdk_x11_display_get_egl_display(display);
	G_GNUC_END_IGNORE_DEPRECATIONS
	return egl_display;
}

EGLDisplay bionic_eglGetDisplay(NativeDisplayType native_display)
{
	if (native_display != EGL_DEFAULT_DISPLAY)
		return eglGetDisplay(native_display);
	EGLDisplay egl_display = gdk_egl_display();
	if (egl_display)
		return egl_display;
	GdkDisplay *display = gdk_display_get_default();
	G_GNUC_BEGIN_IGNORE_DEPRECATIONS
	if (GDK_IS_WAYLAND_DISPLAY(display))
		egl_display = eglGetPlatformDisplay(EGL_PLATFORM_WAYLAND_KHR, gdk_wayland_display_get_wl_display(display), NULL);
	else if (GDK_IS_X11_DISPLAY(display))
		egl_display = eglGetPlatformDisplay(EGL_PLATFORM_X11_KHR, gdk_x11_display_get_xdisplay(display), NULL);
	G_GNUC_END_IGNORE_DEPRECATIONS
	return egl_display;
}

EGLDisplay bionic_eglGetPlatformDisplay(EGLenum platform, void *native_display, const EGLAttrib *attrib_list)
{
	if (platform == EGL_PLATFORM_ANDROID_KHR)
		return bionic_eglGetDisplay(native_display);
	return eglGetPlatformDisplay(platform, native_display, attrib_list);
}

/* EGL has one display per connection and no count of its users: ending GTK's would take GTK's contexts
 * along. */
EGLBoolean bionic_eglTerminate(EGLDisplay display)
{
	if (display != EGL_NO_DISPLAY && display == gdk_egl_display())
		return succeed();
	return eglTerminate(display);
}

static size_t attrib_count(const EGLint *attrib_list)
{
	size_t count = 0;
	while (attrib_list && attrib_list[count] != EGL_NONE)
		count += 2;
	return count;
}

EGLBoolean bionic_eglChooseConfig(EGLDisplay display, const EGLint *attrib_list, EGLConfig *configs, EGLint config_size, EGLint *num_config)
{
	EGLBoolean result = eglChooseConfig(display, attrib_list, configs, config_size, num_config);
	if (!result || !num_config || *num_config)
		return result;

	/* Nothing found. The driver may lack pbuffers, for which create_offscreen has a stand-in on Wayland,
	 * or OpenGL ES 1, for which bionic_eglCreateContext has one. */
	size_t count = attrib_count(attrib_list);
	EGLint *relaxed = malloc((count + 3) * sizeof(*relaxed));
	bool has_renderable = false;
	for (size_t i = 0; i < count; i += 2) {
		EGLint name = attrib_list[i], value = attrib_list[i + 1];
		if (name == EGL_SURFACE_TYPE && value != EGL_DONT_CARE && value & EGL_PBUFFER_BIT && GDK_IS_WAYLAND_DISPLAY(gdk_display_get_default()))
			value = (value & ~EGL_PBUFFER_BIT) | EGL_WINDOW_BIT;
		if (name == EGL_RENDERABLE_TYPE) {
			has_renderable = true;
			if (value != EGL_DONT_CARE && value & EGL_OPENGL_ES_BIT)
				value = (value & ~EGL_OPENGL_ES_BIT) | EGL_OPENGL_BIT;
		}
		relaxed[i] = name;
		relaxed[i + 1] = value;
	}
	if (!has_renderable) { // the default is EGL_OPENGL_ES_BIT
		relaxed[count++] = EGL_RENDERABLE_TYPE;
		relaxed[count++] = EGL_OPENGL_BIT;
	}
	relaxed[count] = EGL_NONE;
	result = eglChooseConfig(display, relaxed, configs, config_size, num_config);
	free(relaxed);
	return result;
}

/* Android has OpenGL ES only, whatever API this thread has bound. On a driver without OpenGL ES 1 a
 * request for it gives a desktop compatibility context, which has the same functions. */
EGLContext bionic_eglCreateContext(EGLDisplay display, EGLConfig config, EGLContext share_context, const EGLint *attrib_list)
{
	EGLenum api = eglQueryAPI();
	eglBindAPI(EGL_OPENGL_ES_API);
	EGLContext context = eglCreateContext(display, config, share_context, attrib_list);
	EGLint error = eglGetError();
	if (context == EGL_NO_CONTEXT) {
		EGLint version = 1;
		for (size_t i = 0, count = attrib_count(attrib_list); i < count; i += 2)
			if (attrib_list[i] == EGL_CONTEXT_CLIENT_VERSION)
				version = attrib_list[i + 1];
		if (version == 1 && (error == EGL_BAD_CONFIG || error == EGL_BAD_MATCH || error == EGL_BAD_ATTRIBUTE)) {
			eglBindAPI(EGL_OPENGL_API);
			context = eglCreateContext(display, config, share_context, NULL);
		}
	}
	eglBindAPI(api);
	if (context == EGL_NO_CONTEXT)
		set_error(error);
	return context;
}

static EGLContext create_copy_context(EGLDisplay display, EGLConfig config)
{
	EGLenum api = eglQueryAPI();
	eglBindAPI(EGL_OPENGL_ES_API);
	EGLContext context = eglCreateContext(display, config, EGL_NO_CONTEXT, (EGLint[]){EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE});
	EGLint error = eglGetError();
	eglBindAPI(api);
	if (context == EGL_NO_CONTEXT)
		set_error(error);
	return context;
}

/* The host surface behind a handle: a pbuffer, or on Wayland a window surface over a wl_surface that
 * has no role, so is never shown. For an app's window it is the latter where it can be: Mesa's software
 * driver crashes when it flushes a pbuffer whose context was made without a config. */
static bool create_offscreen(struct surface *surface, EGLConfig config, int width, int height, const EGLint *pbuffer_attribs, const EGLint *window_attribs)
{
	EGLint type = 0;
	if (!eglGetConfigAttrib(surface->display, config, EGL_SURFACE_TYPE, &type))
		return false;
	GdkDisplay *display = gdk_display_get_default();
	bool pbuffer = window_attribs ? !(type & EGL_WINDOW_BIT) : type & EGL_PBUFFER_BIT;
	if (pbuffer || !GDK_IS_WAYLAND_DISPLAY(display)) {
		surface->handle = eglCreatePbufferSurface(surface->display, config, pbuffer_attribs);
		return surface->handle != EGL_NO_SURFACE;
	}
	surface->wl_surface = wl_compositor_create_surface(gdk_wayland_display_get_wl_compositor(display));
	surface->wl_egl_window = wl_egl_window_create(surface->wl_surface, MAX(width, 1), MAX(height, 1));
	surface->handle = eglCreateWindowSurface(surface->display, config, (EGLNativeWindowType)surface->wl_egl_window, window_attribs);
	return surface->handle != EGL_NO_SURFACE;
}

static void destroy_native(struct surface *surface)
{
	if (surface->wl_egl_window)
		wl_egl_window_destroy(surface->wl_egl_window);
	if (surface->wl_surface)
		wl_surface_destroy(surface->wl_surface);
	surface->wl_egl_window = NULL;
	surface->wl_surface = NULL;
}

EGLSurface bionic_eglCreatePbufferSurface(EGLDisplay display, EGLConfig config, const EGLint *attrib_list)
{
	int width = 0, height = 0;
	for (size_t i = 0, count = attrib_count(attrib_list); i < count; i += 2) {
		if (attrib_list[i] == EGL_WIDTH)
			width = attrib_list[i + 1];
		else if (attrib_list[i] == EGL_HEIGHT)
			height = attrib_list[i + 1];
	}
	struct surface *surface = surface_new(display);
	bool created = create_offscreen(surface, config, width, height, attrib_list, NULL);
	EGLSurface handle = surface->handle;
	if (created && surface->wl_surface) {
		surface_add(surface);
		return handle;
	}
	destroy_native(surface);
	surface_unref(surface);
	return handle;
}

// of its buffers: the app's own from ANativeWindow_setBuffersGeometry, else the widget's
static void window_size(struct ANativeWindow *native_window, int *width, int *height)
{
	*width = g_atomic_int_get(&native_window->buffer_width);
	*height = g_atomic_int_get(&native_window->buffer_height);
	if (*width <= 0 || *height <= 0) {
		*width = ANativeWindow_getWidth(native_window);
		*height = ANativeWindow_getHeight(native_window);
	}
}

EGLSurface bionic_eglCreateWindowSurface(EGLDisplay display, EGLConfig config, struct ANativeWindow *native_window, EGLint const *attrib_list)
{
	if (!native_window) {
		set_error(EGL_BAD_NATIVE_WINDOW);
		return EGL_NO_SURFACE;
	}
	struct surface *surface = surface_new(display);
	if (native_window->egl_window) {
		surface->direct = true;
		surface->handle = eglCreateWindowSurface(display, config, native_window->egl_window, attrib_list);
		if (surface->handle == EGL_NO_SURFACE)
			goto fail;
	} else {
		EGLint colorspace = EGL_GL_COLORSPACE_LINEAR;
		// EGL_RENDER_BUFFER is a hint
		for (size_t i = 0, count = attrib_count(attrib_list); i < count; i += 2) {
			if (attrib_list[i] == EGL_GL_COLORSPACE)
				colorspace = attrib_list[i + 1];
			if (attrib_list[i] != EGL_RENDER_BUFFER && !(attrib_list[i] == EGL_GL_COLORSPACE && (colorspace == EGL_GL_COLORSPACE_LINEAR || colorspace == EGL_GL_COLORSPACE_SRGB))) {
				set_error(EGL_BAD_ATTRIBUTE);
				goto fail;
			}
		}
		if (display != gdk_egl_display()) { // GTK couldn't take its images
			set_error(EGL_BAD_MATCH);
			goto fail;
		}
		window_size(native_window, &surface->width, &surface->height);
		EGLint size[] = {EGL_WIDTH, surface->width, EGL_HEIGHT, surface->height, EGL_NONE, EGL_NONE, EGL_NONE};
		if (colorspace != EGL_GL_COLORSPACE_LINEAR) { // a host without the extension knows no attribute for it
			size[4] = EGL_GL_COLORSPACE;
			size[5] = colorspace;
		}
		if (!create_offscreen(surface, config, surface->width, surface->height, size, &size[4]))
			goto fail;
		EGLint alpha = 0;
		eglGetConfigAttrib(display, config, EGL_ALPHA_SIZE, &alpha);
		surface->widget = g_object_ref(SURFACE_VIEW_WIDGET(native_window->surface_view_widget));
		surface->opaque = !alpha || !g_atomic_int_get(&surface->widget->translucent);
		surface->copy_context = create_copy_context(display, config);
		if (surface->copy_context == EGL_NO_CONTEXT) {
			EGLint error = bionic_eglGetError();
			eglDestroySurface(display, surface->handle);
			set_error(error);
			goto fail;
		}
	}
	ANativeWindow_acquire(native_window);
	surface->window = native_window;
	surface_add(surface);
	return surface->handle;

fail:
	destroy_native(surface);
	surface_unref(surface);
	return EGL_NO_SURFACE;
}

EGLSurface bionic_eglCreatePlatformWindowSurface(EGLDisplay display, EGLConfig config, void *native_window, const EGLAttrib *attrib_list)
{
	size_t count = 0;
	while (attrib_list && attrib_list[count] != EGL_NONE)
		count += 2;
	EGLint *attribs = malloc((count + 1) * sizeof(*attribs));
	for (size_t i = 0; i < count; i++)
		attribs[i] = attrib_list[i];
	attribs[count] = EGL_NONE;
	EGLSurface surface = bionic_eglCreateWindowSurface(display, config, native_window, attribs);
	free(attribs);
	return surface;
}

EGLBoolean bionic_eglDestroySurface(EGLDisplay display, EGLSurface handle)
{
	// out of the table first: the host may give the handle to a new surface at once
	g_mutex_lock(&surfaces_lock);
	struct surface *surface = surfaces ? g_hash_table_lookup(surfaces, handle) : NULL;
	bool other_display = surface && surface->display != display;
	if (surface && !other_display)
		g_hash_table_remove(surfaces, handle);
	g_mutex_unlock(&surfaces_lock);
	if (other_display) {
		set_error(EGL_BAD_DISPLAY);
		return EGL_FALSE;
	}

	EGLBoolean result = eglDestroySurface(display, handle);
	if (!surface)
		return result;
	EGLint error = eglGetError();
	if (surface->copy_context)
		eglDestroyContext(display, surface->copy_context);
	destroy_native(surface);
	if (surface->window)
		ANativeWindow_release(surface->window);
	if (surface->widget)
		g_idle_add_full(G_PRIORITY_DEFAULT, end_surface, surface, NULL);
	else
		surface_unref(surface);
	if (result)
		return succeed();
	set_error(error);
	return EGL_FALSE;
}

EGLBoolean bionic_eglMakeCurrent(EGLDisplay display, EGLSurface draw, EGLSurface read, EGLContext context)
{
	EGLBoolean result = eglMakeCurrent(display, draw, read, context);
	if (!result || g_thread_self() != main_thread_id)
		return result;
	set_app_current(display, draw, read, context);
	struct surface *surface = surface_get(draw);
	if (surface) {
		if (surface->widget)
			restore_after_paint(surface->widget);
		surface_unref(surface);
	}
	return result;
}

EGLBoolean bionic_eglReleaseThread(void)
{
	if (g_thread_self() == main_thread_id)
		app_current.context = EGL_NO_CONTEXT;
	return eglReleaseThread();
}

void bionic_glBindFramebuffer(GLenum target, GLuint framebuffer)
{
	static void (*bind)(GLenum target, GLuint framebuffer);
	if (!bind)
		bind = (void (*)(GLenum, GLuint))eglGetProcAddress("glBindFramebuffer");
	bind(target, framebuffer);
}

static struct buffer *take_buffer(struct surface *surface)
{
	g_mutex_lock(&surface->mutex);
	struct buffer *buffer = surface->buffers;
	while (buffer && (buffer->busy || buffer->retired || buffer->width != surface->width || buffer->height != surface->height))
		buffer = buffer->next;
	if (!buffer) {
		buffer = calloc(1, sizeof(*buffer));
		buffer->surface = surface;
		buffer->width = surface->width;
		buffer->height = surface->height;
		buffer->next = surface->buffers;
		surface->buffers = buffer;
	}
	buffer->busy = true;
	g_mutex_unlock(&surface->mutex);
	return buffer;
}

// with copy_context current: its texture goes here, the rest on the main thread
static void retire_old_buffers(struct surface *surface)
{
	g_mutex_lock(&surface->mutex);
	for (struct buffer *buffer = surface->buffers; buffer; buffer = buffer->next) {
		if (buffer->busy || buffer->retired || (buffer->width == surface->width && buffer->height == surface->height))
			continue;
		glDeleteTextures(1, &buffer->texture);
		buffer->retired = true;
	}
	g_mutex_unlock(&surface->mutex);
}

/* After the copy, with copy_context current: the next frame has the window's size. A pbuffer's is fixed.
 * Mesa looks at the new size only after a swap of its own; the wl_surface has no role, so none is shown. */
static void follow_window(struct surface *surface)
{
	if (!surface->wl_egl_window)
		return;
	int width, height;
	window_size(surface->window, &width, &height);
	if (width <= 0 || height <= 0 || (width == surface->width && height == surface->height))
		return;
	wl_egl_window_resize(surface->wl_egl_window, width, height, 0, 0);
	eglSwapInterval(surface->display, 0); // or the swap waits for a frame callback that never comes
	eglSwapBuffers(surface->display, surface->handle);
	g_mutex_lock(&surface->mutex);
	surface->width = width;
	surface->height = height;
	g_mutex_unlock(&surface->mutex);
}

// with copy_context current on the surface
static bool copy_frame(struct surface *surface, struct buffer *buffer)
{
	if (!buffer->texture) {
		GLenum format = surface->opaque ? GL_RGB : GL_RGBA;
		glGenTextures(1, &buffer->texture);
		glBindTexture(GL_TEXTURE_2D, buffer->texture);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
		glTexImage2D(GL_TEXTURE_2D, 0, format, buffer->width, buffer->height, 0, format, GL_UNSIGNED_BYTE, NULL);
		buffer->image = eglCreateImage(surface->display, surface->copy_context, EGL_GL_TEXTURE_2D,
		                               (EGLClientBuffer)(uintptr_t)buffer->texture, NULL);
	}
	if (!buffer->image)
		return false;
	glBindTexture(GL_TEXTURE_2D, buffer->texture);
	glCopyTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 0, 0, buffer->width, buffer->height);
	if (buffer->fence) { // of a frame that a newer one replaced; keeps an unpaced app near the GPU
		fences.client_wait(surface->display, buffer->fence, 0, EGL_FOREVER_KHR);
		destroy_fence(buffer);
	}
	load_fences(surface->display);
	if (fences.create)
		buffer->fence = fences.create(surface->display, EGL_SYNC_FENCE_KHR, NULL);
	if (buffer->fence)
		glFlush(); // or GTK's context could wait for it for ever
	else
		glFinish();
	return glGetError() == GL_NO_ERROR;
}

static void wait_until_drawn(struct surface *surface)
{
	if (g_thread_self() == main_thread_id) // which draws
		return;
	gint64 end = g_get_monotonic_time() + DRAW_TIMEOUT_US;
	g_mutex_lock(&surface->mutex);
	while (surface->in_flight && surface->interval > 0)
		if (!g_cond_wait_until(&surface->drawn, &surface->mutex, end))
			break;
	g_mutex_unlock(&surface->mutex);
}

static void post_frame(struct surface *surface, struct buffer *buffer)
{
	g_mutex_lock(&surface->mutex);
	if (surface->pending)
		surface->pending->busy = false; // the newer frame takes its place
	surface->pending = buffer;
	surface->in_flight = true;
	bool schedule = !surface->show_scheduled;
	surface->show_scheduled = true;
	g_mutex_unlock(&surface->mutex);
	if (schedule) {
		g_atomic_int_inc(&surface->refcount);
		g_idle_add_full(G_PRIORITY_DEFAULT, show_frame, surface, NULL);
	}
}

// another thread may have destroyed a surface since: then the context stays without one, or none does
static bool make_app_current(EGLDisplay display, EGLSurface draw, EGLSurface read, EGLContext context)
{
	if (eglMakeCurrent(display, draw, read, context))
		return true;
	EGLint error = eglGetError();
	if (!eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, context)) {
		context = EGL_NO_CONTEXT;
		eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, context);
	}
	if (g_thread_self() == main_thread_id)
		set_app_current(display, EGL_NO_SURFACE, EGL_NO_SURFACE, context);
	set_error(error);
	return false;
}

static EGLBoolean swap_window(struct surface *surface)
{
	if (eglGetCurrentSurface(EGL_DRAW) != surface->handle) {
		set_error(EGL_BAD_SURFACE);
		return EGL_FALSE;
	}
	glFlush(); // the GPU works on this frame while the thread waits for the last one
	wait_until_drawn(surface);

	EGLContext context = eglGetCurrentContext();
	EGLSurface read = eglGetCurrentSurface(EGL_READ);
	struct buffer *buffer = take_buffer(surface);
	EGLBoolean current = eglMakeCurrent(surface->display, surface->handle, surface->handle, surface->copy_context);
	bool copied = current && copy_frame(surface, buffer);
	if (current) {
		retire_old_buffers(surface);
		follow_window(surface);
	}
	if (current)
		current = make_app_current(surface->display, surface->handle, read, context);
	if (current && copied) {
		post_frame(surface, buffer);
	} else {
		g_mutex_lock(&surface->mutex);
		buffer->busy = false;
		g_mutex_unlock(&surface->mutex);
	}
	if (current && !copied)
		set_error(EGL_BAD_ALLOC);
	return current && copied;
}

// true when the surface isn't one that the host's own swap shows
static bool swap(EGLDisplay display, EGLSurface handle, EGLBoolean *result)
{
	struct surface *surface = surface_get(handle);
	if (!surface)
		return false;
	bool ours = !surface->direct;
	if (ours && display != surface->display) {
		set_error(EGL_BAD_DISPLAY);
		*result = EGL_FALSE;
	} else if (ours) {
		*result = surface->window ? swap_window(surface) : succeed(); // a pbuffer's swap does nothing
	}
	surface_unref(surface);
	return ours;
}

EGLBoolean bionic_eglSwapBuffers(EGLDisplay display, EGLSurface surface)
{
	EGLBoolean result;
	return swap(display, surface, &result) ? result : eglSwapBuffers(display, surface);
}

static EGLBoolean swap_with_damage(const char *name, EGLDisplay display, EGLSurface surface, const EGLint *rects, EGLint n_rects)
{
	EGLBoolean result;
	if (swap(display, surface, &result))
		return result;
	PFNEGLSWAPBUFFERSWITHDAMAGEKHRPROC host = (PFNEGLSWAPBUFFERSWITHDAMAGEKHRPROC)eglGetProcAddress(name);
	return host ? host(display, surface, rects, n_rects) : eglSwapBuffers(display, surface);
}

EGLBoolean bionic_eglSwapBuffersWithDamageKHR(EGLDisplay display, EGLSurface surface, const EGLint *rects, EGLint n_rects)
{
	return swap_with_damage("eglSwapBuffersWithDamageKHR", display, surface, rects, n_rects);
}

EGLBoolean bionic_eglSwapBuffersWithDamageEXT(EGLDisplay display, EGLSurface surface, const EGLint *rects, EGLint n_rects)
{
	return swap_with_damage("eglSwapBuffersWithDamageEXT", display, surface, rects, n_rects);
}

EGLBoolean bionic_eglSwapInterval(EGLDisplay display, EGLint interval)
{
	EGLBoolean result = eglSwapInterval(display, interval);
	struct surface *surface = result ? surface_get(eglGetCurrentSurface(EGL_DRAW)) : NULL;
	if (surface) {
		g_mutex_lock(&surface->mutex);
		surface->interval = interval;
		g_mutex_unlock(&surface->mutex);
		surface_unref(surface);
	}
	return result;
}

// a frame is shown when GTK next draws, whatever its time
EGLBoolean bionic_eglPresentationTimeANDROID(EGLDisplay display, EGLSurface surface, EGLnsecsANDROID time)
{
	return succeed();
}

EGLImageKHR bionic_eglCreateImageKHR(EGLDisplay display, EGLContext context, EGLenum target, EGLClientBuffer buffer, const EGLint *attrib_list)
{
	size_t count = attrib_count(attrib_list);
	EGLAttrib *attribs = malloc((count + 1) * sizeof(*attribs));
	for (size_t i = 0; i < count; i++)
		attribs[i] = attrib_list[i];
	attribs[count] = EGL_NONE;
	EGLImageKHR image = eglCreateImage(display, context, target, buffer, attribs);
	free(attribs);
	return image;
}

EGLBoolean bionic_eglDestroyImageKHR(EGLDisplay display, EGLImageKHR image)
{
	return eglDestroyImage(display, image);
}

__eglMustCastToProperFunctionPointerType bionic_eglGetProcAddress(const char *name)
{
#define OVERRIDE(function) {#function, (__eglMustCastToProperFunctionPointerType)bionic_##function}
	static const struct {
		const char *name;
		__eglMustCastToProperFunctionPointerType function;
	} overrides[] = {
		OVERRIDE(eglChooseConfig),
		OVERRIDE(eglCreateContext),
		OVERRIDE(eglCreateImageKHR),
		OVERRIDE(eglCreatePbufferSurface),
		OVERRIDE(eglCreatePlatformWindowSurface),
		OVERRIDE(eglCreateWindowSurface),
		OVERRIDE(eglDestroyImageKHR),
		OVERRIDE(eglDestroySurface),
		OVERRIDE(eglGetDisplay),
		OVERRIDE(eglGetError),
		OVERRIDE(eglGetPlatformDisplay),
		OVERRIDE(eglGetProcAddress),
		OVERRIDE(eglMakeCurrent),
		OVERRIDE(eglPresentationTimeANDROID),
		OVERRIDE(eglReleaseThread),
		OVERRIDE(eglSwapBuffers),
		OVERRIDE(eglSwapBuffersWithDamageEXT),
		OVERRIDE(eglSwapBuffersWithDamageKHR),
		OVERRIDE(eglSwapInterval),
		OVERRIDE(eglTerminate),
		OVERRIDE(glBindFramebuffer),
	};
#undef OVERRIDE
	for (size_t i = 0; i < G_N_ELEMENTS(overrides); i++)
		if (!strcmp(name, overrides[i].name))
			return overrides[i].function;
	return eglGetProcAddress(name);
}
