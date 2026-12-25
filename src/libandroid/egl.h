/* SPDX-License-Identifier: MIT */
#ifndef LIBANDROID_EGL_H
#define LIBANDROID_EGL_H

#include <EGL/egl.h>
#include <EGL/eglext.h>

/* egl.c's functions that native_window.h doesn't declare. Each has the prototype of the one without
 * the prefix; app libraries reach it by the prefix. */
EGLint bionic_eglGetError(void);
EGLDisplay bionic_eglGetPlatformDisplay(EGLenum platform, void *native_display, const EGLAttrib *attrib_list);
EGLSurface bionic_eglCreatePlatformWindowSurface(EGLDisplay display, EGLConfig config, void *native_window, const EGLAttrib *attrib_list);
EGLBoolean bionic_eglReleaseThread(void);
EGLBoolean bionic_eglTerminate(EGLDisplay display);
EGLBoolean bionic_eglChooseConfig(EGLDisplay display, const EGLint *attrib_list, EGLConfig *configs, EGLint config_size, EGLint *num_config);
EGLContext bionic_eglCreateContext(EGLDisplay display, EGLConfig config, EGLContext share_context, const EGLint *attrib_list);
EGLSurface bionic_eglCreatePbufferSurface(EGLDisplay display, EGLConfig config, const EGLint *attrib_list);
EGLBoolean bionic_eglSwapInterval(EGLDisplay display, EGLint interval);
EGLBoolean bionic_eglSwapBuffersWithDamageKHR(EGLDisplay display, EGLSurface surface, const EGLint *rects, EGLint n_rects);
EGLBoolean bionic_eglSwapBuffersWithDamageEXT(EGLDisplay display, EGLSurface surface, const EGLint *rects, EGLint n_rects);
EGLBoolean bionic_eglPresentationTimeANDROID(EGLDisplay display, EGLSurface surface, EGLnsecsANDROID time);
EGLImageKHR bionic_eglCreateImageKHR(EGLDisplay display, EGLContext context, EGLenum target, EGLClientBuffer buffer, const EGLint *attrib_list);
EGLBoolean bionic_eglDestroyImageKHR(EGLDisplay display, EGLImageKHR image);
__eglMustCastToProperFunctionPointerType bionic_eglGetProcAddress(const char *name);

#endif
