// SPDX-License-Identifier: MIT
#include <gtk/gtk.h>

#include <math.h>

#include "src/api-impl-jni/gtk_util.h"
#include "src/api-impl-jni/widgets/WrapperWidget.h"
#include "src/shared/input.h"
#include "src/slots/ui.h"

#include "gtk_ui.h"

extern int snapshot_in_progress; // WrapperWidget.c

// ImageView.ScaleType.nativeInt
enum scale_type {
	SCALE_MATRIX,
	SCALE_FIT_XY,
	SCALE_FIT_START,
	SCALE_FIT_CENTER,
	SCALE_FIT_END,
	SCALE_CENTER,
	SCALE_CENTER_CROP,
	SCALE_CENTER_INSIDE,
};

G_DECLARE_FINAL_TYPE(ImageNode, image_node, ATL, IMAGE_NODE, GtkWidget)

struct _ImageNode {
	GtkWidget parent_instance;
	GdkPaintable *paintable;
	int width, height; // its intrinsic size; not above 0: none, it fills the view
	enum scale_type scale_type;
};

G_DEFINE_FINAL_TYPE(ImageNode, image_node, GTK_TYPE_WIDGET)

static void image_node_measure(GtkWidget *widget, GtkOrientation orientation, int for_size, int *minimum, int *natural, int *minimum_baseline, int *natural_baseline)
{
	ImageNode *image = ATL_IMAGE_NODE(widget);
	*minimum = 0;
	*natural = MAX(orientation == GTK_ORIENTATION_HORIZONTAL ? image->width : image->height, 0);
}

static void image_node_snapshot(GtkWidget *widget, GtkSnapshot *snapshot)
{
	ImageNode *image = ATL_IMAGE_NODE(widget);
	float view_width = gtk_widget_get_width(widget), view_height = gtk_widget_get_height(widget);
	if (!image->paintable || view_width <= 0 || view_height <= 0)
		return;
	float width = image->width, height = image->height, x_scale = 1, y_scale = 1;
	float align = 0.5; // the share of the free room before the image
	enum scale_type type = image->scale_type;
	if (width <= 0 || height <= 0) {
		width = view_width;
		height = view_height;
		type = SCALE_FIT_XY;
	}
	float x_fit = view_width / width, y_fit = view_height / height;
	switch (type) {
	case SCALE_FIT_XY:
		x_scale = x_fit;
		y_scale = y_fit;
		break;
	case SCALE_FIT_START:
	case SCALE_FIT_CENTER:
	case SCALE_FIT_END:
		x_scale = y_scale = fminf(x_fit, y_fit);
		align = type == SCALE_FIT_START ? 0 : type == SCALE_FIT_END ? 1 : 0.5;
		break;
	case SCALE_CENTER_CROP:
		x_scale = y_scale = fmaxf(x_fit, y_fit);
		break;
	case SCALE_CENTER_INSIDE:
		x_scale = y_scale = fminf(fminf(x_fit, y_fit), 1);
		break;
	case SCALE_MATRIX:
		align = 0;
		break;
	case SCALE_CENTER:
		break;
	}
	width *= x_scale;
	height *= y_scale;
	gtk_snapshot_push_clip(snapshot, &GRAPHENE_RECT_INIT(0, 0, view_width, view_height));
	gtk_snapshot_save(snapshot);
	gtk_snapshot_translate(snapshot, &GRAPHENE_POINT_INIT(roundf((view_width - width) * align), roundf((view_height - height) * align)));
	gdk_paintable_snapshot(image->paintable, snapshot, width, height);
	gtk_snapshot_restore(snapshot);
	gtk_snapshot_pop(snapshot);
}

static void image_node_drop(ImageNode *image)
{
	if (image->paintable)
		g_signal_handlers_disconnect_by_data(image->paintable, image);
	g_clear_object(&image->paintable);
}

static void image_node_dispose(GObject *object)
{
	image_node_drop(ATL_IMAGE_NODE(object));
	G_OBJECT_CLASS(image_node_parent_class)->dispose(object);
}

static void image_node_class_init(ImageNodeClass *class)
{
	G_OBJECT_CLASS(class)->dispose = image_node_dispose;
	GTK_WIDGET_CLASS(class)->measure = image_node_measure;
	GTK_WIDGET_CLASS(class)->snapshot = image_node_snapshot;
}

static void image_node_init(ImageNode *image)
{
	image->scale_type = SCALE_FIT_CENTER;
}

