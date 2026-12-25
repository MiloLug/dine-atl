/* SPDX-License-Identifier: MIT AND Apache-2.0
 * Portions Copyright (C) 2015 The Android Open Source Project, from frameworks/base
 * core/java/com/android/internal/widget/ButtonBarLayout.java at android-security-10.0.0_r75,
 * Apache License 2.0; see licensing/AOSP.md.
 */
#include <gtk/gtk.h>

#include "src/shared/alert.h"
#include "src/shared/test_hooks.h"
#include "src/shared/upcall.h"
#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "gtk_ui.h"

/* An alert's struct ui_window is a GtkWindow, which a plain alert shows in; a panel alert's stays
 * hidden, and window.c puts its AlertView under the root. */

#define PANEL_MARGIN 16 // around the panel, px
#define ALERT_WIDTH  420
#define ALERT_HEIGHT 560 // a plain alert's rows scroll beyond it
#define SIDE         24  // beside the texts
#define TOP          20
#define GAP          12
#define EDGE         8 // around the buttons
#define BUTTON_COUNT 3

#define SCRIPT_RETRY_MS 5

struct dialog {
	GtkWindow *window; // a ref
	struct atl_app *app;
	struct atl_ref *ref;
	struct ui_alert alert; // as shown, with the changes since
	struct _AlertView *view; // a ref; NULL before the first show
	bool shown;
	bool cancel_on_touch_outside;
	GtkEventController *outside; // on the app's window while a plain alert shows
	bool script_posted;   // until it answered or gave up, retries included
	guint script_retry;   // the source of its next try, or 0
	int64_t script_since; // its first try, 0 before it
};

/* The alert's parts, laid out here: ui_dialog_chrome measures them inside a layout pass, where no
 * widget property may change. */
G_DECLARE_FINAL_TYPE(AlertView, alert_view, ATL, ALERT_VIEW, GtkWidget)

struct _AlertView {
	GtkWidget parent_instance;
	struct dialog *dialog; // NULL once freed
	GtkWidget *title, *scroller, *body, *spinner, *bar; // body: the message or the rows, in the scroller
	GtkWidget *buttons[BUTTON_COUNT];
	GtkWidget *radio_group; // a member nobody sees: a single choice may have no row checked
	int cap;                // the panel's header at most
};

G_DEFINE_FINAL_TYPE(AlertView, alert_view, GTK_TYPE_WIDGET)

static int height_at(GtkWidget *widget, int width)
{
	int min_width, height;
	gtk_widget_measure(widget, GTK_ORIENTATION_HORIZONTAL, -1, &min_width, NULL, NULL, NULL);
	gtk_widget_measure(widget, GTK_ORIENTATION_VERTICAL, MAX(width, min_width), NULL, &height, NULL, NULL);
	return height;
}

static int width_of(GtkWidget *widget)
{
	int width;
	gtk_widget_measure(widget, GTK_ORIENTATION_HORIZONTAL, -1, NULL, &width, NULL, NULL);
	return width;
}

static void place(GtkWidget *widget, int x, int y, int width, int height)
{
	gtk_widget_size_allocate(widget, &(GtkAllocation){x, y, width, height}, -1);
}

static bool shows(GtkWidget *widget)
{
	return widget && gtk_widget_get_visible(widget);
}

/* The title, then the message or the rows, then the progress; the middle one scrolls in what cap
 * leaves. Returns the height; apply: places them too. */
static int lay_header(AlertView *view, int width, int cap, bool apply)
{
	int inner = MAX(width - 2 * SIDE, 0), y = 0;
	if (view->title) {
		int height = height_at(view->title, inner);
		y = TOP;
		if (apply)
			place(view->title, SIDE, y, inner, height);
		y += height;
	}
	GtkWidget *progress = shows(view->bar) ? view->bar : shows(view->spinner) ? view->spinner : NULL;
	int progress_height = progress ? height_at(progress, inner) : 0;
	if (view->scroller) {
		bool rows = GTK_IS_LIST_BOX(view->body);
		int side = rows ? 0 : SIDE, room = rows ? width : inner;
		y += y || rows ? GAP : TOP;
		int height = height_at(view->body, room);
		int left = cap - y - GAP - (progress ? GAP + progress_height : 0);
		height = CLAMP(left, 0, height);
		gtk_widget_measure(view->scroller, GTK_ORIENTATION_VERTICAL, room, NULL, NULL, NULL, NULL);
		if (apply)
			place(view->scroller, side, y, room, height);
		y += height;
	}
	if (progress) {
		y += y ? GAP : TOP;
		if (apply)
			place(progress, SIDE, y, inner, progress_height);
		y += progress_height;
	}
	return y + GAP;
}

