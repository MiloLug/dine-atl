/* SPDX-License-Identifier: MIT */
/* A redraw asked for deep in a tree of views that draw through Java (view.c, WrapperWidget.c) paints again,
 * and draws each view once. Java is a fake: a view's jobject is a struct view. */

#include <gtk/gtk.h>
#include <stdarg.h>
#include <stdio.h>

#include "jni_calls.h"
#include "src/api-impl-jni/views/AndroidLayout.h"
#include "src/api-impl-jni/widgets/WrapperWidget.h"
#include "src/shared/upcall.h"
#include "src/shared/view.h"
#include "src/slots/gfx.h"
#include "src/slots/ui.h"

#define SIZE    40
#define TIMEOUT (5 * G_TIME_SPAN_SECOND)

static int failed;
#define CHECK(condition) do { \
		if (!(condition)) { \
			printf("%s:%d: %s\n", __FILE__, __LINE__, #condition); \
			failed = 1; \
		} \
	} while (0)

enum draws {
	BY_GTK,       // the class overrides no draw method
	ALL_CHILDREN, // dispatchDraw
	EACH_CHILD,   // a drawChild each
};

struct view {
	struct ui_view *node;
	enum draws draws;
	struct view *children[2];
	int n_children;
	int painted;
	bool hidden; // its EACH_CHILD parent leaves it out
};

// a widget of GTK's own

#define LEAF_COLOR "rgb(255,0,128)"

typedef GtkWidget Leaf;
typedef GtkWidgetClass LeafClass;
G_DEFINE_TYPE(Leaf, leaf, GTK_TYPE_WIDGET)

static void leaf_snapshot(GtkWidget *widget, GtkSnapshot *snapshot)
{
	GdkRGBA color;
	gdk_rgba_parse(&color, LEAF_COLOR);
	gtk_snapshot_append_color(snapshot, &color, &GRAPHENE_RECT_INIT(0, 0, SIZE, SIZE));
	((struct view *)g_object_get_data(G_OBJECT(widget), "view"))->painted++;
}

static void leaf_class_init(LeafClass *class)
{
	class->snapshot = leaf_snapshot;
}

static void leaf_init(Leaf *self) {}

// Java

void *jcrt_find_member(JNIEnv *env, int member) { return (void *)(intptr_t)(member + 1); }
jclass jcrt_find_class(JNIEnv *env, int class_id) { return NULL; }
bool jcrt_overrides(JNIEnv *env, jobject object, int member) { return false; }

static jobject same_ref(JNIEnv *env, jobject object) { return object; }
static void drop_ref(JNIEnv *env, jobject object) {}
static jint call_int(JNIEnv *env, jobject object, jmethodID method, ...) { return 0; }

static void call_void(JNIEnv *env, jobject object, jmethodID method, ...)
{
	if (method != jcrt_find_member(env, JC_View_atlDraw))
		return;
	va_list args;
	va_start(args, method);
	struct gfx_canvas *canvas = (void *)(intptr_t)va_arg(args, jlong);
	va_end(args);
	struct view *view = (struct view *)object;
	view->painted++;
	if (view->draws == ALL_CHILDREN)
		ui_view_draw_children(view->node, canvas);
	for (int i = 0; view->draws == EACH_CHILD && i < view->n_children; i++) {
		if (!view->children[i]->hidden)
			ui_view_draw_child(view->node, view->children[i]->node, canvas);
	}
}

static const struct JNINativeInterface_ functions = {
	.NewLocalRef = same_ref,
	.DeleteLocalRef = drop_ref,
	.CallVoidMethod = call_void,
	.CallIntMethod = call_int,
};
static JNIEnv env = &functions;

JNIEnv *get_jni_env(void) { return &env; }
void exit_on_exception(JNIEnv *env) {}
struct atl_ref *atl_ref_dup(struct atl_ref *ref) { return ref; }
void atl_ref_free(struct atl_ref *ref) {}

void atl_view_traits_get(JNIEnv *env, jobject view, struct ui_view_traits *traits) {}
void atl_upcall_view_compute_scroll(struct atl_ref *view) {}
void atl_upcall_view_measure(struct atl_ref *view, int width_spec, int height_spec) {}
int atl_upcall_view_get_measured(struct atl_ref *view, bool height) { return SIZE; }
int atl_upcall_view_get_suggested_min(struct atl_ref *view, bool height) { return 0; }
void atl_upcall_view_get_old_specs(struct atl_ref *view, int *width_spec, int *height_spec) { *width_spec = *height_spec = -1; }

void atl_upcall_view_layout(struct atl_ref *ref, int width, int height)
{
	struct view *view = (struct view *)ref;
	for (int i = 0; i < view->n_children; i++)
		ui_view_layout(view->children[i]->node, 0, 0, SIZE, SIZE, 0, 0, true);
}

// the rest of the backend

struct atl_app *host_app;

void gfx_canvas_save(struct gfx_canvas *canvas) { gtk_snapshot_save(GTK_SNAPSHOT(canvas)); }
void gfx_canvas_restore(struct gfx_canvas *canvas) { gtk_snapshot_restore(GTK_SNAPSHOT(canvas)); }
void view_attach_motion_controllers(WrapperWidget *wrapper, const struct ui_view_traits *traits) {}
void button_set_has_background(GtkWidget *handle, bool has_background) {}