struct ui_view *ui_image_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits)
{
	GtkWidget *image = g_object_new(image_node_get_type(), NULL);
	gtk_widget_set_name(image, class_name);
	return toolkit_node_new(image, view_ref, traits);
}

void ui_image_set_drawable(struct ui_view *view, struct gfx_drawable *drawable, int width, int height)
{
	ImageNode *image = ATL_IMAGE_NODE(view);
	bool resized = image->width != width || image->height != height;
	image_node_drop(image);
	image->width = width;
	image->height = height;
	if (drawable) {
		image->paintable = g_object_ref(GDK_PAINTABLE(drawable));
		g_signal_connect_swapped(image->paintable, "invalidate-contents", G_CALLBACK(gtk_widget_queue_draw), image);
	}
	if (resized)
		atl_safe_gtk_widget_queue_resize(GTK_WIDGET(image));
	gtk_widget_queue_draw(GTK_WIDGET(image));
}

void ui_image_set_scale_type(struct ui_view *view, int scale_type)
{
	ATL_IMAGE_NODE(view)->scale_type = scale_type;
	gtk_widget_queue_draw(GTK_WIDGET(view));
}

#define SCROLL_MS 250 // AOSP's ScrollView.ANIMATED_SCROLL_GAP, OverScroller's default duration

struct scroller {
	GtkWidget *node;
	GtkAdjustment *axes[2]; // horizontal, vertical
	double target[2];       // where Java wants it, while the range doesn't reach it
	bool wanted;
	bool moving; // the offset changes by Java's order
	double from[2];
	int64_t start; // us, of the animation
	guint tick;    // the animation's, or a scroll that waits for the end of a snapshot
};

static struct scroller *scroller_of(void *node)
{
	return g_object_get_data(G_OBJECT(node), "atl-scroller");
}

static void stop_tick(struct scroller *scroller)
{
	if (scroller->tick)
		gtk_widget_remove_tick_callback(scroller->node, scroller->tick);
	scroller->tick = 0;
}

static void move_to(struct scroller *scroller, const double *offset)
{
	scroller->moving = true;
	// an app's scroll out of the first axis' upcall has set both, and ended moving
	for (int i = 0; i < 2 && scroller->moving; i++)
		gtk_adjustment_set_value(scroller->axes[i], offset[i]);
	scroller->moving = false;
}

static void aim(struct scroller *scroller)
{
	move_to(scroller, scroller->target);
	bool there = true;
	for (int i = 0; i < 2; i++)
		there &= fabs(gtk_adjustment_get_value(scroller->axes[i]) - scroller->target[i]) < 1;
	scroller->wanted = !there;
}

static void on_offset(GtkAdjustment *adjustment, struct scroller *scroller)
{
	if (!scroller->moving) { // the user's scroll takes over
		scroller->wanted = false;
		stop_tick(scroller);
	}
	GtkWidget *wrapper = gtk_widget_get_parent(scroller->node);
	if (WRAPPER_IS_WIDGET(wrapper))
		atl_upcall_scrolled(wrapper_widget_ref(WRAPPER_WIDGET(wrapper)), lround(gtk_adjustment_get_value(scroller->axes[0])), lround(gtk_adjustment_get_value(scroller->axes[1])));
}

// GtkViewport changes the range before it places its child: the pass then has the new offset already
static void on_range(GtkAdjustment *adjustment, struct scroller *scroller)
{
	if (scroller->wanted && !scroller->tick && !scroller->moving)
		aim(scroller);
}

static gboolean aim_in_tick(GtkWidget *node, GdkFrameClock *clock, gpointer data)
{
	struct scroller *scroller = data;
	scroller->tick = 0;
	aim(scroller);
	return G_SOURCE_REMOVE;
}

static gboolean animate(GtkWidget *node, GdkFrameClock *clock, gpointer data)
{
	struct scroller *scroller = data;
	double t = (gdk_frame_clock_get_frame_time(clock) - scroller->start) / (SCROLL_MS * 1000.);
	if (t >= 1) {
		scroller->tick = 0;
		aim(scroller);
		return G_SOURCE_REMOVE;
	}
	double eased = 1 - pow(1 - MAX(t, 0), 3);
	move_to(scroller, (double[]){scroller->from[0] + (scroller->target[0] - scroller->from[0]) * eased,
	                             scroller->from[1] + (scroller->target[1] - scroller->from[1]) * eased});
	return G_SOURCE_CONTINUE;
}

