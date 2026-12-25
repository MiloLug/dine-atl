/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>
#include <stdlib.h>

#include "../defines.h"
#include "../gtk_util.h"
#include "WrapperWidget.h"
#include "android_view_SurfaceView.h"
#include "jni_calls.h"
#include "src/shared/view.h"
#include "src/slots/gfx.h"
#include "src/slots/ui.h"

#include "../generated_headers/android_view_SurfaceView.h"

G_DEFINE_FINAL_TYPE(SurfaceViewWidget, surface_view_widget, GTK_TYPE_WIDGET)

extern GThread *main_thread_id; // backends/loop/glib/loop.c

#define DRAW_TIMEOUT_US (100 * G_TIME_SPAN_MILLISECOND) // egl.c's

static guint resize_signal;

/* The view's node: scales the surface's widget, which has a fixed size if the app asked for one, to the
 * view, and draws what the view itself draws above it. */

G_DECLARE_FINAL_TYPE(SurfaceNode, surface_node, ATL, SURFACE_NODE, GtkWidget)

struct _SurfaceNode {
	GtkWidget parent_instance;
	GtkWidget *surface;
	int fixed_width, fixed_height; // 0: the view's
	bool draws;
};

G_DEFINE_FINAL_TYPE(SurfaceNode, surface_node, GTK_TYPE_WIDGET)

static bool direct_egl(void)
{
	return getenv("ATL_DIRECT_EGL") != NULL;
}

// GTK warns about a child it allocates unmeasured
static void surface_view_widget_measure(GtkWidget *widget, GtkOrientation orientation, int for_size,
                                        int *minimum, int *natural, int *minimum_baseline, int *natural_baseline)
{
	gtk_widget_measure(SURFACE_VIEW_WIDGET(widget)->offload, orientation, -1, NULL, NULL, NULL, NULL);
	*minimum = *natural = 0;
}

static void surface_view_widget_size_allocate(GtkWidget *widget, int width, int height, int baseline)
{
	gtk_widget_allocate(SURFACE_VIEW_WIDGET(widget)->offload, width, height, -1, NULL);
	if (!gtk_widget_get_realized(widget))
		return;
	g_signal_emit(widget, resize_signal, 0, width, height);

	GtkWidget *node = gtk_widget_get_parent(widget);
	GtkWidget *wrapper = node ? gtk_widget_get_parent(node) : NULL;
	if (!wrapper)
		return;
	JNIEnv *env = get_jni_env();
	jobject view = (*env)->NewLocalRef(env, WRAPPER_WIDGET(wrapper)->jobj);
	if (!view)
		return;
	jc_SurfaceView_surfaceSized(env, view, width, height);
	exit_on_exception(env);
	(*env)->DeleteLocalRef(env, view);
}

// GTK would keep the size of a subtree that comes back into a window without allocating it
static void surface_view_widget_realize(GtkWidget *widget)
{
	GTK_WIDGET_CLASS(surface_view_widget_parent_class)->realize(widget);
	gtk_widget_queue_allocate(widget);
}

static gboolean show_posted(gpointer data);

// with canvas_mutex held
static void schedule_show(SurfaceViewWidget *self)
{
	if (self->show_scheduled)
		return;
	self->show_scheduled = TRUE;
	g_idle_add_full(G_PRIORITY_DEFAULT, show_posted, g_object_ref(self), NULL);
}

static void canvas_drawn(SurfaceViewWidget *self)
{
	g_mutex_lock(&self->canvas_mutex);
	self->in_flight = FALSE;
	if (self->posted)
		schedule_show(self);
	g_mutex_unlock(&self->canvas_mutex);
}

