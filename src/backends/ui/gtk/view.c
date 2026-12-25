/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>

#include "src/api-impl-jni/gtk_util.h"
#include "src/api-impl-jni/views/AndroidLayout.h"
#include "src/api-impl-jni/widgets/WrapperWidget.h"
#include "src/shared/upcall.h"
#include "src/slots/ui.h"

#include "gtk_ui.h"

/* A ui_view_new node is a ViewNode; its AndroidLayout places each child wrapper at the
 * "atl-position" ui_view_layout keeps on the wrapper. The other ui_view_* calls take any node. */

G_DECLARE_FINAL_TYPE(ViewNode, view_node, ATL, VIEW_NODE, GtkWidget)

struct _ViewNode {
	GtkWidget parent_instance;
};

G_DEFINE_FINAL_TYPE(ViewNode, view_node, GTK_TYPE_WIDGET)

// a parent may be freed before its children, whose wrappers live on with their ui_view_new ref
static void view_node_dispose(GObject *object)
{
	GtkWidget *child;
	while ((child = gtk_widget_get_first_child(GTK_WIDGET(object))))
		gtk_widget_unparent(child);
	G_OBJECT_CLASS(view_node_parent_class)->dispose(object);
}

/* Under a wrapper that draws through Java, snapshot_children has drawn the children already: this is
 * only for GTK to clear the node's redraw flag. */
static void view_node_snapshot(GtkWidget *widget, GtkSnapshot *snapshot)
{
	if (!WRAPPER_WIDGET(gtk_widget_get_parent(widget))->draws)
		GTK_WIDGET_CLASS(view_node_parent_class)->snapshot(widget, snapshot);
}

static void view_node_class_init(ViewNodeClass *class)
{
	G_OBJECT_CLASS(class)->dispose = view_node_dispose;
	GTK_WIDGET_CLASS(class)->snapshot = view_node_snapshot;
}

static void view_node_init(ViewNode *node) {}

static GtkWidget *wrapper_of(struct ui_view *view)
{
	return gtk_widget_get_parent(GTK_WIDGET(view));
}

static bool laid_out_by_java(GtkWidget *widget)
{
	return widget && ATL_IS_ANDROID_LAYOUT(gtk_widget_get_layout_manager(widget));
}

// a viewport keeps a pointer to its child: only its own call lets go of it
static void detach(GtkWidget *wrapper)
{
	GtkWidget *parent = gtk_widget_get_parent(wrapper);
	if (GTK_IS_VIEWPORT(parent))
		gtk_viewport_set_child(GTK_VIEWPORT(parent), NULL);
	else if (parent)
		gtk_widget_unparent(wrapper);
	/* GTK leaves a hidden parent's insensitivity on the wrapper and all under it, in any later parent
	 * too, until the wrapper's own sensitivity changes */
	if (gtk_widget_get_sensitive(wrapper) && !gtk_widget_is_sensitive(wrapper)) {
		gtk_widget_set_sensitive(wrapper, FALSE);
		gtk_widget_set_sensitive(wrapper, TRUE);
	}
}

/* GTK places a wrapper only in a parent Java doesn't lay out; in one Java does, a margin would move
 * the wrapper's 0x0 allocation and an expand would reach the window. */
static void apply_params(GtkWidget *wrapper)
{
	const struct ui_layout_params *params = g_object_get_data(G_OBJECT(wrapper), "atl-layout-params");
	bool placed = params && !laid_out_by_java(gtk_widget_get_parent(wrapper));
	gtk_widget_set_hexpand(wrapper, placed && params->width == MATCH_PARENT);
	gtk_widget_set_vexpand(wrapper, placed && params->height == MATCH_PARENT);
	gtk_widget_set_margin_start(wrapper, placed ? params->margin_left : 0);
	gtk_widget_set_margin_top(wrapper, placed ? params->margin_top : 0);
	gtk_widget_set_margin_end(wrapper, placed ? params->margin_right : 0);
	gtk_widget_set_margin_bottom(wrapper, placed ? params->margin_bottom : 0);
}

struct ui_view *ui_view_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits)
{
	GtkWidget *wrapper = g_object_ref(wrapper_widget_new());
	GtkWidget *node = g_object_new(view_node_get_type(), NULL);
	gtk_widget_set_layout_manager(node, android_layout_new(atl_ref_dup(view_ref)));
	wrapper_widget_set_child(WRAPPER_WIDGET(wrapper), node);
	wrapper_widget_setup(WRAPPER_WIDGET(wrapper), view_ref, traits);
	view_attach_motion_controllers(WRAPPER_WIDGET(wrapper), traits);
	gtk_widget_set_name(node, class_name);
	return (struct ui_view *)node;
}