void ui_view_scroll_to(struct ui_view *view, int x, int y, bool animated)
{
	struct scroller *scroller = scroller_of(view);
	if (!scroller)
		return;
	stop_tick(scroller);
	scroller->target[0] = x;
	scroller->target[1] = y;
	scroller->wanted = true;
	GdkFrameClock *clock = gtk_widget_get_frame_clock(scroller->node);
	if (animated && clock && gtk_widget_get_mapped(scroller->node)) {
		for (int i = 0; i < 2; i++)
			scroller->from[i] = gtk_adjustment_get_value(scroller->axes[i]);
		scroller->start = gdk_frame_clock_get_frame_time(clock);
		scroller->tick = gtk_widget_add_tick_callback(scroller->node, animate, scroller, NULL);
	} else if (snapshot_in_progress) { // the viewport's own allocate would be lost
		scroller->tick = gtk_widget_add_tick_callback(scroller->node, aim_in_tick, scroller, NULL);
	} else {
		aim(scroller);
	}
}

static void scroller_free(gpointer data)
{
	struct scroller *scroller = data;
	for (int i = 0; i < 2; i++) {
		g_signal_handlers_disconnect_by_data(scroller->axes[i], scroller);
		g_object_unref(scroller->axes[i]);
	}
	g_free(scroller);
}

struct ui_view *ui_scroll_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits, bool horizontal)
{
	GtkWidget *node = gtk_scrolled_window_new();
	GtkScrolledWindow *window = GTK_SCROLLED_WINDOW(node);
	gtk_widget_set_name(node, class_name);
	gtk_scrolled_window_set_policy(window, horizontal ? GTK_POLICY_AUTOMATIC : GTK_POLICY_NEVER, horizontal ? GTK_POLICY_NEVER : GTK_POLICY_AUTOMATIC);
	gtk_scrolled_window_set_propagate_natural_width(window, TRUE);
	gtk_scrolled_window_set_propagate_natural_height(window, TRUE);
	GtkWidget *viewport = gtk_viewport_new(NULL, NULL);
	// at its minimum, the child's suggested one, there would be nothing to scroll
	gtk_scrollable_set_hscroll_policy(GTK_SCROLLABLE(viewport), horizontal ? GTK_SCROLL_NATURAL : GTK_SCROLL_MINIMUM);
	gtk_scrollable_set_vscroll_policy(GTK_SCROLLABLE(viewport), horizontal ? GTK_SCROLL_MINIMUM : GTK_SCROLL_NATURAL);
	gtk_scrolled_window_set_child(window, viewport);
	input_take_native(gtk_scrolled_window_get_hscrollbar(window));
	input_take_native(gtk_scrolled_window_get_vscrollbar(window));

	struct scroller *scroller = g_new0(struct scroller, 1);
	scroller->node = node;
	scroller->axes[0] = g_object_ref(gtk_scrolled_window_get_hadjustment(window));
	scroller->axes[1] = g_object_ref(gtk_scrolled_window_get_vadjustment(window));
	for (int i = 0; i < 2; i++) {
		g_signal_connect(scroller->axes[i], "value-changed", G_CALLBACK(on_offset), scroller);
		g_signal_connect(scroller->axes[i], "changed", G_CALLBACK(on_range), scroller);
	}
	g_object_set_data_full(G_OBJECT(node), "atl-scroller", scroller, scroller_free);
	return toolkit_node_new(node, view_ref, traits);
}

// GTK pans only with a gesture that Java left
void ui_scroll_disallow_intercept(struct ui_view *view, bool disallow) {}

#define SPINNER_SIZE 32

struct progress {
	GtkWidget *bar, *spinner;
};

static struct progress *progress_of(struct ui_view *view)
{
	return g_object_get_data(G_OBJECT(view), "atl-progress");
}

struct ui_view *ui_progress_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits)
{
	GtkWidget *box = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, 0);
	struct progress *progress = g_new0(struct progress, 1);
	gtk_widget_set_name(box, class_name);
	progress->bar = gtk_progress_bar_new();
	gtk_widget_set_hexpand(progress->bar, TRUE);
	gtk_widget_set_valign(progress->bar, GTK_ALIGN_CENTER);
	progress->spinner = gtk_spinner_new();
	gtk_widget_set_size_request(progress->spinner, SPINNER_SIZE, SPINNER_SIZE);
	gtk_widget_set_hexpand(progress->spinner, TRUE);
	gtk_widget_set_visible(progress->spinner, FALSE);
	gtk_box_append(GTK_BOX(box), progress->bar);
	gtk_box_append(GTK_BOX(box), progress->spinner);
	g_object_set_data_full(G_OBJECT(box), "atl-progress", progress, g_free);
	return toolkit_node_new(box, view_ref, traits);
}