/* Copyright (C) 2015 The Android Open Source Project: ButtonBarLayout's order, neutral, negative,
 * positive to the right, or from the bottom when they don't fit side by side */
static int lay_footer(AlertView *view, int width, int top, bool apply)
{
	int row = 0, height = 0, count = 0;
	for (int i = 0; i < BUTTON_COUNT; i++) {
		if (!shows(view->buttons[i]))
			continue;
		row += width_of(view->buttons[i]) + EDGE;
		height = MAX(height, height_at(view->buttons[i], -1));
		count++;
	}
	if (!count)
		return GAP;
	bool stacked = row + EDGE > width;
	int x = width - EDGE, y = top + EDGE;
	for (int i = 0; i < BUTTON_COUNT && apply; i++) {
		GtkWidget *button = view->buttons[i];
		if (!shows(button))
			continue;
		if (stacked) {
			place(button, EDGE, y, MAX(width - 2 * EDGE, 0), height);
			y += height + EDGE;
		} else {
			int button_width = width_of(button);
			x -= button_width;
			place(button, x, y, button_width, height);
			x -= EDGE;
		}
	}
	return (stacked ? count : 1) * (height + EDGE) + EDGE;
}

static bool is_panel(AlertView *view)
{
	return view->dialog && view->dialog->alert.panel;
}

static GtkSizeRequestMode alert_view_get_request_mode(GtkWidget *widget)
{
	return GTK_SIZE_REQUEST_HEIGHT_FOR_WIDTH;
}

static void alert_view_measure(GtkWidget *widget, GtkOrientation orientation, int for_size, int *minimum, int *natural, int *minimum_baseline, int *natural_baseline)
{
	AlertView *view = ATL_ALERT_VIEW(widget);
	if (is_panel(view)) // ui_dialog_chrome gives its size
		*minimum = *natural = 0;
	else if (orientation == GTK_ORIENTATION_HORIZONTAL)
		*minimum = *natural = ALERT_WIDTH;
	else
		*minimum = *natural = MIN(lay_header(view, ALERT_WIDTH, ALERT_HEIGHT, false) + lay_footer(view, ALERT_WIDTH, 0, false), ALERT_HEIGHT);
}

static void alert_view_size_allocate(GtkWidget *widget, int width, int height, int baseline)
{
	AlertView *view = ATL_ALERT_VIEW(widget);
	int footer = lay_footer(view, width, 0, false);
	lay_header(view, width, is_panel(view) ? view->cap : height - footer, true);
	lay_footer(view, width, height - footer, true);
}

static void clear_parts(AlertView *view)
{
	g_clear_pointer(&view->title, gtk_widget_unparent);
	g_clear_pointer(&view->scroller, gtk_widget_unparent);
	view->body = NULL;
	g_clear_pointer(&view->spinner, gtk_widget_unparent);
	g_clear_pointer(&view->bar, gtk_widget_unparent);
	for (int i = 0; i < BUTTON_COUNT; i++)
		g_clear_pointer(&view->buttons[i], gtk_widget_unparent);
	g_clear_object(&view->radio_group);
}

static void alert_view_dispose(GObject *object)
{
	clear_parts(ATL_ALERT_VIEW(object));
	G_OBJECT_CLASS(alert_view_parent_class)->dispose(object);
}

