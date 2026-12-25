// SPDX-License-Identifier: MIT
#include <gtk/gtk.h>

#include "src/api-impl-jni/gtk_util.h"
#include "src/api-impl-jni/widgets/WrapperWidget.h"
#include "src/main-executable/back_button.h"
#include "src/shared/input.h"
#include "src/shared/upcall.h"
#include "src/shared/windows.h"
#include "src/slots/ui.h"

#include "gtk_ui.h"

extern int snapshot_in_progress; // WrapperWidget.c

/* struct ui_window is the host's GtkWindow. Its child is a GtkOverlay over the GtkStack of the
 * activities; each window over them is up to three children of the overlay, bottom to top: its dim,
 * its panel alert, its root. */

struct shown_root {
	struct ui_root root;
	GtkWidget *dim, *panel, *wrapper; // refs; NULL: none
};

struct ui_observation {
	struct window_state *state;
	struct atl_ref *observer;
	enum ui_observe what;
};

struct window_state {
	int refs;          // the window's and one per observation
	GtkWidget *window; // NULL once it is gone
	GtkWidget *overlay;
	struct shown_root *shown; // bottom first
	struct ui_root *roots;    // the same list, for windows.h
	size_t n;
	struct ui_root *waiting; // a list set during a snapshot
	size_t n_waiting;
	guint waiting_source;
	GPtrArray *observations; // struct ui_observation
	GdkFrameClock *clock;    // while realized
	GtkWidget *probe;        // an empty overlay child: its placing tells a layout pass
	bool laid_out;           // in this frame
	bool drawn;              // this frame's draw observers ran
	bool fullscreen;         // entered here, so left here
	GtkCssProvider *bar_css;
};

static struct window_state *state_of(void *window)
{
	return g_object_get_data(G_OBJECT(window), "atl-window-state");
}

static void state_unref(struct window_state *state)
{
	if (--state->refs)
		return;
	g_ptr_array_unref(state->observations);
	g_free(state);
}

static GtkWidget *wrapper_of(struct ui_view *view)
{
	return gtk_widget_get_parent(GTK_WIDGET(view));
}

static void drop_child(struct window_state *state, GtkWidget **child)
{
	if (*child && gtk_widget_get_parent(*child) == state->overlay)
		gtk_overlay_remove_overlay(GTK_OVERLAY(state->overlay), *child);
	g_clear_object(child);
}

static void drop_root(struct window_state *state, struct shown_root *shown)
{
	if (shown->wrapper) {
		input_root_gone(shown->wrapper);
		g_object_set_data(G_OBJECT(shown->wrapper), "atl-subwindow", NULL);
		gtk_widget_set_can_target(shown->wrapper, TRUE);
	}
	drop_child(state, &shown->dim);
	drop_child(state, &shown->panel);
	drop_child(state, &shown->wrapper);
}

// puts child right above previous; one that is in the overlay already stays in the tree, with its focus
static GtkWidget *stack_child(struct window_state *state, GtkWidget *child, GtkWidget *previous)
{
	if (gtk_widget_get_parent(child) != state->overlay)
		gtk_overlay_add_overlay(GTK_OVERLAY(state->overlay), child);
	if (gtk_widget_get_prev_sibling(child) != previous)
		gtk_widget_insert_after(child, state->overlay, previous);
	return child;
}

static void apply_roots(struct window_state *state, const struct ui_root *roots, size_t n)
{
	struct shown_root *old = state->shown;
	size_t n_old = state->n;
	struct shown_root *shown = g_new0(struct shown_root, n);
	for (size_t i = 0; i < n; i++) {
		GtkWidget *wrapper = roots[i].view ? wrapper_of(roots[i].view) : NULL;
		GtkWidget *panel = wrapper && roots[i].chrome ? dialog_panel(roots[i].chrome) : NULL;
		for (size_t j = 0; j < n_old; j++) {
			if (old[j].root.window == roots[i].window && old[j].wrapper == wrapper && old[j].panel == panel) {
				shown[i] = old[j];
				old[j] = (struct shown_root){0};
				break;
			}
		}
		shown[i].root = roots[i];
		if (wrapper && !shown[i].wrapper) {
			shown[i].wrapper = g_object_ref(wrapper);
			shown[i].panel = panel ? g_object_ref(panel) : NULL;
		}
	}
	state->shown = shown;
	g_free(state->roots);
	state->roots = n ? g_memdup2(roots, n * sizeof(*roots)) : NULL;
	state->n = n;

	for (size_t i = 0; i < n_old; i++)
		drop_root(state, &old[i]);
	g_free(old);

	GtkWidget *previous = gtk_overlay_get_child(GTK_OVERLAY(state->overlay));
	for (size_t i = 0; i < n; i++) {
		struct shown_root *root = &shown[i];
		if (!root->wrapper) // an alert with a window of its own
			continue;
		if (root->root.layout.flags & UI_WINDOW_DIM_BEHIND) {
			if (!root->dim) {
				root->dim = g_object_ref_sink(gtk_box_new(GTK_ORIENTATION_VERTICAL, 0));
				gtk_widget_add_css_class(root->dim, "ATL-dim");
				gtk_widget_set_can_target(root->dim, FALSE);
			}
			gtk_widget_set_opacity(root->dim, root->root.layout.dim_amount);
			previous = stack_child(state, root->dim, previous);
		} else {
			drop_child(state, &root->dim);
		}
		if (root->panel)
			previous = stack_child(state, root->panel, previous);
		g_object_set_data(G_OBJECT(root->wrapper), "atl-subwindow", root->root.window);
		gtk_widget_set_can_target(root->wrapper, !(root->root.layout.flags & UI_WINDOW_NOT_TOUCHABLE));
		previous = stack_child(state, root->wrapper, previous);
	}
	toast_raise(GTK_OVERLAY(state->overlay));
	gtk_widget_queue_allocate(state->overlay);
}