void ui_progress_set_fraction(struct ui_view *view, float fraction)
{
	gtk_progress_bar_set_fraction(GTK_PROGRESS_BAR(progress_of(view)->bar), fraction > 0 ? MIN(fraction, 1) : 0); // false for NaN, of a max of 0
}

void ui_progress_set_indeterminate(struct ui_view *view, bool indeterminate)
{
	struct progress *progress = progress_of(view);
	gtk_spinner_set_spinning(GTK_SPINNER(progress->spinner), indeterminate);
	atl_safe_gtk_widget_set_visible(progress->bar, !indeterminate);
	atl_safe_gtk_widget_set_visible(progress->spinner, indeterminate);
}

#define BUTTON_GAP 8

struct ui_view *ui_button_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits, enum ui_button kind)
{
	GtkWidget *handle, *control;
	if (kind == UI_BUTTON_PUSH || kind == UI_BUTTON_TOGGLE) {
		handle = control = kind == UI_BUTTON_PUSH ? gtk_button_new() : gtk_toggle_button_new();
		GtkWidget *box = text_box_new(handle, class_name, "");
		GtkLabel *label = text_get_label(handle);
		gtk_widget_set_valign(box, GTK_ALIGN_CENTER);
		gtk_label_set_xalign(label, 0.5);
		gtk_label_set_justify(label, GTK_JUSTIFY_CENTER);
		gtk_button_set_child(GTK_BUTTON(handle), box);
	} else {
		handle = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, BUTTON_GAP);
		GtkWidget *text = text_box_new(handle, class_name, "");
		gtk_widget_set_hexpand(text, TRUE);
		gtk_widget_set_valign(text, GTK_ALIGN_CENTER);
		gtk_box_append(GTK_BOX(handle), text);
		control = kind == UI_BUTTON_SWITCH ? gtk_switch_new() : gtk_check_button_new();
		gtk_widget_set_valign(control, GTK_ALIGN_CENTER);
		if (kind == UI_BUTTON_SWITCH)
			gtk_box_append(GTK_BOX(handle), control);
		else
			gtk_box_prepend(GTK_BOX(handle), control);
		if (kind == UI_BUTTON_RADIO) { // a check button in a group looks like a radio button
			GtkWidget *group = g_object_ref_sink(gtk_check_button_new());
			gtk_check_button_set_group(GTK_CHECK_BUTTON(control), GTK_CHECK_BUTTON(group));
			g_object_set_data_full(G_OBJECT(control), "atl-radio-group", group, g_object_unref);
		}
	}
	gtk_widget_set_can_target(control, FALSE);
	gtk_widget_set_focusable(control, FALSE);
	g_object_set_data(G_OBJECT(handle), "atl-button-control", control);
	return toolkit_node_new(handle, view_ref, traits);
}

void ui_button_set_state(struct ui_view *view, bool pressed, bool checked)
{
	GtkWidget *control = g_object_get_data(G_OBJECT(view), "atl-button-control");
	if (GTK_IS_TOGGLE_BUTTON(control))
		gtk_toggle_button_set_active(GTK_TOGGLE_BUTTON(control), checked);
	else if (GTK_IS_CHECK_BUTTON(control))
		gtk_check_button_set_active(GTK_CHECK_BUTTON(control), checked);
	else if (GTK_IS_SWITCH(control))
		gtk_switch_set_active(GTK_SWITCH(control), checked);
	if (pressed)
		gtk_widget_set_state_flags(control, GTK_STATE_FLAG_ACTIVE, FALSE);
	else
		gtk_widget_unset_state_flags(control, GTK_STATE_FLAG_ACTIVE);
}

void button_set_has_background(GtkWidget *handle, bool has_background)
{
	if (!GTK_IS_BUTTON(handle))
		return;
	const char *classes[] = {"flat", "ATL-no-border", "ATL-no-background"};
	for (size_t i = 0; i < G_N_ELEMENTS(classes); i++) {
		if (has_background)
			gtk_widget_add_css_class(handle, classes[i]);
		else
			gtk_widget_remove_css_class(handle, classes[i]);
	}
}