void ui_view_add_child(struct ui_view *parent, struct ui_view *child, int index)
{
	GtkWidget *node = GTK_WIDGET(parent);
	GtkWidget *wrapper = wrapper_of(child);
	if (GTK_IS_SCROLLED_WINDOW(node)) {
		GtkWidget *viewport = gtk_scrolled_window_get_child(GTK_SCROLLED_WINDOW(node));
		if (gtk_widget_get_parent(wrapper) != viewport) {
			detach(wrapper);
			gtk_viewport_set_child(GTK_VIEWPORT(viewport), wrapper);
		}
	} else if (laid_out_by_java(node)) {
		detach(wrapper);
		GtkWidget *next = gtk_widget_get_first_child(node);
		for (int i = 0; i < index && next; i++)
			next = gtk_widget_get_next_sibling(next);
		gtk_widget_insert_before(wrapper, node, next);
	} else {
		return;
	}
	apply_params(wrapper);
}

void ui_view_remove_child(struct ui_view *parent, struct ui_view *child)
{
	GtkWidget *node = GTK_WIDGET(parent);
	GtkWidget *holder = GTK_IS_SCROLLED_WINDOW(node) ? gtk_scrolled_window_get_child(GTK_SCROLLED_WINDOW(node)) : node;
	GtkWidget *wrapper = wrapper_of(child);
	if (gtk_widget_get_parent(wrapper) == holder)
		detach(wrapper);
}

// GTK types into its focus, which follows Java's; a field Java focuses keeps its selection, as on Android
void ui_view_set_focused(struct ui_view *view, bool focused)
{
	GtkWidget *node = GTK_WIDGET(view);
	if (!GTK_IS_TEXT(node))
		return;
	if (focused) {
		gtk_text_grab_focus_without_selecting(GTK_TEXT(node));
		return;
	}
	GtkRoot *root = gtk_widget_get_root(node);
	if (root && gtk_root_get_focus(root) == node)
		gtk_root_set_focus(root, NULL);
}

void ui_view_free(struct ui_view *view)
{
	GtkWidget *wrapper = wrapper_of(view);
	/* a window can keep a freed field as its focus and send it focus-leave later, when the field has
	 * no wrapper for edit.c's handlers to find: they go with the node */
	gpointer edit = g_object_get_data(G_OBJECT(view), "atl-edit");
	if (edit) {
		g_signal_handlers_disconnect_matched(view, G_SIGNAL_MATCH_DATA, 0, 0, NULL, NULL, edit);
		GListModel *controllers = gtk_widget_observe_controllers(GTK_WIDGET(view));
		for (guint i = 0; i < g_list_model_get_n_items(controllers); i++) {
			GObject *controller = g_list_model_get_item(controllers, i);
			g_signal_handlers_disconnect_matched(controller, G_SIGNAL_MATCH_DATA, 0, 0, NULL, NULL, edit);
			g_object_unref(controller);
		}
		g_object_unref(controllers);
	}
	detach(wrapper);
	// never parented: the floating ref is still there besides ui_view_new's
	if (g_object_is_floating(wrapper))
		g_object_unref(g_object_ref_sink(wrapper));
	g_object_unref(wrapper);
}

struct atl_app *ui_view_app(struct ui_view *view)
{
	return host_app;
}

void ui_view_set_layout_params(struct ui_view *view, const struct ui_layout_params *params)
{
	GtkWidget *node = GTK_WIDGET(view);
	GtkWidget *wrapper = wrapper_of(view);
	wrapper_widget_set_layout_params(WRAPPER_WIDGET(wrapper), params->width, params->height);
	if (laid_out_by_java(node))
		android_layout_set_params(ATL_ANDROID_LAYOUT(gtk_widget_get_layout_manager(node)), params->width, params->height);
	// kept for ui_view_add_child: Java may set them before the view has a parent
	g_object_set_data_full(G_OBJECT(wrapper), "atl-layout-params", g_memdup2(params, sizeof(*params)), g_free);
	apply_params(wrapper);
}