static gboolean apply_waiting(gpointer data)
{
	struct window_state *state = data;
	struct ui_root *roots = state->waiting;
	state->waiting_source = 0;
	state->waiting = NULL;
	apply_roots(state, roots, state->n_waiting);
	g_free(roots);
	return G_SOURCE_REMOVE;
}

void ui_window_set_roots(struct ui_window *window, const struct ui_root *list, size_t n)
{
	struct window_state *state = state_of(window);
	if (!snapshot_in_progress && !state->waiting_source) {
		apply_roots(state, list, n);
		return;
	}
	g_free(state->waiting);
	state->waiting = g_memdup2(list, n * sizeof(*list));
	state->n_waiting = n;
	if (!state->waiting_source)
		state->waiting_source = g_idle_add_full(G_PRIORITY_HIGH_IDLE, apply_waiting, state, NULL);
}

static gboolean on_child_position(GtkOverlay *overlay, GtkWidget *child, GdkRectangle *place, struct window_state *state)
{
	if (child == state->probe) {
		state->laid_out = true;
		*place = (GdkRectangle){0};
		gtk_widget_measure(child, GTK_ORIENTATION_HORIZONTAL, -1, NULL, NULL, NULL, NULL);
		return TRUE;
	}
	int width = gtk_widget_get_width(GTK_WIDGET(overlay)), height = gtk_widget_get_height(GTK_WIDGET(overlay));
	for (size_t i = 0; i < state->n; i++) {
		struct shown_root *shown = &state->shown[i];
		if (child == shown->dim) {
			*place = (GdkRectangle){0, 0, width, height};
		} else if (child == shown->panel || child == shown->wrapper) {
			struct atl_subwindow *window = shown->root.window;
			// a panel comes first in the pass
			if (child == shown->panel || !shown->panel) {
				struct atl_window_frame placed;
				windows_place(window, width, height, &placed);
			}
			const struct atl_window_frame *frame = child == shown->panel ? windows_panel(window) : windows_frame(window);
			*place = (GdkRectangle){frame->left, frame->top, frame->width, frame->height};
		} else {
			continue;
		}
		// GTK warns about an allocate without a measure
		gtk_widget_measure(child, GTK_ORIENTATION_HORIZONTAL, -1, NULL, NULL, NULL, NULL);
		gtk_widget_measure(child, GTK_ORIENTATION_VERTICAL, place->width, NULL, NULL, NULL, NULL);
		return TRUE;
	}
	return FALSE;
}

GtkWidget *window_touch_root(GtkWindow *window, double x, double y)
{
	struct window_state *state = state_of(window);
	const struct ui_root *target = windows_touch_target(state->roots, state->n, x, y);
	if (target)
		return state->shown[target - state->roots].wrapper;
	return gtk_stack_get_visible_child(window_stack((struct ui_window *)window));
}

void window_touch_outside(GtkWindow *window, const struct atl_touch *down)
{
	struct window_state *state = state_of(window);
	if (!state->n)
		return;
	const struct ui_root *target = windows_touch_target(state->roots, state->n, down->pointers[0].x, down->pointers[0].y);
	size_t *indexes = g_new(size_t, state->n);
	struct atl_touch *touches = g_new(struct atl_touch, state->n);
	size_t n = windows_outside_touches(state->roots, state->n, target, down, indexes, touches);
	// a receiver may close its window or another
	struct atl_ref **receivers = g_new(struct atl_ref *, n);
	for (size_t i = 0; i < n; i++)
		receivers[i] = atl_ref_dup(wrapper_widget_ref(WRAPPER_WIDGET(state->shown[indexes[i]].wrapper)));
	for (size_t i = 0; i < n; i++) {
		atl_upcall_touch(receivers[i], &touches[i]);
		atl_ref_free(receivers[i]);
	}
	g_free(receivers);
	g_free(touches);
	g_free(indexes);
}

