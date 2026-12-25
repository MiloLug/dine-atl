// SPDX-License-Identifier: MIT
#include <gtk/gtk.h>

#include "src/api-impl-jni/widgets/WrapperWidget.h"
#include "src/shared/input.h"
#include "src/slots/ui.h"

#include "gtk_ui.h"

extern int snapshot_in_progress; // WrapperWidget.c

struct state {
	char *text;
	int start, end; // UTF-16; start is the anchor, end the cursor
};

/* The user data of every handler of the field and its controllers, its "atl-edit". */
struct edit {
	GtkText *field;
	struct state agreed; // what Java and the field both had last
	uint32_t seq;        // of the last report
	bool applying;       // Java's state goes in: no report
	bool composing;
	bool composed;       // a composition ended: Java answers, whatever changed
	guint report_source; // a report is to come
	struct state waiting; // Java's state from inside a snapshot
	uint32_t waiting_ack;
	guint waiting_source;
};

static struct edit *edit_of(void *field)
{
	return g_object_get_data(G_OBJECT(field), "atl-edit");
}

// NULL: the node was freed, but a window that keeps the field as its focus still sends it focus-leave
static struct atl_ref *view_ref(struct edit *edit)
{
	GtkWidget *wrapper = gtk_widget_get_parent(GTK_WIDGET(edit->field));
	return WRAPPER_IS_WIDGET(wrapper) ? wrapper_widget_ref(WRAPPER_WIDGET(wrapper)) : NULL;
}

static struct state field_state(struct edit *edit)
{
	struct state now = {.text = g_strdup(gtk_editable_get_text(GTK_EDITABLE(edit->field)))};
	int cursor, bound;
	g_object_get(edit->field, "cursor-position", &cursor, "selection-bound", &bound, NULL);
	now.start = atl_utf16_length(now.text, g_utf8_offset_to_pointer(now.text, bound) - now.text);
	now.end = atl_utf16_length(now.text, g_utf8_offset_to_pointer(now.text, cursor) - now.text);
	return now;
}

static void report(struct edit *edit)
{
	g_clear_handle_id(&edit->report_source, g_source_remove);
	struct atl_ref *ref = view_ref(edit);
	if (edit->composing || !ref)
		return;
	struct state before = edit->agreed, now = field_state(edit);
	if (!edit->composed && !strcmp(before.text, now.text) && before.start == now.start && before.end == now.end) {
		g_free(now.text);
		return;
	}
	edit->composed = false;
	edit->agreed = now;
	// Java answers from inside the call, which can replace edit->agreed
	char *text = g_strdup(now.text);
	atl_upcall_edit_report(ref, &(struct atl_edit_report){
		.prev = before.text,
		.prev_start = before.start,
		.prev_end = before.end,
		.text = text,
		.start = now.start,
		.end = now.end,
		.seq = ++edit->seq,
	});
	g_free(text);
	g_free(before.text);
}

static gboolean report_later(gpointer data)
{
	struct edit *edit = data;
	edit->report_source = 0;
	report(edit);
	return G_SOURCE_REMOVE;
}

// GTK changes a selection's text in two steps, a deletion and an insertion: one report has both
static void on_change(struct edit *edit)
{
	if (!edit->applying && !edit->report_source)
		edit->report_source = g_idle_add_full(G_PRIORITY_HIGH, report_later, edit, NULL);
}

static void on_preedit(GtkText *field, const char *preedit, struct edit *edit)
{
	bool composing = *preedit;
	if (edit->composing == composing)
		return;
	edit->composing = composing;
	g_object_set_data(G_OBJECT(field), "atl-composing", composing ? field : NULL); // input.c
	if (!composing) {
		edit->composed = true;
		on_change(edit);
	}
}

static void on_activate(GtkText *field, struct edit *edit)
{
	report(edit);
	struct atl_ref *ref = view_ref(edit);
	if (ref)
		atl_upcall_edit_action(ref);
}

static void on_focus_enter(GtkEventControllerFocus *controller, struct edit *edit)
{
	struct atl_ref *ref = view_ref(edit);
	if (ref)
		atl_upcall_edit_focus(ref, true, false);
}

static void on_focus_leave(GtkEventControllerFocus *controller, struct edit *edit)
{
	report(edit);
	struct atl_ref *ref = view_ref(edit);
	if (ref)
		atl_upcall_edit_focus(ref, false, false);
}

static void edit_free(gpointer data)
{
	struct edit *edit = data;
	g_clear_handle_id(&edit->report_source, g_source_remove);
	g_clear_handle_id(&edit->waiting_source, g_source_remove);
	g_free(edit->agreed.text);
	g_free(edit->waiting.text);
	g_free(edit);
}

