/* SPDX-License-Identifier: MIT */
#include <errno.h>
#include <fcntl.h>
#include <gtk/gtk.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/upcall.h"
#include "src/slots/shell.h"
#include "src/slots/ui.h"

/* GtkFileDialog in the app's process, over its window. The files are the host's own: no token. */

struct pick {
	uint64_t request;
};

static void log_line(const char *line)
{
	printf("shell: pick %s\n", line);
	fflush(stdout);
}

static void answer(struct pick *pick, GListModel *files)
{
	int n = files ? g_list_model_get_n_items(files) : 0;
	struct shell_picked *picked = g_new0(struct shell_picked, n + 1);
	char **paths = g_new0(char *, n + 1);
	int m = 0;
	for (int i = 0; i < n; i++) {
		GFile *file = g_list_model_get_item(files, i);
		char *path = g_file_get_path(file); // NULL for a file only a GVfs backend reaches
		if (path) {
			picked[m] = (struct shell_picked){paths[m] = path, 0};
			m++;
		} else {
			char *uri = g_file_get_uri(file);
			fprintf(stderr, "shell: pick left out %s: no local path\n", uri);
			g_free(uri);
		}
		g_object_unref(file);
	}
	char how[32] = "dismissed cancel";
	if (m)
		snprintf(how, sizeof(how), "dismissed picked %d", m);
	log_line(how);
	atl_upcall_shell_picked(pick->request, picked, m);
	g_strfreev(paths);
	g_free(picked);
	g_free(pick);
}

static void opened(GObject *source, GAsyncResult *result, gpointer data)
{
	GListModel *files = gtk_file_dialog_open_multiple_finish(GTK_FILE_DIALOG(source), result, NULL);
	answer(data, files);
	g_clear_object(&files);
}

static void saved(GObject *source, GAsyncResult *result, gpointer data)
{
	GFile *file = gtk_file_dialog_save_finish(GTK_FILE_DIALOG(source), result, NULL);
	char *path = file ? g_file_get_path(file) : NULL;
	// the person named the file, or said to replace it: an existing one keeps its contents
	int fd = path ? open(path, O_WRONLY | O_CREAT, 0666) : -1;
	if (fd >= 0) {
		close(fd);
	} else if (path) {
		fprintf(stderr, "shell: pick can't create %s: %s\n", path, strerror(errno));
		g_clear_object(&file);
	}
	GListStore *files = g_list_store_new(G_TYPE_FILE);
	if (file)
		g_list_store_append(files, file);
	answer(data, G_LIST_MODEL(files));
	g_object_unref(files);
	g_clear_object(&file);
	g_free(path);
}

static void opened_one(GObject *source, GAsyncResult *result, gpointer data)
{
	GFile *file = gtk_file_dialog_open_finish(GTK_FILE_DIALOG(source), result, NULL);
	GListStore *files = g_list_store_new(G_TYPE_FILE);
	if (file)
		g_list_store_append(files, file);
	answer(data, G_LIST_MODEL(files));
	g_object_unref(files);
	g_clear_object(&file);
}

// NULL: any file
static GtkFileFilter *filter_of(const char *const *mimes, int n_mimes)
{
	GtkFileFilter *filter = gtk_file_filter_new();
	GString *name = g_string_new(NULL);
	for (int i = 0; i < n_mimes; i++) {
		if (!mimes[i])
			continue;
		char *mime = g_ascii_strdown(mimes[i], -1);
		bool any = !strcmp(mime, "*/*") || !strcmp(mime, "*");
		if (!any) {
			gtk_file_filter_add_mime_type(filter, mime);
			g_string_append_printf(name, "%s%s", name->len ? ", " : "", mime);
		}
		g_free(mime);
		if (any) {
			g_string_truncate(name, 0);
			break;
		}
	}
	if (name->len)
		gtk_file_filter_set_name(filter, name->str);
	else
		g_clear_object(&filter);
	g_string_free(name, TRUE);
	return filter;
}

void shell_pick(struct atl_app *app, uint64_t request, enum shell_pick_kind kind, const char *const *mimes, int n_mimes,
                const char *name, bool multiple)
{
	GtkWindow *window = ui_window_host_view(atl_app_window(app));
	if (!window) {
		log_line("not shown: the app has no window");
		atl_upcall_shell_picked(request, NULL, 0);
		return;
	}
	struct pick *pick = g_new0(struct pick, 1);
	pick->request = request;
	GtkFileDialog *dialog = gtk_file_dialog_new();
	gtk_file_dialog_set_modal(dialog, TRUE);
	if (name) {
		char *file_name = g_strdelimit(g_strdup(name), "/", '_');
		gtk_file_dialog_set_initial_name(dialog, file_name);
		g_free(file_name);
	}
	if (kind == SHELL_PICK_CREATE) {
		gtk_file_dialog_set_title(dialog, "Save File");
		gtk_file_dialog_save(dialog, window, NULL, saved, pick);
	} else {
		GtkFileFilter *filter = filter_of(mimes, n_mimes);
		gtk_file_dialog_set_default_filter(dialog, filter);
		g_clear_object(&filter);
		gtk_file_dialog_set_title(dialog, multiple ? "Open Files" : "Open File");
		if (multiple)
			gtk_file_dialog_open_multiple(dialog, window, NULL, opened, pick);
		else
			gtk_file_dialog_open(dialog, window, NULL, opened_one, pick);
	}
	g_object_unref(dialog);
	log_line("shown");
}

void shell_release(uint64_t token) {}