/* The observations are on the frame clock, whose "layout" handler of GTK's own comes before ours */
static void notify_observers(struct window_state *state, enum ui_observe what)
{
	// an observer may end observations, its own too: each still has to be in the list at its turn
	GPtrArray *turn = g_ptr_array_copy(state->observations, NULL, NULL);
	state->refs++;
	for (guint i = 0; i < turn->len; i++) {
		struct ui_observation *observation = turn->pdata[i];
		if (!g_ptr_array_find(state->observations, observation, NULL) || observation->what != what)
			continue;
		struct atl_ref *observer = atl_ref_dup(observation->observer);
		if (what == UI_OBSERVE_LAYOUT)
			atl_upcall_global_layout(observer);
		else
			atl_upcall_pre_draw(observer);
		atl_ref_free(observer);
	}
	state_unref(state);
	g_ptr_array_unref(turn);
}

static bool observes(struct window_state *state, enum ui_observe what)
{
	for (guint i = 0; i < state->observations->len; i++) {
		if (((struct ui_observation *)state->observations->pdata[i])->what == what)
			return true;
	}
	return false;
}

/* A surface paints in the clock's "paint" ahead of any handler added later, so a frame that would
 * have no layout phase gets one, whose end is the last moment before the drawing. */
static void on_frame_start(GdkFrameClock *clock, struct window_state *state)
{
	state->drawn = false;
	if (observes(state, UI_OBSERVE_DRAW))
		gdk_frame_clock_request_phase(clock, GDK_FRAME_CLOCK_PHASE_LAYOUT);
}

static void on_frame_layout(GdkFrameClock *clock, struct window_state *state)
{
	if (state->laid_out) {
		state->laid_out = false;
		notify_observers(state, UI_OBSERVE_LAYOUT);
	}
	if (!state->drawn) {
		state->drawn = true;
		notify_observers(state, UI_OBSERVE_DRAW);
	}
}

// also without an observation: one that begins inside a frame is still told of that frame's layout
static void on_window_realize(GtkWidget *window, struct window_state *state)
{
	state->clock = g_object_ref(gtk_widget_get_frame_clock(window));
	g_signal_connect(state->clock, "before-paint", G_CALLBACK(on_frame_start), state);
	g_signal_connect_after(state->clock, "layout", G_CALLBACK(on_frame_layout), state);
}

static void on_window_unrealize(GtkWidget *window, struct window_state *state)
{
	if (state->clock) {
		g_signal_handlers_disconnect_by_data(state->clock, state);
		g_clear_object(&state->clock);
	}
}

struct ui_observation *ui_window_observe(struct ui_window *window, struct atl_ref *observer, enum ui_observe what)
{
	struct ui_observation *observation = g_new0(struct ui_observation, 1);
	*observation = (struct ui_observation){state_of(window), observer, what};
	observation->state->refs++;
	g_ptr_array_add(observation->state->observations, observation);
	return observation;
}

void ui_window_unobserve(struct ui_window *window, struct ui_observation *observation)
{
	struct window_state *state = observation->state;
	g_ptr_array_remove(state->observations, observation);
	state_unref(state);
	atl_ref_free(observation->observer);
	g_free(observation);
}

static void on_window_destroy(GtkWidget *window, struct window_state *state)
{
	if (!state->window)
		return;
	g_clear_handle_id(&state->waiting_source, g_source_remove);
	g_clear_pointer(&state->waiting, g_free);
	for (size_t i = 0; i < state->n; i++) {
		g_clear_object(&state->shown[i].dim);
		g_clear_object(&state->shown[i].panel);
		g_clear_object(&state->shown[i].wrapper);
	}
	state->n = 0;
	g_clear_pointer(&state->shown, g_free);
	g_clear_pointer(&state->roots, g_free);
	if (state->bar_css) {
		gtk_style_context_remove_provider_for_display(gtk_widget_get_display(window), GTK_STYLE_PROVIDER(state->bar_css));
		g_clear_object(&state->bar_css);
	}
	g_signal_handlers_disconnect_by_data(state->overlay, state);
	g_clear_object(&state->overlay);
	state->window = NULL;
}