static void alert_view_class_init(AlertViewClass *class)
{
	G_OBJECT_CLASS(class)->dispose = alert_view_dispose;
	GTK_WIDGET_CLASS(class)->get_request_mode = alert_view_get_request_mode;
	GTK_WIDGET_CLASS(class)->measure = alert_view_measure;
	GTK_WIDGET_CLASS(class)->size_allocate = alert_view_size_allocate;
}

static void alert_view_init(AlertView *view) {}

/* Answers: each one goes to Java, which decides whether the alert closes */

static struct dialog *dialog_of(struct ui_window *window)
{
	return g_object_get_data(G_OBJECT(window), "atl-dialog");
}

static void ask_script(struct dialog *dialog);

static void answer(struct dialog *dialog, int which)
{
	if (atl_upcall_dialog_result(dialog->ref, which))
		ask_script(dialog);
}

static void on_button(GtkButton *button, AlertView *view)
{
	for (int i = 0; i < BUTTON_COUNT; i++) {
		if (view->buttons[i] == GTK_WIDGET(button) && view->dialog) {
			answer(view->dialog, -1 - i);
			return;
		}
	}
}

static GtkCheckButton *row_check(GtkListBoxRow *row)
{
	GtkWidget *last = gtk_widget_get_last_child(gtk_list_box_row_get_child(row));
	return GTK_IS_CHECK_BUTTON(last) ? GTK_CHECK_BUTTON(last) : NULL;
}

static void on_row(GtkListBox *list, GtkListBoxRow *row, AlertView *view)
{
	struct dialog *dialog = view->dialog;
	if (!dialog)
		return;
	int index = gtk_list_box_row_get_index(row);
	GtkCheckButton *check = row_check(row);
	bool checked = atl_alert_tap_row(&dialog->alert, index);
	if (check)
		gtk_check_button_set_active(check, checked);
	answer(dialog, index);
}

static gboolean on_close_request(GtkWindow *window, struct dialog *dialog)
{
	answer(dialog, UI_DIALOG_CANCEL);
	return TRUE;
}

// Escape is Back's key, as KeyEvent's fallback for it
static gboolean on_escape(GtkWidget *widget, GVariant *args, gpointer dialog)
{
	answer(dialog, UI_DIALOG_CANCEL);
	return TRUE;
}

// an alert is modal: the views under it get no press
static gboolean on_app_window_event(GtkEventControllerLegacy *controller, GdkEvent *event, struct dialog *dialog)
{
	GdkEventType type = gdk_event_get_event_type(event);
	double x, y;
	if ((type != GDK_BUTTON_PRESS && type != GDK_TOUCH_BEGIN)
	    || !input_content_point(GTK_WINDOW(gtk_event_controller_get_widget(GTK_EVENT_CONTROLLER(controller))), event, &x, &y))
		return FALSE;
	if (dialog->cancel_on_touch_outside)
		answer(dialog, UI_DIALOG_CANCEL);
	return TRUE;
}

static void run_script(void *data);

static gboolean retry_script(gpointer data)
{
	struct dialog *dialog = data;
	dialog->script_retry = 0;
	run_script(dialog);
	return G_SOURCE_REMOVE;
}

static void run_script(void *data)
{
	struct dialog *dialog = data;
	if (dialog->shown && atl_dialog_answer_waits(&dialog->script_since)) {
		// not a post: a Java dispatch that yielded runs at idle priority, after every post
		dialog->script_retry = g_timeout_add(SCRIPT_RETRY_MS, retry_script, dialog);
		return;
	}
	dialog->script_posted = false;
	int which;
	if (!dialog->shown || !atl_dialog_scripted(&dialog->alert, &which))
		return;
	AlertView *view = dialog->view;
	if (which >= 0)
		g_signal_emit_by_name(view->body, "row-activated", gtk_list_box_get_row_at_index(GTK_LIST_BOX(view->body), which));
	else if (which != UI_DIALOG_CANCEL)
		g_signal_emit_by_name(view->buttons[-1 - which], "clicked");
	else
		answer(dialog, which);
}

// a free is posted too, from the finalizer: it comes after a script posted before it
static void ask_script(struct dialog *dialog)
{
	if (!dialog->shown || dialog->script_posted)
		return;
	dialog->script_since = 0;
	dialog->script_posted = loop_main_post(atl_app_loop(dialog->app), run_script, dialog);
}