static void group(struct view *view, enum draws draws)
{
	*view = (struct view){.draws = draws};
	view->node = ui_view_new((struct atl_ref *)view, "group", &(struct ui_view_traits){.draws = draws != BY_GTK});
}

static void leaf(struct view *view)
{
	*view = (struct view){0};
	GtkWidget *wrapper = g_object_ref(wrapper_widget_new());
	GtkWidget *node = g_object_new(leaf_get_type(), NULL);
	g_object_set_data(G_OBJECT(node), "view", view);
	wrapper_widget_set_child(WRAPPER_WIDGET(wrapper), node);
	wrapper_widget_setup(WRAPPER_WIDGET(wrapper), (struct atl_ref *)view, &(struct ui_view_traits){0});
	view->node = (struct ui_view *)node;
}

static void add(struct view *parent, struct view *child)
{
	ui_view_add_child(parent->node, child->node, parent->n_children);
	parent->children[parent->n_children++] = child;
}

static void settle(void)
{
	for (gint64 end = g_get_monotonic_time() + 200 * G_TIME_SPAN_MILLISECOND; g_get_monotonic_time() < end; g_usleep(1000))
		while (g_main_context_iteration(NULL, FALSE)) {
		}
}

static bool paints_again(const struct view *view, int painted)
{
	for (gint64 end = g_get_monotonic_time() + TIMEOUT; view->painted == painted && g_get_monotonic_time() < end; g_usleep(1000))
		while (g_main_context_iteration(NULL, FALSE)) {
		}
	return view->painted > painted;
}

static GtkWidget *wrapper_of(struct view *view)
{
	return gtk_widget_get_parent(GTK_WIDGET(view->node));
}

// by visits: a second draw appends the same cached node again
static int leaves_in(GskRenderNode *node)
{
	GdkRGBA color;
	gdk_rgba_parse(&color, LEAF_COLOR);
	if (gsk_render_node_get_node_type(node) == GSK_COLOR_NODE)
		return gdk_rgba_equal(gsk_color_node_get_color(node), &color);
	gsize n_children = 0;
	GskRenderNode **children = gsk_render_node_get_children(node, &n_children);
	int n = 0;
	for (gsize i = 0; i < n_children; i++)
		n += leaves_in(children[i]);
	return n;
}

static int leaves_shown(struct view *root)
{
	GdkPaintable *paintable = gtk_widget_paintable_new(wrapper_of(root));
	GtkSnapshot *snapshot = gtk_snapshot_new();
	gdk_paintable_snapshot(paintable, snapshot, SIZE, SIZE);
	GskRenderNode *node = gtk_snapshot_free_to_node(snapshot);
	g_object_unref(paintable);
	if (!node)
		return 0;
	int n = leaves_in(node);
	gsk_render_node_unref(node);
	return n;
}

static GtkWidget *window;

static void show(struct view *root)
{
	window = gtk_window_new();
	gtk_window_set_child(GTK_WINDOW(window), wrapper_of(root));
	gtk_window_present(GTK_WINDOW(window));
	CHECK(paints_again(root, 0));
	settle();
}

// twice: the first redraw may be the one that sets a flag for good
static void check_redraws(struct view *root, struct view *leaf, int shown)
{
	for (int i = 0; i < 2; i++) {
		int painted = root->painted, leaf_painted = leaf->painted;
		gtk_widget_queue_draw(GTK_WIDGET(leaf->node));
		CHECK(paints_again(root, painted));
		CHECK(leaf->painted == leaf_painted + 1);
		settle();
		CHECK(root->painted == painted + 1); // the drawing asked for no other
	}
	CHECK(leaves_shown(root) == shown);
}

static void test_grandchild(enum draws outer, enum draws inner)
{
	struct view root, middle, end;
	group(&root, outer);
	group(&middle, inner);
	leaf(&end);
	add(&root, &middle);
	add(&middle, &end);
	show(&root);
	check_redraws(&root, &end, 1);

	// a redraw of the wrapper alone, as for a new alpha, still shows the children
	int painted = root.painted;
	gtk_widget_queue_draw(wrapper_of(&root));
	CHECK(paints_again(&root, painted));
	CHECK(leaves_shown(&root) == 1);
	gtk_window_destroy(GTK_WINDOW(window));
	settle();
}

static void test_child_left_out(void)
{
	struct view root, first, second;
	group(&root, EACH_CHILD);
	leaf(&first);
	leaf(&second);
	add(&root, &first);
	add(&root, &second);
	second.hidden = true;
	show(&root);
	CHECK(second.painted == 0);
	check_redraws(&root, &first, 1);
	CHECK(second.painted == 0);

	second.hidden = false;
	int painted = root.painted;
	ui_view_invalidate(root.node);
	CHECK(paints_again(&root, painted));
	settle();
	check_redraws(&root, &second, 2);
	gtk_window_destroy(GTK_WINDOW(window));
	settle();
}

int main(void)
{
	if (!gtk_init_check()) {
		printf("no display\n");
		return 77; // meson's skip
	}
	test_grandchild(ALL_CHILDREN, BY_GTK);
	test_grandchild(ALL_CHILDREN, ALL_CHILDREN);
	test_grandchild(EACH_CHILD, BY_GTK);
	test_grandchild(EACH_CHILD, EACH_CHILD);
	test_child_left_out();
	return failed;
}
