/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>
#include <stdio.h>

#include "src/shared/upcall.h"
#include "src/slots/shell.h"
#include "src/slots/ui.h"

#include "portal.h"

struct sheet {
	char *text, *subject; // NULL: none
	char **paths;         // NULL-terminated
	const char *how;      // how it went away
};

static void log_line(const char *line)
{
	printf("shell: share %s\n", line);
	fflush(stdout);
}

static void on_destroy(GtkWidget *window, struct sheet *sheet)
{
	char line[32];
	snprintf(line, sizeof(line), "dismissed %s", sheet->how);
	log_line(line);
	g_free(sheet->text);
	g_free(sheet->subject);
	g_strfreev(sheet->paths);
	g_free(sheet);
}

static void dismiss(GtkWidget *button, struct sheet *sheet, const char *how)
{
	sheet->how = how;
	gtk_window_destroy(GTK_WINDOW(gtk_widget_get_root(button))); // frees sheet
}

static void on_copy(GtkWidget *button, struct sheet *sheet)
{
	GdkContentProvider *parts[2];
	int n = 0;
	if (sheet->text)
		parts[n++] = gdk_content_provider_new_typed(G_TYPE_STRING, sheet->text);
	if (sheet->paths[0]) {
		GSList *files = NULL;
		for (char **path = sheet->paths; *path; path++)
			files = g_slist_append(files, g_file_new_for_path(*path));
		GdkFileList *list = gdk_file_list_new_from_list(files);
		parts[n++] = gdk_content_provider_new_typed(GDK_TYPE_FILE_LIST, list);
		g_boxed_free(GDK_TYPE_FILE_LIST, list);
		g_slist_free_full(files, g_object_unref);
	}
	GdkContentProvider *content = gdk_content_provider_new_union(parts, n); // takes the parts
	gdk_clipboard_set_content(gtk_widget_get_clipboard(button), content);
	g_object_unref(content);
	dismiss(button, sheet, "copy");
}

static void composed(GObject *source, GAsyncResult *result, gpointer data)
{
	GError *error = NULL;
	if (!xdp_portal_compose_email_finish(XDP_PORTAL(source), result, &error)) {
		fprintf(stderr, "shell: the portal didn't open a mail program: %s\n", error->message);
		g_error_free(error);
	}
}

static void on_email(GtkWidget *button, struct sheet *sheet)
{
	xdp_portal_compose_email(shell_portal(), NULL, NULL, NULL, NULL, sheet->subject, sheet->text,
	                         sheet->paths[0] ? (const char *const *)sheet->paths : NULL, XDP_EMAIL_FLAG_NONE, NULL, composed, NULL);
	dismiss(button, sheet, "email");
}

static void on_cancel(GtkWidget *button, struct sheet *sheet)
{
	dismiss(button, sheet, "cancel");
}

static GtkWidget *add_button(GtkWidget *box, const char *label, GCallback clicked, struct sheet *sheet)
{
	GtkWidget *button = gtk_button_new_with_label(label);
	g_signal_connect(button, "clicked", clicked, sheet);
	gtk_box_append(GTK_BOX(box), button);
	return button;
}

// the text, then a line per file
static GtkWidget *content_view(const struct shell_share *share)
{
	GtkWidget *view = gtk_text_view_new();
	gtk_text_view_set_editable(GTK_TEXT_VIEW(view), FALSE);
	gtk_text_view_set_cursor_visible(GTK_TEXT_VIEW(view), FALSE);
	gtk_text_view_set_wrap_mode(GTK_TEXT_VIEW(view), GTK_WRAP_WORD_CHAR);
	GtkTextBuffer *buffer = gtk_text_view_get_buffer(GTK_TEXT_VIEW(view));
	if (share->text)
		gtk_text_buffer_insert_at_cursor(buffer, share->text, -1);
	for (int i = 0; i < share->n_files; i++) {
		if (i || share->text)
			gtk_text_buffer_insert_at_cursor(buffer, i ? "\n" : "\n\n", -1);
		gtk_text_buffer_insert_at_cursor(buffer, share->files[i].name, -1);
	}
	GtkWidget *scrolled = gtk_scrolled_window_new();
	gtk_scrolled_window_set_child(GTK_SCROLLED_WINDOW(scrolled), view);
	gtk_widget_set_vexpand(scrolled, TRUE);
	return scrolled;
}

bool shell_shares(void)
{
	return true;
}

void shell_share(struct atl_app *app, const struct shell_share *share)
{
	GtkWindow *over = ui_window_host_view(atl_app_window(app)); // NULL: the sheet stands alone
	struct sheet *sheet = g_new0(struct sheet, 1);
	sheet->text = g_strdup(share->text);
	sheet->subject = g_strdup(share->subject);
	sheet->paths = g_new0(char *, share->n_files + 1);
	for (int i = 0; i < share->n_files; i++)
		sheet->paths[i] = g_strdup(share->files[i].path);
	sheet->how = "cancel";

	GtkWidget *window = gtk_window_new();
	gtk_window_set_title(GTK_WINDOW(window), "Share");
	if (over) {
		gtk_window_set_transient_for(GTK_WINDOW(window), over);
		gtk_window_set_modal(GTK_WINDOW(window), TRUE);
		gtk_window_set_destroy_with_parent(GTK_WINDOW(window), TRUE);
	}
	gtk_window_set_default_size(GTK_WINDOW(window), 360, 240);
	g_signal_connect(window, "destroy", G_CALLBACK(on_destroy), sheet);

	GtkEventController *shortcuts = gtk_shortcut_controller_new();
	gtk_shortcut_controller_add_shortcut(GTK_SHORTCUT_CONTROLLER(shortcuts),
	                                     gtk_shortcut_new(gtk_keyval_trigger_new(GDK_KEY_Escape, 0), gtk_named_action_new("window.close")));
	gtk_widget_add_controller(window, shortcuts);

	GtkWidget *buttons = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, 6);
	gtk_box_set_homogeneous(GTK_BOX(buttons), TRUE);
	add_button(buttons, "Cancel", G_CALLBACK(on_cancel), sheet);
	GtkWidget *copy = add_button(buttons, "Copy", G_CALLBACK(on_copy), sheet);
	gtk_widget_set_sensitive(copy, share->text || share->n_files);
	GtkWidget *email = add_button(buttons, "Email", G_CALLBACK(on_email), sheet);

	GtkWidget *box = gtk_box_new(GTK_ORIENTATION_VERTICAL, 12);
	gtk_widget_set_margin_start(box, 12);
	gtk_widget_set_margin_end(box, 12);
	gtk_widget_set_margin_top(box, 12);
	gtk_widget_set_margin_bottom(box, 12);
	gtk_box_append(GTK_BOX(box), content_view(share));
	gtk_box_append(GTK_BOX(box), buttons);
	gtk_window_set_child(GTK_WINDOW(window), box);
	gtk_window_set_focus(GTK_WINDOW(window), gtk_widget_get_sensitive(copy) ? copy : email);
	gtk_window_present(GTK_WINDOW(window));
	log_line("shown");
}
