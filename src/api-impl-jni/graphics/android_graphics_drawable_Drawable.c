/* SPDX-License-Identifier: MIT */
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"
#include "src/shared/test_hooks.h"
#include "src/slots/gfx.h"

#include "java_paintable.h"
#include "jni_calls.h"

struct _JavaPaintable {
	GObject parent_instance;
	jweak drawable;
};

/* GTK calls from the thread's base JNI frame, so each callback works in a frame of its own. NULL,
 * and no frame: the Drawable was collected. */
static jobject enter_drawable(JNIEnv *env, GdkPaintable *paintable)
{
	(*env)->PushLocalFrame(env, 8);
	jobject drawable = (*env)->NewLocalRef(env, JAVA_PAINTABLE(paintable)->drawable);
	if (!drawable)
		(*env)->PopLocalFrame(env, NULL);
	return drawable;
}

static void leave_drawable(JNIEnv *env)
{
	exit_on_exception(env);
	(*env)->PopLocalFrame(env, NULL);
}

static void java_paintable_snapshot(GdkPaintable *paintable, GdkSnapshot *snapshot, double width, double height)
{
	JNIEnv *env = get_jni_env();
	jobject drawable = enter_drawable(env, paintable);
	if (!drawable)
		return;
	struct gfx_canvas *canvas = (struct gfx_canvas *)snapshot;
	gfx_canvas_save(canvas);
	jobject java_canvas = jc_ATLCanvas_new(env, _INTPTR(canvas), width, height);
	exit_on_exception(env);
	jc_Drawable_setBounds(env, drawable, 0, 0, width, height);
	exit_on_exception(env);
	jc_Drawable_draw(env, drawable, java_canvas);
	leave_drawable(env);
	gfx_canvas_restore(canvas);
}

static int intrinsic_size(GdkPaintable *paintable, jint (*get)(JNIEnv *env, jobject drawable))
{
	JNIEnv *env = get_jni_env();
	jobject drawable = enter_drawable(env, paintable);
	if (!drawable)
		return 0;
	jint size = get(env, drawable);
	leave_drawable(env);
	return MAX(size, 0);
}

static jint intrinsic_width(JNIEnv *env, jobject drawable)
{
	return jc_Drawable_getIntrinsicWidth(env, drawable);
}

static jint intrinsic_height(JNIEnv *env, jobject drawable)
{
	return jc_Drawable_getIntrinsicHeight(env, drawable);
}

static int java_paintable_get_intrinsic_width(GdkPaintable *paintable)
{
	return intrinsic_size(paintable, intrinsic_width);
}

static int java_paintable_get_intrinsic_height(GdkPaintable *paintable)
{
	return intrinsic_size(paintable, intrinsic_height);
}

static void java_paintable_paintable_init(GdkPaintableInterface *iface)
{
	iface->snapshot = java_paintable_snapshot;
	iface->get_intrinsic_width = java_paintable_get_intrinsic_width;
	iface->get_intrinsic_height = java_paintable_get_intrinsic_height;
}

G_DEFINE_TYPE_WITH_CODE(JavaPaintable, java_paintable, G_TYPE_OBJECT,
                        G_IMPLEMENT_INTERFACE(GDK_TYPE_PAINTABLE, java_paintable_paintable_init))

static void java_paintable_finalize(GObject *object)
{
	JNIEnv *env = get_jni_env();
	_WEAK_UNREF(JAVA_PAINTABLE(object)->drawable);
	atl_test_drawable_freed(G_OBJECT_TYPE_NAME(object));
	G_OBJECT_CLASS(java_paintable_parent_class)->finalize(object);
}

static void java_paintable_class_init(JavaPaintableClass *class)
{
	G_OBJECT_CLASS(class)->finalize = java_paintable_finalize;
}

static void java_paintable_init(JavaPaintable *paintable)
{
}

GdkPaintable *java_paintable_new(jweak drawable)
{
	JavaPaintable *paintable = g_object_new(java_paintable_get_type(), NULL);
	paintable->drawable = drawable;
	return GDK_PAINTABLE(paintable);
}