static void surface_view_widget_snapshot(GtkWidget *widget, GtkSnapshot *snapshot)
{
	SurfaceViewWidget *self = SURFACE_VIEW_WIDGET(widget);
	int width = gtk_widget_get_width(widget), height = gtk_widget_get_height(widget);
	if (direct_egl()) {
		// a hole in what is drawn so far: the native surface is below the window
		graphene_rect_t bounds = GRAPHENE_RECT_INIT(0, 0, width, height);
		gtk_snapshot_push_composite(snapshot, GSK_PORTER_DUFF_CLEAR);
		gtk_snapshot_append_color(snapshot, &(GdkRGBA){0, 0, 0, 1}, &bounds);
		gtk_snapshot_pop(snapshot);
		gtk_snapshot_append_color(snapshot, &(GdkRGBA){0, 0, 0, 1}, &bounds);
		gtk_snapshot_pop(snapshot);
	} else {
		gtk_snapshot_save(snapshot);
		if (self->needs_flip) {
			gtk_snapshot_translate(snapshot, &GRAPHENE_POINT_INIT(0, height));
			gtk_snapshot_scale(snapshot, 1, -1);
		}
		gtk_widget_snapshot_child(widget, self->offload, snapshot);
		gtk_snapshot_restore(snapshot);
	}
	void (*callback)(SurfaceViewWidget *) = self->frame_callback;
	self->frame_callback = NULL;
	if (callback)
		callback(self);
	canvas_drawn(self);
}

static void surface_view_widget_dispose(GObject *object)
{
	SurfaceViewWidget *self = SURFACE_VIEW_WIDGET(object);
	g_clear_pointer(&self->offload, gtk_widget_unparent);
	g_clear_object(&self->texture);
	g_clear_object(&self->posted);
	G_OBJECT_CLASS(surface_view_widget_parent_class)->dispose(object);
}

static void surface_view_widget_finalize(GObject *object)
{
	SurfaceViewWidget *self = SURFACE_VIEW_WIDGET(object);
	g_mutex_clear(&self->canvas_mutex);
	g_cond_clear(&self->canvas_taken);
	G_OBJECT_CLASS(surface_view_widget_parent_class)->finalize(object);
}

static void surface_view_widget_class_init(SurfaceViewWidgetClass *class)
{
	GObjectClass *object_class = G_OBJECT_CLASS(class);
	object_class->dispose = surface_view_widget_dispose;
	object_class->finalize = surface_view_widget_finalize;

	GtkWidgetClass *widget_class = GTK_WIDGET_CLASS(class);
	widget_class->realize = surface_view_widget_realize;
	widget_class->size_allocate = surface_view_widget_size_allocate;
	widget_class->measure = surface_view_widget_measure;
	widget_class->snapshot = surface_view_widget_snapshot;

	resize_signal = g_signal_new("resize", G_TYPE_FROM_CLASS(class), G_SIGNAL_RUN_LAST, 0, NULL, NULL, NULL,
	                             G_TYPE_NONE, 2, G_TYPE_INT, G_TYPE_INT);
}

static void surface_view_widget_init(SurfaceViewWidget *self)
{
	g_mutex_init(&self->canvas_mutex);
	g_cond_init(&self->canvas_taken);
	self->picture = gtk_picture_new();
	gtk_picture_set_content_fit(GTK_PICTURE(self->picture), GTK_CONTENT_FIT_FILL);
	self->offload = gtk_graphics_offload_new(self->picture);
	gtk_widget_set_parent(self->offload, GTK_WIDGET(self));
}

static void show(SurfaceViewWidget *self, GdkPaintable *paintable, gboolean needs_flip)
{
	self->needs_flip = needs_flip;
	gtk_picture_set_paintable(GTK_PICTURE(self->picture), paintable);
	gtk_widget_queue_draw(GTK_WIDGET(self));
}

void surface_view_widget_set_texture(SurfaceViewWidget *self, GdkTexture *texture, gboolean needs_flip)
{
	GdkTexture *last = self->texture;
	self->texture = texture;
	show(self, GDK_PAINTABLE(texture), needs_flip);
	g_clear_object(&last);
}

static void surface_node_measure(GtkWidget *widget, GtkOrientation orientation, int for_size,
                                 int *minimum, int *natural, int *minimum_baseline, int *natural_baseline)
{
	SurfaceNode *self = ATL_SURFACE_NODE(widget);
	gtk_widget_measure(self->surface, orientation, -1, NULL, NULL, NULL, NULL);
	*minimum = 0;
	*natural = orientation == GTK_ORIENTATION_HORIZONTAL ? self->fixed_width : self->fixed_height;
}

static void surface_node_size_allocate(GtkWidget *widget, int width, int height, int baseline)
{
	SurfaceNode *self = ATL_SURFACE_NODE(widget);
	int surface_width = width, surface_height = height;
	GskTransform *transform = NULL;
	if (width > 0 && height > 0 && (self->fixed_width || self->fixed_height)) {
		surface_width = self->fixed_width ?: width;
		surface_height = self->fixed_height ?: height;
		transform = gsk_transform_scale(NULL, (float)width / surface_width, (float)height / surface_height);
	}
	gtk_widget_allocate(self->surface, surface_width, surface_height, -1, transform);
}