void window_attach_stack(GtkWindow *window, GtkWidget *stack)
{
	struct window_state *state = g_new0(struct window_state, 1);
	state->refs = 1;
	state->window = GTK_WIDGET(window);
	state->overlay = g_object_ref_sink(gtk_overlay_new());
	state->observations = g_ptr_array_new();
	g_object_set_data_full(G_OBJECT(window), "atl-window-state", state, (GDestroyNotify)state_unref);
	gtk_overlay_set_child(GTK_OVERLAY(state->overlay), stack);
	gtk_window_set_child(window, state->overlay);
	g_signal_connect(state->overlay, "get-child-position", G_CALLBACK(on_child_position), state);
	state->probe = gtk_box_new(GTK_ORIENTATION_VERTICAL, 0);
	gtk_widget_set_can_target(state->probe, FALSE);
	gtk_overlay_add_overlay(GTK_OVERLAY(state->overlay), state->probe);
	g_signal_connect(window, "realize", G_CALLBACK(on_window_realize), state);
	g_signal_connect(window, "unrealize", G_CALLBACK(on_window_unrealize), state);
	g_signal_connect(window, "destroy", G_CALLBACK(on_window_destroy), state);
}

GtkStack *window_stack(struct ui_window *window)
{
	return GTK_STACK(gtk_overlay_get_child(GTK_OVERLAY(gtk_window_get_child(GTK_WINDOW(window)))));
}

struct atl_app *ui_window_app(struct ui_window *window)
{
	return host_app;
}

void *ui_window_host_view(struct ui_window *window)
{
	return window && state_of(window) ? window : NULL;
}

void ui_window_set_title(struct ui_window *window, const char *title)
{
	gtk_window_set_title(GTK_WINDOW(window), title);
}

void ui_window_clear_background(struct ui_window *window)
{
	gtk_widget_add_css_class(GTK_WIDGET(window), "ATL-no-background");
}

void ui_window_add_activity(struct ui_window *window, struct ui_view *root)
{
	input_attach_window(GTK_WINDOW(window));
	gtk_stack_add_child(window_stack(window), wrapper_of(root));
}

void ui_window_show_activity(struct ui_window *window, struct ui_view *root)
{
	GtkStack *stack = window_stack(window);
	GtkWidget *leaving = gtk_stack_get_visible_child(stack);
	if (leaving == wrapper_of(root))
		return;
	if (leaving)
		input_root_gone(leaving);
	gtk_stack_set_visible_child(stack, wrapper_of(root));
}

void ui_window_remove_activity(struct ui_window *window, struct ui_view *root)
{
	GtkStack *stack = window_stack(window);
	GtkWidget *wrapper = wrapper_of(root);
	if (gtk_widget_get_parent(wrapper) != GTK_WIDGET(stack))
		return;
	input_root_gone(wrapper);
	gtk_stack_remove(stack, wrapper);
}

void ui_window_set_back_enabled(struct ui_window *window, bool enabled)
{
	back_button_set_sensitive(enabled);
}

// the user may have closed the window before: GTK's list has the ones that are left
void ui_window_close(struct ui_window *window)
{
	GList *toplevels = gtk_window_list_toplevels();
	if (g_list_find(toplevels, window))
		gtk_window_destroy(GTK_WINDOW(window));
	g_list_free(toplevels);
}

void ui_window_get_size(struct ui_window *window, int *width, int *height)
{
	gtk_window_get_default_size(GTK_WINDOW(window), width, height);
}

bool ui_window_is_multi_window(struct ui_window *window)
{
	return !gtk_window_is_maximized(GTK_WINDOW(window)) && !gtk_window_is_fullscreen(GTK_WINDOW(window));
}

// GTK paces its own frames
void ui_window_frame(struct ui_window *window) {}

static void color_title_bar(struct window_state *state, const struct ui_frame *frame)
{
	GtkWidget *bar = gtk_window_get_titlebar(GTK_WINDOW(state->window));
	if (!bar)
		return;
	if (!frame->has_color) {
		gtk_widget_remove_css_class(bar, "ATL-title-bar");
		return;
	}
	if (!state->bar_css) {
		state->bar_css = gtk_css_provider_new();
		gtk_style_context_add_provider_for_display(gtk_widget_get_display(bar), GTK_STYLE_PROVIDER(state->bar_css), GTK_STYLE_PROVIDER_PRIORITY_APPLICATION);
	}
	char *css = title_bar_css(frame);
	gtk_css_provider_load_from_string(state->bar_css, css);
	g_free(css);
	gtk_widget_add_css_class(bar, "ATL-title-bar");
}

void ui_window_set_frame(struct ui_window *window, const struct ui_frame *frame)
{
	struct window_state *state = state_of(window);
	color_title_bar(state, frame);
	display_follow_text(frame->text);
	if (frame->fullscreen && gtk_window_is_maximized(GTK_WINDOW(window)) && !gtk_window_is_fullscreen(GTK_WINDOW(window))) {
		state->fullscreen = true;
		gtk_window_fullscreen(GTK_WINDOW(window));
	} else if (!frame->fullscreen && state->fullscreen) {
		state->fullscreen = false;
		gtk_window_unfullscreen(GTK_WINDOW(window));
	}
}
