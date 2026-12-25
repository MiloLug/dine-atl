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
	EGLNativeWindowType egl_window;
	GtkWidget *surface_view_widget;
	struct wl_display *wayland_display;
	struct wl_surface *wayland_surface;
	Display *x11_display;
	gulong resize_handler;
	int refcount;
	int width; // at creation
	int height;
	int buffer_width; // g_atomic_int; ANativeWindow_setBuffersGeometry's, 0: the window's
	int buffer_height;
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
