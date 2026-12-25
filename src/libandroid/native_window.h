// SPDX-License-Identifier: MIT
#ifndef NATIVE_WINDOW_H
#define NATIVE_WINDOW_H

#include <EGL/egl.h>
#include <GL/gl.h>
#include <X11/Xlib.h>
#include <gtk/gtk.h>
#include <jni.h>

struct wl_display;
struct wl_surface;

/** The window behind an android.view.Surface. EGL draws into `egl_window` with ATL_DIRECT_EGL,
 * else into textures that `surface_view_widget` shows. */
struct ANativeWindow {
	int refcount; // g_atomic_int: ANativeWindow_acquire, _release

	GtkWidget *surface_view_widget; // a SurfaceViewWidget, held
	gulong resize_handler;          // of the widget's "resize"

	int width, height;               // px at creation
	int buffer_width, buffer_height; // g_atomic_int: ANativeWindow_setBuffersGeometry's, 0 for the window's size

	// with ATL_DIRECT_EGL only
	EGLNativeWindowType egl_window; // a wl_egl_window or an X11 window
	struct wl_display *wayland_display;
	struct wl_surface *wayland_surface; // the subsurface
	Display *x11_display;
};

struct ANativeWindow *ANativeWindow_fromSurface(JNIEnv *env, jobject surface);
void ANativeWindow_acquire(struct ANativeWindow *native_window);
void ANativeWindow_release(struct ANativeWindow *native_window);

EGLDisplay bionic_eglGetDisplay(NativeDisplayType native_display);
EGLSurface bionic_eglCreateWindowSurface(EGLDisplay display, EGLConfig config, struct ANativeWindow *native_window, EGLint const *attrib_list);
EGLBoolean bionic_eglDestroySurface(EGLDisplay display, EGLSurface surface);
EGLBoolean bionic_eglMakeCurrent(EGLDisplay display, EGLSurface draw, EGLSurface read, EGLContext context);
EGLBoolean bionic_eglSwapBuffers(EGLDisplay display, EGLSurface surface);
void bionic_glBindFramebuffer(GLenum target, GLuint framebuffer);

#endif