struct ui_view *ui_edit_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits)
{
	GtkWidget *field = gtk_text_new();
	struct edit *edit = g_new0(struct edit, 1);
	edit->field = GTK_TEXT(field);
	edit->agreed.text = g_strdup("");
	g_object_set_data_full(G_OBJECT(field), "atl-edit", edit, edit_free);
	gtk_widget_set_name(field, class_name);
	gtk_text_set_propagate_text_width(edit->field, TRUE);
	g_signal_connect_swapped(field, "changed", G_CALLBACK(on_change), edit);
	g_signal_connect_swapped(field, "notify::cursor-position", G_CALLBACK(on_change), edit);
	g_signal_connect_swapped(field, "notify::selection-bound", G_CALLBACK(on_change), edit);
	g_signal_connect(field, "preedit-changed", G_CALLBACK(on_preedit), edit);
	g_signal_connect(field, "activate", G_CALLBACK(on_activate), edit);
	GtkEventController *focus = gtk_event_controller_focus_new();
	g_signal_connect(focus, "enter", G_CALLBACK(on_focus_enter), edit);
	g_signal_connect(focus, "leave", G_CALLBACK(on_focus_leave), edit);
	gtk_widget_add_controller(field, focus);
	input_take_native(field);
	return toolkit_node_new(field, view_ref, traits);
}

void edit_flush_report(GtkWidget *focus)
{
	struct edit *edit = GTK_IS_TEXT(focus) ? edit_of(focus) : NULL;
	if (edit && edit->report_source)
		report(edit);
}

static GtkInputPurpose purpose(const struct ui_edit_config *config)
{
	if (config->secure)
		return config->keyboard == UI_KEYBOARD_NUMBER ? GTK_INPUT_PURPOSE_PIN : GTK_INPUT_PURPOSE_PASSWORD;
	switch (config->keyboard) {
	case UI_KEYBOARD_NUMBER:
		return GTK_INPUT_PURPOSE_DIGITS;
	case UI_KEYBOARD_DECIMAL:
		return GTK_INPUT_PURPOSE_NUMBER;
	case UI_KEYBOARD_PHONE:
		return GTK_INPUT_PURPOSE_PHONE;
	case UI_KEYBOARD_EMAIL:
		return GTK_INPUT_PURPOSE_EMAIL;
	case UI_KEYBOARD_URL:
		return GTK_INPUT_PURPOSE_URL;
	default:
		return GTK_INPUT_PURPOSE_FREE_FORM;
	}
}

void ui_edit_set_config(struct ui_view *view, const struct ui_edit_config *config)
{
	GtkText *field = GTK_TEXT(view);
	GtkInputHints hints = config->autocap == UI_AUTOCAP_CHARACTERS  ? GTK_INPUT_HINT_UPPERCASE_CHARS
	                      : config->autocap == UI_AUTOCAP_WORDS     ? GTK_INPUT_HINT_UPPERCASE_WORDS
	                      : config->autocap == UI_AUTOCAP_SENTENCES ? GTK_INPUT_HINT_UPPERCASE_SENTENCES
	                                                                : GTK_INPUT_HINT_NONE;
	hints |= config->autocorrect ? GTK_INPUT_HINT_SPELLCHECK : GTK_INPUT_HINT_NO_SPELLCHECK;
	if (config->secure)
		hints |= GTK_INPUT_HINT_PRIVATE;
	gtk_text_set_input_purpose(field, purpose(config));
	gtk_text_set_input_hints(field, hints);
	gtk_text_set_visibility(field, !config->hidden);
	gtk_text_set_placeholder_text(field, config->hint);
	gtk_editable_set_editable(GTK_EDITABLE(field), config->editable);
	gtk_widget_set_can_target(GTK_WIDGET(field), config->tap_focus);
}

static void apply(struct edit *edit, const char *text, int start, int end, uint32_t ack)
{
	if (ack != edit->seq || edit->report_source || edit->composing)
		return;
	GtkEditable *editable = GTK_EDITABLE(edit->field);
	edit->applying = true;
	if (strcmp(gtk_editable_get_text(editable), text))
		gtk_editable_set_text(editable, text);
	gtk_editable_select_region(editable, g_utf8_pointer_to_offset(text, text + atl_utf8_offset(text, start)),
	                           g_utf8_pointer_to_offset(text, text + atl_utf8_offset(text, end)));
	edit->applying = false;
	g_free(edit->agreed.text);
	edit->agreed = field_state(edit);
}

static gboolean apply_waiting(gpointer data)
{
	struct edit *edit = data;
	edit->waiting_source = 0;
	char *text = g_steal_pointer(&edit->waiting.text);
	apply(edit, text, edit->waiting.start, edit->waiting.end, edit->waiting_ack);
	g_free(text);
	return G_SOURCE_REMOVE;
}

void ui_edit_set_state(struct ui_view *view, const char *text, int start, int end, uint32_t ack)
{
	struct edit *edit = edit_of(view);
	g_clear_handle_id(&edit->waiting_source, g_source_remove);
	g_clear_pointer(&edit->waiting.text, g_free);
	if (!snapshot_in_progress) {
		apply(edit, text, start, end, ack);
		return;
	}
	edit->waiting = (struct state){g_strdup(text), start, end};
	edit->waiting_ack = ack;
	edit->waiting_source = g_idle_add_full(G_PRIORITY_HIGH_IDLE, apply_waiting, edit, NULL);
}

bool ui_edit_set_keyboard(struct ui_view *view, bool shown)
{
	return false;
}