/* The parts, made anew at each show */

static GtkWidget *add_part(AlertView *view, GtkWidget *part)
{
	gtk_widget_set_parent(part, GTK_WIDGET(view));
	return part;
}

static GtkWidget *text_label(const char *text)
{
	GtkWidget *label = gtk_label_new(text);
	gtk_label_set_wrap(GTK_LABEL(label), TRUE);
	gtk_label_set_wrap_mode(GTK_LABEL(label), PANGO_WRAP_WORD_CHAR);
	gtk_label_set_xalign(GTK_LABEL(label), 0);
	gtk_label_set_yalign(GTK_LABEL(label), 0);
	return label;
}

static GtkWidget *new_row(AlertView *view, const struct ui_alert *alert, int index)
{
	GtkWidget *box = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, GAP);
	gtk_widget_set_margin_start(box, SIDE);
	gtk_widget_set_margin_end(box, SIDE);
	gtk_widget_set_margin_top(box, GAP);
	gtk_widget_set_margin_bottom(box, GAP);
	GtkWidget *label = text_label(alert->items[index] ?: "");
	gtk_widget_set_hexpand(label, TRUE);
	gtk_box_append(GTK_BOX(box), label);
	if (alert->check != UI_ALERT_CHECK_NONE) {
		GtkWidget *check = gtk_check_button_new();
		if (alert->check == UI_ALERT_CHECK_SINGLE)
			gtk_check_button_set_group(GTK_CHECK_BUTTON(check), GTK_CHECK_BUTTON(view->radio_group));
		gtk_check_button_set_active(GTK_CHECK_BUTTON(check), alert->checked && alert->checked[index]);
		gtk_widget_set_can_target(check, FALSE);
		gtk_widget_set_focusable(check, FALSE);
		gtk_box_append(GTK_BOX(box), check);
	}
	return box;
}

static void show_progress(AlertView *view)
{
	const struct ui_alert *alert = &view->dialog->alert;
	if (!view->bar)
		return;
	bool spins = alert->progress == UI_ALERT_PROGRESS_SPINNER || alert->indeterminate;
	gtk_widget_set_visible(view->spinner, spins);
	gtk_spinner_set_spinning(GTK_SPINNER(view->spinner), spins);
	gtk_widget_set_visible(view->bar, !spins);
	gtk_progress_bar_set_fraction(GTK_PROGRESS_BAR(view->bar), alert->max > 0 ? CLAMP((double)alert->value / alert->max, 0, 1) : 0);
}

static void show_button(AlertView *view, int i)
{
	const struct ui_alert *alert = &view->dialog->alert;
	gtk_button_set_label(GTK_BUTTON(view->buttons[i]), alert->buttons[i] ?: "");
	gtk_widget_set_visible(view->buttons[i], alert->buttons[i] != NULL);
	gtk_widget_set_sensitive(view->buttons[i], !alert->disabled[i]);
	// the panel's class sets the text color of an insensitive button too
	gtk_widget_set_opacity(view->buttons[i], alert->panel && alert->disabled[i] ? 0.4 : 1);
}