static void draw_view(SurfaceNode *self, GtkSnapshot *snapshot)
{
	GtkWidget *widget = GTK_WIDGET(self);
	JNIEnv *env = get_jni_env();
	jobject view = (*env)->NewLocalRef(env, WRAPPER_WIDGET(gtk_widget_get_parent(widget))->jobj);
	if (!view)
		return;
	struct gfx_canvas *canvas = (struct gfx_canvas *)snapshot;
	gtk_snapshot_push_isolation(snapshot, GSK_ISOLATION_BACKGROUND);
	gfx_canvas_save(canvas);
	jobject java_canvas = jc_ATLCanvas_new(env, _INTPTR(canvas), gtk_widget_get_width(widget), gtk_widget_get_height(widget));
	jc_View_draw(env, view, java_canvas);
	exit_on_exception(env);
	gfx_canvas_restore(canvas);
	gtk_snapshot_pop(snapshot);
	(*env)->DeleteLocalRef(env, java_canvas);
	(*env)->DeleteLocalRef(env, view);
}

static void surface_node_snapshot(GtkWidget *widget, GtkSnapshot *snapshot)
{
	SurfaceNode *self = ATL_SURFACE_NODE(widget);
	gtk_widget_snapshot_child(widget, self->surface, snapshot);
	if (self->draws)
		draw_view(self, snapshot);
}

static void surface_node_dispose(GObject *object)
{
	g_clear_pointer(&ATL_SURFACE_NODE(object)->surface, gtk_widget_unparent);
	G_OBJECT_CLASS(surface_node_parent_class)->dispose(object);
}

static void surface_node_class_init(SurfaceNodeClass *class)
{
	GObjectClass *object_class = G_OBJECT_CLASS(class);
	object_class->dispose = surface_node_dispose;

	GtkWidgetClass *widget_class = GTK_WIDGET_CLASS(class);
	widget_class->size_allocate = surface_node_size_allocate;
	widget_class->measure = surface_node_measure;
	widget_class->snapshot = surface_node_snapshot;
}

static void surface_node_init(SurfaceNode *self)
{
	self->surface = g_object_new(surface_view_widget_get_type(), NULL);
	gtk_widget_set_parent(self->surface, GTK_WIDGET(self));
}

// as ui_view_new, whose nodes ui_view_free takes too
JNIEXPORT jlong JNICALL Java_android_view_SurfaceView_native_1constructor(JNIEnv *env, jobject this, jobject context, jobject attrs)
{
	WrapperWidget *wrapper = WRAPPER_WIDGET(g_object_ref(wrapper_widget_new()));
	GtkWidget *node = g_object_new(surface_node_get_type(), NULL);
	wrapper_widget_set_child(wrapper, node);
	struct ui_view_traits traits;
	atl_view_traits_get(env, this, &traits);
	// games override onDraw for a call of their own; the node calls it once the view asks to be drawn
	traits.draws = false;
	wrapper_widget_setup(wrapper, (struct atl_ref *)_WEAK_REF(this), &traits);
	view_attach_motion_controllers(wrapper, &traits);
	char *name = atl_view_class_name(env, this);
	gtk_widget_set_name(node, name);
	free(name);
	return _INTPTR(node);
}

JNIEXPORT void JNICALL Java_android_view_SurfaceView_native_1setDraws(JNIEnv *env, jobject this, jlong widget, jboolean draws)
{
	ATL_SURFACE_NODE(_PTR(widget))->draws = draws;
	gtk_widget_queue_draw(GTK_WIDGET(_PTR(widget)));
}

JNIEXPORT void JNICALL Java_android_view_SurfaceView_native_1setFixedSize(JNIEnv *env, jobject this, jlong widget, jint width, jint height)
{
	SurfaceNode *node = ATL_SURFACE_NODE(_PTR(widget));
	node->fixed_width = MAX(width, 0);
	node->fixed_height = MAX(height, 0);
	atl_safe_gtk_widget_queue_allocate(GTK_WIDGET(node));
}

