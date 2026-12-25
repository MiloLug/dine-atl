/* SPDX-License-Identifier: MIT */
#ifndef JAVA_PAINTABLE_H
#define JAVA_PAINTABLE_H

#include <gdk/gdk.h>
#include <jni.h>

/* A GdkPaintable that calls a Java Drawable's draw(). */
G_DECLARE_FINAL_TYPE(JavaPaintable, java_paintable, JAVA, PAINTABLE, GObject)

/* Takes the weak global reference. */
GdkPaintable *java_paintable_new(jweak drawable);

#endif