static void fill(AlertView *view)
{
	const struct ui_alert *alert = &view->dialog->alert;
	const char *colors = alert->light ? "ATL-panel-light" : "ATL-panel-dark";
	clear_parts(view);
	if (alert->title) {
		view->title = add_part(view, text_label(alert->title));
		gtk_label_set_lines(GTK_LABEL(view->title), 2);
		gtk_label_set_ellipsize(GTK_LABEL(view->title), PANGO_ELLIPSIZE_END);
		gtk_widget_add_css_class(view->title, "ATL-panel-title");
	}
	if (alert->message) {
		view->body = text_label(alert->message);
	} else if (alert->items) {
		view->body = gtk_list_box_new();
		gtk_list_box_set_selection_mode(GTK_LIST_BOX(view->body), GTK_SELECTION_NONE);
		if (alert->check == UI_ALERT_CHECK_SINGLE)
			view->radio_group = g_object_ref_sink(gtk_check_button_new());
		for (int i = 0; i < alert->n_items; i++)
			gtk_list_box_append(GTK_LIST_BOX(view->body), new_row(view, alert, i));
		g_signal_connect(view->body, "row-activated", G_CALLBACK(on_row), view);
		if (alert->panel)
			gtk_widget_add_css_class(view->body, colors);
	}
	if (view->body) {
		view->scroller = add_part(view, gtk_scrolled_window_new());
		gtk_scrolled_window_set_policy(GTK_SCROLLED_WINDOW(view->scroller), GTK_POLICY_NEVER, GTK_POLICY_AUTOMATIC);
		gtk_scrolled_window_set_child(GTK_SCROLLED_WINDOW(view->scroller), view->body);
	}
	if (alert->progress != UI_ALERT_PROGRESS_NONE) {
		view->spinner = add_part(view, gtk_spinner_new());
		view->bar = add_part(view, gtk_progress_bar_new());
		show_progress(view);
	}
	// from the last on: GTK's focus chain is Android's order
	for (int i = BUTTON_COUNT - 1; i >= 0; i--) {
		view->buttons[i] = add_part(view, gtk_button_new());
		gtk_widget_add_css_class(view->buttons[i], "flat");
		if (alert->panel)
			gtk_widget_add_css_class(view->buttons[i], colors);
		g_signal_connect(view->buttons[i], "clicked", G_CALLBACK(on_button), view);
		show_button(view, i);
	}
	gtk_widget_remove_css_class(GTK_WIDGET(view), "ATL-panel-light");
	gtk_widget_remove_css_class(GTK_WIDGET(view), "ATL-panel-dark");
	if (alert->panel) {
		gtk_widget_add_css_class(GTK_WIDGET(view), "ATL-panel");
		gtk_widget_add_css_class(GTK_WIDGET(view), colors);
	}
}

static void drop_view(struct dialog *dialog)
{
	if (!dialog->view)
		return;
	dialog->view->dialog = NULL; // window.c may hold a panel longer
	gtk_window_set_child(dialog->window, NULL);
	g_clear_object(&dialog->view);
}

static void hide(struct dialog *dialog)
{
	dialog->shown = false;
	if (dialog->script_retry) { // a next show asks anew
		g_clear_handle_id(&dialog->script_retry, g_source_remove);
		dialog->script_posted = false;
	}
	if (dialog->outside) {
		GtkWidget *app_window = gtk_event_controller_get_widget(dialog->outside);
		if (app_window)
			gtk_widget_remove_controller(app_window, dialog->outside);
		g_clear_object(&dialog->outside);
	}
	gtk_widget_set_visible(GTK_WIDGET(dialog->window), FALSE);
}

static void present(struct dialog *dialog)
{
	GtkWindow *app_window = GTK_WINDOW(atl_app_window(dialog->app));
	if (!dialog->outside) {
		dialog->outside = g_object_ref(gtk_event_controller_legacy_new());
		gtk_event_controller_set_propagation_phase(dialog->outside, GTK_PHASE_CAPTURE);
		g_signal_connect(dialog->outside, "event", G_CALLBACK(on_app_window_event), dialog);
		// the newest controller of a widget is the first to get an event: ahead of input.c's
		gtk_widget_add_controller(GTK_WIDGET(app_window), dialog->outside);
	}
	gtk_window_set_transient_for(dialog->window, app_window);
	gtk_window_present(dialog->window);
}