JNIEXPORT void JNICALL Java_android_view_SurfaceView_native_1setTranslucent(JNIEnv *env, jobject this, jlong widget, jboolean translucent)
{
	g_atomic_int_set(&SURFACE_VIEW_WIDGET(ATL_SURFACE_NODE(_PTR(widget))->surface)->translucent, translucent);
}

/* The canvas, on any thread. As with Android's buffer queue, an app draws one picture ahead: a posted one
 * waits for the draw of the one before, and its thread with it. */

JNIEXPORT jlong JNICALL Java_android_view_SurfaceView_native_1createSnapshot(JNIEnv *env, jobject this, jboolean opaque, jint width, jint height)
{
	struct gfx_canvas *canvas = gfx_canvas_new();
	if (opaque)
		gtk_snapshot_append_color(GTK_SNAPSHOT(canvas), &(GdkRGBA){0, 0, 0, 1}, &GRAPHENE_RECT_INIT(0, 0, width, height));
	gtk_snapshot_push_isolation(GTK_SNAPSHOT(canvas), GSK_ISOLATION_BACKGROUND); // else CLEAR clears the window too
	gfx_canvas_save(canvas);
	return _INTPTR(canvas);
}

static gboolean show_posted(gpointer data)
{
	SurfaceViewWidget *self = data;
	g_mutex_lock(&self->canvas_mutex);
	GdkPaintable *paintable = g_steal_pointer(&self->posted);
	self->show_scheduled = FALSE;
	if (paintable)
		self->in_flight = TRUE;
	g_cond_broadcast(&self->canvas_taken);
	g_mutex_unlock(&self->canvas_mutex);
	if (paintable) {
		show(self, paintable, FALSE);
		g_object_unref(paintable);
		g_clear_object(&self->texture);
	}
	g_object_unref(self);
	return G_SOURCE_REMOVE;
}

static SurfaceViewWidget *surface_of(jlong widget)
{
	return SURFACE_VIEW_WIDGET(ATL_SURFACE_NODE(_PTR(widget))->surface);
}

JNIEXPORT void JNICALL Java_android_view_SurfaceView_native_1postSnapshot(JNIEnv *env, jobject this, jlong widget, jlong canvas, jint width, jint height)
{
	SurfaceViewWidget *surface = surface_of(widget);
	gfx_canvas_restore(_PTR(canvas));
	gtk_snapshot_pop(GTK_SNAPSHOT(_PTR(canvas)));
	GdkPaintable *paintable = gtk_snapshot_free_to_paintable(GTK_SNAPSHOT(_PTR(canvas)), &GRAPHENE_SIZE_INIT(width, height));
	g_mutex_lock(&surface->canvas_mutex);
	GdkPaintable *replaced = surface->posted;
	surface->posted = paintable;
	if (!surface->in_flight || g_thread_self() == main_thread_id)
		schedule_show(surface);
	g_mutex_unlock(&surface->canvas_mutex);
	g_clear_object(&replaced);
}

JNIEXPORT void JNICALL Java_android_view_SurfaceView_native_1waitForDraw(JNIEnv *env, jobject this, jlong widget)
{
	if (g_thread_self() == main_thread_id) // which draws
		return;
	SurfaceViewWidget *surface = surface_of(widget);
	gint64 end = g_get_monotonic_time() + DRAW_TIMEOUT_US;
	g_mutex_lock(&surface->canvas_mutex);
	while (surface->canvas_active && surface->posted) {
		if (!g_cond_wait_until(&surface->canvas_taken, &surface->canvas_mutex, end)) {
			if (surface->posted) // a hidden widget: the newer picture takes the undrawn one's place
				schedule_show(surface);
			break;
		}
	}
	g_mutex_unlock(&surface->canvas_mutex);
}

JNIEXPORT void JNICALL Java_android_view_SurfaceView_native_1setCanvasActive(JNIEnv *env, jobject this, jlong widget, jboolean active)
{
	SurfaceViewWidget *surface = surface_of(widget);
	g_mutex_lock(&surface->canvas_mutex);
	surface->canvas_active = active;
	surface->in_flight = FALSE; // the widget may have been hidden before its draw
	if (surface->posted)
		schedule_show(surface);
	g_cond_broadcast(&surface->canvas_taken);
	g_mutex_unlock(&surface->canvas_mutex);
}