// Java's own layout applies a plain node's padding
void ui_view_set_padding(struct ui_view *view, int left, int top, int right, int bottom)
{
	GtkWidget *node = GTK_WIDGET(view);
	if (laid_out_by_java(node))
		return;
	gtk_widget_set_margin_start(node, left);
	gtk_widget_set_margin_top(node, top);
	gtk_widget_set_margin_end(node, right);
	gtk_widget_set_margin_bottom(node, bottom);
}

static int resolve(int natural, int spec)
{
	int size = spec & ~MEASURE_SPEC_MASK;
	switch (spec & MEASURE_SPEC_MASK) {
		case MEASURE_SPEC_EXACTLY:
			return size;
		case MEASURE_SPEC_AT_MOST:
			return natural < size ? natural : size;
		default:
			return natural;
	}
}

// the widget's margins are the padding, so its sizes hold it; the height is for the width resolved
void ui_view_measure(struct ui_view *view, int width_spec, int height_spec, int *width, int *height)
{
	GtkWidget *node = GTK_WIDGET(view);
	// a plain node's GTK measure would ask Java again
	if (laid_out_by_java(node)) {
		*width = resolve(0, width_spec);
		*height = resolve(0, height_spec);
		return;
	}
	int min_width, natural_width, natural_height;
	gtk_widget_measure(node, GTK_ORIENTATION_HORIZONTAL, -1, &min_width, &natural_width, NULL, NULL);
	*width = resolve(natural_width, width_spec);
	gtk_widget_measure(node, GTK_ORIENTATION_VERTICAL, *width > min_width ? *width : min_width, NULL, &natural_height, NULL, NULL);
	*height = resolve(natural_height, height_spec);
}

/* GTK skips the allocate of a widget whose allocation is the same as before, as a 0x0 wrapper's
 * stays: each part that changed is queued itself. */
void ui_view_layout(struct ui_view *view, int left, int top, int right, int bottom, float translation_x, float translation_y, bool relayout)
{
	GtkWidget *node = GTK_WIDGET(view);
	GtkWidget *wrapper = wrapper_of(view);
	WrapperWidget *wrapper_widget = WRAPPER_WIDGET(wrapper);
	int width = right - left, height = bottom - top;
	graphene_point_t position = GRAPHENE_POINT_INIT(left + translation_x, top + translation_y);
	const graphene_point_t *kept = g_object_get_data(G_OBJECT(wrapper), "atl-position");
	bool moved = !kept || !graphene_point_equal(kept, &position);
	bool resized = width != wrapper_widget->real_width || height != wrapper_widget->real_height;
	if (!moved && !resized && !relayout)
		return;
	if (moved)
		g_object_set_data_full(G_OBJECT(wrapper), "atl-position", g_memdup2(&position, sizeof(position)), g_free);
	wrapper_widget->real_width = width;
	wrapper_widget->real_height = height;
	if (laid_out_by_java(node)) {
		AndroidLayout *layout = ATL_ANDROID_LAYOUT(gtk_widget_get_layout_manager(node));
		layout->real_width = width;
		layout->real_height = height;
		if (resized || relayout)
			widget_set_needs_allocation(node);
	}
	if (resized || relayout) {
		atl_safe_gtk_widget_queue_allocate(wrapper);
		atl_safe_gtk_widget_queue_allocate(node);
	}
	GtkWidget *parent = gtk_widget_get_parent(wrapper);
	if (moved && parent)
		atl_safe_gtk_widget_queue_allocate(parent);
}

void ui_view_request_layout(struct ui_view *view)
{
	widget_set_needs_allocation(GTK_WIDGET(view));
	atl_safe_gtk_widget_queue_resize(GTK_WIDGET(view));
}

// GTK's insensitivity reaches the children, which Java still dispatches to under a disabled group
void ui_view_set_visibility(struct ui_view *view, int visibility, float alpha, bool enabled)
{
	GtkWidget *node = GTK_WIDGET(view);
	GtkWidget *wrapper = wrapper_of(view);
	bool group = laid_out_by_java(node) || GTK_IS_SCROLLED_WINDOW(node);
	atl_safe_gtk_widget_set_visible(wrapper, visibility != UI_VIEW_GONE);
	gtk_widget_set_opacity(wrapper, visibility == UI_VIEW_INVISIBLE ? 0 : alpha);
	gtk_widget_set_sensitive(wrapper, visibility == UI_VIEW_VISIBLE && (enabled || group));
}

void ui_view_invalidate(struct ui_view *view)
{
	wrapper_widget_queue_draw(WRAPPER_WIDGET(wrapper_of(view)));
}

