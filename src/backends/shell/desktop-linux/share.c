#include <gtk/gtk.h>
#include <stdio.h>

#include "src/shared/upcall.h"
#include "src/slots/shell.h"
#include "src/slots/ui.h"

#include "portal.h"

/* XDG has no share sheet: a dialog offers Copy, which sets the display's clipboard as a host app's
 * Copy does, and Email through the portal. */

enum { CANCEL, COPY, EMAIL };

struct shared {
	char *text, *subject;
	char **paths; // NULL-terminated
};

static void log_line(const char *line)
{
	printf("shell: share %s\n", line);
	fflush(stdout);
}

static void copy(struct shared *shared)
{
	GdkContentProvider *providers[2];
	int n = 0;
	if (shared->paths[0]) {
		GSList *list = NULL;
		for (char **path = shared->paths; *path; path++)
			list = g_slist_prepend(list, g_file_new_for_path(*path));
		list = g_slist_reverse(list);
		GdkFileList *files = gdk_file_list_new_from_list(list);
		providers[n++] = gdk_content_provider_new_typed(GDK_TYPE_FILE_LIST, files);
		g_boxed_free(GDK_TYPE_FILE_LIST, files);
		g_slist_free_full(list, g_object_unref);
	}
	if (shared->text)
		providers[n++] = gdk_content_provider_new_typed(G_TYPE_STRING, shared->text);
	GdkContentProvider *content = gdk_content_provider_new_union(providers, n); // takes the providers
	gdk_clipboard_set_content(gdk_display_get_clipboard(gdk_display_get_default()), content);
	g_object_unref(content);
}

static void emailed(GObject *source, GAsyncResult *result, gpointer data)
{
	GError *error = NULL;
	if (!xdp_portal_compose_email_finish(XDP_PORTAL(source), result, &error)) {
		fprintf(stderr, "shell: the portal composed no email: %s\n", error->message);
		g_error_free(error);
	}
}

static void email(struct shared *shared)
{
	// most mail apps drop the portal's attachments: the paths in the subject let a person attach them
	char *subject = shared->subject || !shared->paths[0] ? g_strdup(shared->subject) : g_strjoinv(", ", shared->paths);
	xdp_portal_compose_email(shell_portal(), NULL, NULL, NULL, NULL, subject, shared->text,
	                         (const char *const *)shared->paths, XDP_EMAIL_FLAG_NONE, NULL, emailed, NULL);
	g_free(subject);
}

static void chosen(GObject *source, GAsyncResult *result, gpointer data)
{
	struct shared *shared = data;
	int button = gtk_alert_dialog_choose_finish(GTK_ALERT_DIALOG(source), result, NULL);
	if (button == COPY) {
		copy(shared);
		log_line("dismissed copy");
	} else if (button == EMAIL) {
		email(shared);
		log_line("dismissed email");
	} else {
		log_line("dismissed cancel");
	}
	g_free(shared->text);
	g_free(shared->subject);
	g_strfreev(shared->paths);
	g_free(shared);
}

bool shell_shares(void)
{
	return true;
}

void shell_share(struct atl_app *app, const struct shell_share *share)
{
	struct shared *shared = g_new0(struct shared, 1);
	shared->text = g_strdup(share->text);
	shared->subject = g_strdup(share->subject);
	shared->paths = g_new0(char *, share->n_files + 1);
	GString *detail = g_string_new(share->text);
	for (int i = 0; i < share->n_files; i++) {
		shared->paths[i] = g_strdup(share->files[i].path);
		g_string_append_printf(detail, "%s%s", detail->len ? "\n" : "", share->files[i].name);
	}

	GtkWindow *parent = ui_window_host_view(atl_app_window(app));
	GtkAlertDialog *dialog = gtk_alert_dialog_new("Share");
	gtk_alert_dialog_set_detail(dialog, detail->str);
	g_string_free(detail, TRUE);
	gtk_alert_dialog_set_buttons(dialog, (const char *[]){"Cancel", "Copy", "Email", NULL});
	gtk_alert_dialog_set_cancel_button(dialog, CANCEL);
	gtk_alert_dialog_set_default_button(dialog, COPY);
	gtk_alert_dialog_choose(dialog, parent, NULL, chosen, shared);
	g_object_unref(dialog);
	log_line("shown");
}