struct ui_window *ui_dialog_new(struct atl_app *app, struct atl_ref *dialog_ref)
{
	struct dialog *dialog = g_new0(struct dialog, 1);
	dialog->app = app;
	dialog->ref = dialog_ref;
	dialog->window = g_object_ref(GTK_WINDOW(gtk_window_new()));
	g_object_set_data(G_OBJECT(dialog->window), "atl-dialog", dialog);
	gtk_window_set_resizable(dialog->window, FALSE);
	// the alert has its title itself; a title bar that isn't there keeps GTK's frame and shadow
	GtkWidget *no_bar = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, 0);
	gtk_widget_set_visible(no_bar, FALSE);
	gtk_window_set_titlebar(dialog->window, no_bar);
	g_signal_connect(dialog->window, "close-request", G_CALLBACK(on_close_request), dialog);
	GtkEventController *shortcuts = gtk_shortcut_controller_new();
	gtk_shortcut_controller_add_shortcut(GTK_SHORTCUT_CONTROLLER(shortcuts),
		gtk_shortcut_new(gtk_keyval_trigger_new(GDK_KEY_Escape, 0), gtk_callback_action_new(on_escape, dialog, NULL)));
	gtk_widget_add_controller(GTK_WIDGET(dialog->window), shortcuts);
	return (struct ui_window *)dialog->window;
}

void ui_dialog_show(struct ui_window *window, const struct ui_alert *alert)
{
	struct dialog *dialog = dialog_of(window);
	if (dialog->view && dialog->alert.panel != alert->panel) {
		hide(dialog);
		drop_view(dialog);
	}
	atl_alert_clear(&dialog->alert);
	atl_alert_copy(&dialog->alert, alert);
	if (!dialog->view) {
		dialog->view = g_object_ref_sink(g_object_new(alert_view_get_type(), NULL));
		dialog->view->dialog = dialog;
		if (alert->panel) {
			input_take_native(GTK_WIDGET(dialog->view));
		} else {
			GtkWidget *handle = gtk_window_handle_new();
			gtk_window_handle_set_child(GTK_WINDOW_HANDLE(handle), GTK_WIDGET(dialog->view));
			gtk_window_set_child(dialog->window, handle);
		}
	}
	fill(dialog->view);
	dialog->shown = true;
	if (!alert->panel)
		present(dialog);
	ask_script(dialog);
}

GtkWidget *dialog_panel(struct ui_window *window)
{
	struct dialog *dialog = dialog_of(window);
	return dialog->view && dialog->alert.panel ? GTK_WIDGET(dialog->view) : NULL;
}

void ui_dialog_chrome(struct ui_window *window, int avail_width, int avail_height, struct ui_chrome *chrome)
{
	AlertView *view = dialog_of(window)->view;
	int width = MAX(MIN(avail_width - 2 * PANEL_MARGIN, ALERT_WIDTH), 0), max_height = MAX(avail_height - 2 * PANEL_MARGIN, 0);
	int footer = lay_footer(view, width, 0, false);
	int cap = atl_alert_header_cap(max_height, footer, view->dialog->alert.content);
	if (cap != view->cap) {
		view->cap = cap;
		gtk_widget_queue_allocate(GTK_WIDGET(view));
	}
	*chrome = (struct ui_chrome){.width = width, .max_height = max_height, .top = lay_header(view, width, cap, false), .bottom = footer};
}

void ui_dialog_set_progress(struct ui_window *window, int value, int max, bool indeterminate)
{
	struct dialog *dialog = dialog_of(window);
	atl_alert_set_progress(&dialog->alert, value, max, indeterminate);
	if (dialog->view)
		show_progress(dialog->view);
}

void ui_dialog_set_button(struct ui_window *window, int which, const char *label, bool enabled)
{
	struct dialog *dialog = dialog_of(window);
	atl_alert_set_button(&dialog->alert, which, label, enabled);
	if (dialog->view)
		show_button(dialog->view, -1 - which);
}

void ui_dialog_set_cancel_on_touch_outside(struct ui_window *window, bool cancel)
{
	dialog_of(window)->cancel_on_touch_outside = cancel;
}

void ui_dialog_close(struct ui_window *window)
{
	hide(dialog_of(window));
}

void ui_dialog_free(struct ui_window *window)
{
	struct dialog *dialog = dialog_of(window);
	hide(dialog);
	drop_view(dialog);
	g_signal_handlers_disconnect_by_data(dialog->window, dialog);
	gtk_window_destroy(dialog->window);
	g_object_unref(dialog->window);
	atl_alert_clear(&dialog->alert);
	atl_ref_free(dialog->ref);
	g_free(dialog);
}