static void set_background(struct ui_view *view, GdkPaintable *paintable)
{
	WrapperWidget *wrapper = WRAPPER_WIDGET(wrapper_of(view));
	wrapper_widget_set_background(wrapper, paintable);
	// a background stretches over the view, where a picture would keep the paintable's aspect
	if (wrapper->background)
		gtk_picture_set_content_fit(GTK_PICTURE(wrapper->background), GTK_CONTENT_FIT_FILL);
	button_set_has_background(GTK_WIDGET(view), paintable != NULL);
}

void ui_view_set_background_drawable(struct ui_view *view, struct gfx_drawable *drawable)
{
	set_background(view, drawable ? GDK_PAINTABLE(drawable) : NULL);
}

void ui_view_set_background_color(struct ui_view *view, uint32_t argb)
{
	GdkRGBA rgba = {((argb >> 16) & 0xff) / 255.f, ((argb >> 8) & 0xff) / 255.f, (argb & 0xff) / 255.f, (argb >> 24) / 255.f};
	GtkSnapshot *snapshot = gtk_snapshot_new();
	gtk_snapshot_append_color(snapshot, &rgba, &GRAPHENE_RECT_INIT(0, 0, 1, 1));
	GdkPaintable *paintable = gtk_snapshot_free_to_paintable(snapshot, NULL);
	set_background(view, paintable);
	g_object_unref(paintable);
}

// the canvas is the snapshot of the wrapper, which is drawing
bool ui_view_draw_background(struct ui_view *view, struct gfx_canvas *canvas)
{
	WrapperWidget *wrapper = WRAPPER_WIDGET(wrapper_of(view));
	if (wrapper->background)
		gtk_widget_snapshot_child(GTK_WIDGET(wrapper), wrapper->background, GTK_SNAPSHOT(canvas));
	return true;
}

// a plain node's own snapshot is its children, which dispatchDraw draws (ui_view_draw_children)
bool ui_view_draw_content(struct ui_view *view, struct gfx_canvas *canvas)
{
	GtkWidget *node = GTK_WIDGET(view);
	if (ATL_IS_VIEW_NODE(node))
		return true;
	atl_ensure_widget_snapshotability(node);
	gtk_widget_snapshot_child(wrapper_of(view), node, GTK_SNAPSHOT(canvas));
	return true;
}

/* The child wrappers of node, or only the one of child, at node's offset in its wrapper (the scroll
 * of a view that computes one), where the wrapper's own snapshot draws them too. A node GTK never
 * snapshots stays flagged for a redraw, and stops there every redraw asked for below it. */
static void snapshot_children(GtkWidget *node, GtkWidget *child, GtkSnapshot *snapshot)
{
	graphene_point_t origin;
	if (!gtk_widget_compute_point(node, gtk_widget_get_parent(node), &GRAPHENE_POINT_INIT(0, 0), &origin))
		origin = GRAPHENE_POINT_INIT(0, 0);
	gtk_snapshot_save(snapshot);
	gtk_snapshot_translate(snapshot, &origin);
	for (GtkWidget *wrapper = gtk_widget_get_first_child(node); wrapper; wrapper = gtk_widget_get_next_sibling(wrapper)) {
		if (!WRAPPER_IS_WIDGET(wrapper) || (child && wrapper != child))
			continue;
		atl_ensure_widget_snapshotability(wrapper);
		gtk_widget_snapshot_child(node, wrapper, snapshot);
	}
	gtk_snapshot_restore(snapshot);
	GtkWidget *parent = gtk_widget_get_parent(node);
	if (ATL_IS_VIEW_NODE(node) && WRAPPER_WIDGET(parent)->draws) {
		atl_ensure_widget_snapshotability(node);
		gtk_widget_snapshot_child(parent, node, snapshot);
	}
}

void ui_view_draw_children(struct ui_view *view, struct gfx_canvas *canvas)
{
	snapshot_children(GTK_WIDGET(view), NULL, GTK_SNAPSHOT(canvas));
}

void ui_view_draw_child(struct ui_view *view, struct ui_view *child, struct gfx_canvas *canvas)
{
	GtkWidget *wrapper = wrapper_of(child);
	if (gtk_widget_get_parent(wrapper) == GTK_WIDGET(view))
		snapshot_children(GTK_WIDGET(view), wrapper, GTK_SNAPSHOT(canvas));
}
