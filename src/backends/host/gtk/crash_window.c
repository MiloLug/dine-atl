/* SPDX-License-Identifier: MIT */
#define _GNU_SOURCE // POSIX_SPAWN_SETSID
#include <errno.h>
#include <fcntl.h>
#include <gtk/gtk.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <spawn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/pidfd.h>
#include <unistd.h>

#include "src/backends/ui/gtk/gtk_ui.h"

#include "crash_window.h"

#define APP_FD 3 // the crashed process, in the window's
#ifndef APP_END_MS
#define APP_END_MS 5000
#endif
#define STORE_SECONDS 10

#ifdef ATL_TEST_HOOKS
#include "src/api-impl-jni/generated_headers/android_atl_ATLTestHooks.h"
#include "src/api-impl-jni/util.h"
#include "src/shared/app.h"

extern GtkWidget *window; // the agent's: main.c's, which this process has no other use for
#endif

#define STARTER_STACK (64 * 1024)

static char **start_env;
static int own_pidfd = -1;

/* The window's process takes the priority of the thread that starts it, and a thread of an app may have
 * a low one, which only a privileged process can raise again. So a thread from the process's start,
 * with its priority, starts it. */
struct start {
	char *const *argv;
	int error;
	bool done;
};
static struct {
	pthread_mutex_t lock;
	pthread_cond_t changed;
	bool runs;
	struct start *next; // on its caller's stack
} starter = {.lock = PTHREAD_MUTEX_INITIALIZER, .changed = PTHREAD_COND_INITIALIZER};

static bool turned_off(void)
{
	const char *value = g_environ_getenv(start_env, "ATL_CRASH_WINDOW");
	return value && (g_str_equal(value, "0") || g_str_equal(value, "false"));
}

static int spawn(char *const *argv)
{
	posix_spawn_file_actions_t files;
	int error = posix_spawn_file_actions_init(&files);
	if (error)
		return error;
	posix_spawnattr_t attributes;
	error = posix_spawnattr_init(&attributes);
	if (error) {
		posix_spawn_file_actions_destroy(&files);
		return error;
	}
	sigset_t none;
	sigemptyset(&none);
	posix_spawnattr_setsigmask(&attributes, &none);
	posix_spawnattr_setflags(&attributes, POSIX_SPAWN_SETSID | POSIX_SPAWN_SETSIGMASK);
	error = posix_spawn_file_actions_adddup2(&files, own_pidfd, APP_FD);
	// who reads this process's output to its end doesn't wait for the window
	for (int fd = STDIN_FILENO; !error && fd <= STDERR_FILENO; fd++)
		error = posix_spawn_file_actions_addopen(&files, fd, "/dev/null", O_RDWR, 0);
	// before the exec: its linker needs free descriptors
	if (!error)
		error = posix_spawn_file_actions_addclosefrom_np(&files, APP_FD + 1);
	if (!error)
		error = posix_spawn(NULL, "/proc/self/exe", &files, &attributes, argv, start_env);
	posix_spawnattr_destroy(&attributes);
	posix_spawn_file_actions_destroy(&files);
	return error;
}

static void *run_starter(void *data)
{
	pthread_mutex_lock(&starter.lock);
	for (;;) {
		while (!starter.next)
			pthread_cond_wait(&starter.changed, &starter.lock);
		starter.next->error = spawn(starter.next->argv);
		starter.next->done = true;
		starter.next = NULL;
		pthread_cond_broadcast(&starter.changed);
	}
	return NULL;
}

void crash_window_init(void)
{
	start_env = g_get_environ();
	if (turned_off())
		return;
	own_pidfd = pidfd_open(getpid(), 0);
	if (own_pidfd < 0) {
		perror("warning: no crash window can be shown: pidfd_open");
		return;
	}
	pthread_attr_t attr;
	pthread_attr_init(&attr);
	pthread_attr_setstacksize(&attr, STARTER_STACK);
	pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
	// ART blocks some in its threads and waits for them: here SIGQUIT would end the process
	sigset_t all;
	sigfillset(&all);
	pthread_attr_setsigmask_np(&attr, &all);
	pthread_t thread;
	starter.runs = !pthread_create(&thread, &attr, run_starter, NULL);
	pthread_attr_destroy(&attr);
}

static int start_by_starter(char *const *argv)
{
	if (!starter.runs)
		return spawn(argv);
	struct start start = {.argv = argv};
	pthread_mutex_lock(&starter.lock);
	while (starter.next)
		pthread_cond_wait(&starter.changed, &starter.lock);
	starter.next = &start;
	pthread_cond_broadcast(&starter.changed);
	while (!start.done)
		pthread_cond_wait(&starter.changed, &starter.lock);
	pthread_mutex_unlock(&starter.lock);
	return start.error;
}

bool atl_crash_window(const struct atl_failure *failure, const char *report)
{
	if (turned_off())
		return false;
	int error = own_pidfd < 0 ? ENOSYS : 0;
	if (!error) {
		char *const argv[] = {
			"android-translation-layer", CRASH_WINDOW_OPTION, (char *)atl_failure_id(failure->code),
			(char *)(failure->app ?: ""), (char *)report, NULL,
		};
		error = start_by_starter(argv);
	}
	if (error)
		fprintf(stderr, "atl: can't show the crash window: %s\n", strerror(error));
	return !error;
}

#ifdef ATL_TEST_HOOKS
JNIEXPORT jboolean JNICALL Java_android_atl_ATLTestHooks_showCrashWindow(JNIEnv *env, jclass class, jstring report)
{
	char *path = jstring_to_utf8(env, report);
	if (!path && (*env)->ExceptionCheck(env))
		return false;
	bool started = atl_crash_window(&(struct atl_failure){.code = ATL_FAILURE_EXCEPTION, .app = atl_app_current()->label}, path);
	free(path);
	return started;
}
#endif

static const char *language(void)
{
	for (const char *const *name = g_get_language_names(); *name; name++) {
		if (g_str_equal(*name, "es") || g_str_equal(*name, "en"))
			return *name;
	}
	return NULL;
}

static GtkWidget *text_label(const char *text, const char *css_class)
{
	GtkWidget *label = gtk_label_new(text);
	gtk_label_set_wrap(GTK_LABEL(label), TRUE);
	gtk_label_set_wrap_mode(GTK_LABEL(label), PANGO_WRAP_WORD_CHAR);
	gtk_label_set_xalign(GTK_LABEL(label), 0);
	if (css_class)
		gtk_widget_add_css_class(label, css_class);
	return label;
}

// the report's text, or why it can't be read
static char *read_details(const char *report)
{
	char *text;
	gsize length;
	GError *error = NULL;
	if (!g_file_get_contents(report, &text, &length, &error)) {
		text = g_strdup(error->message);
		length = strlen(text);
		g_error_free(error);
	}
	char *valid = g_utf8_make_valid(text, length);
	g_free(text);
	return valid;
}

static GtkWidget *details_expander(const char *label, const char *details)
{
	GtkWidget *text = gtk_text_view_new();
	gtk_text_view_set_editable(GTK_TEXT_VIEW(text), FALSE);
	gtk_text_view_set_cursor_visible(GTK_TEXT_VIEW(text), FALSE);
	gtk_text_view_set_monospace(GTK_TEXT_VIEW(text), TRUE);
	gtk_text_buffer_set_text(gtk_text_view_get_buffer(GTK_TEXT_VIEW(text)), details, -1);
	GtkWidget *scroller = gtk_scrolled_window_new();
	gtk_scrolled_window_set_min_content_height(GTK_SCROLLED_WINDOW(scroller), 240);
	gtk_scrolled_window_set_has_frame(GTK_SCROLLED_WINDOW(scroller), TRUE);
	gtk_scrolled_window_set_child(GTK_SCROLLED_WINDOW(scroller), text);
	gtk_widget_set_vexpand(scroller, TRUE);
	GtkWidget *expander = gtk_expander_new(label);
	gtk_expander_set_child(GTK_EXPANDER(expander), scroller);
	return expander;
}

static void copy(GtkButton *button, gpointer details)
{
	gdk_clipboard_set_text(gtk_widget_get_clipboard(GTK_WIDGET(button)), details);
}

GtkWidget *crash_window_new(enum atl_failure_code code, const char *app, const char *report)
{
	const char *in = language();
	char title[256], *name = g_utf8_make_valid(app, -1);
	atl_failure_title(code, in, name, title, sizeof(title));
	g_free(name);

	GtkWidget *box = gtk_box_new(GTK_ORIENTATION_VERTICAL, 12);
	gtk_widget_set_margin_top(box, 18);
	gtk_widget_set_margin_bottom(box, 18);
	gtk_widget_set_margin_start(box, 18);
	gtk_widget_set_margin_end(box, 18);
	gtk_box_append(GTK_BOX(box), text_label(title, "title-2"));
	gtk_box_append(GTK_BOX(box), text_label(atl_failure_message(code, in), NULL));
	gtk_box_append(GTK_BOX(box), text_label(atl_failure_id(code), "dim-label"));

	GtkWidget *buttons = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, 6);
	gtk_widget_set_halign(buttons, GTK_ALIGN_END);
	if (report) {
		char *details = read_details(report);
		gtk_box_append(GTK_BOX(box), details_expander(atl_failure_label(ATL_LABEL_DETAILS, in), details));
		GtkWidget *copy_button = gtk_button_new_with_label(atl_failure_label(ATL_LABEL_COPY, in));
		g_signal_connect_data(copy_button, "clicked", G_CALLBACK(copy), details, (GClosureNotify)g_free, 0);
		gtk_box_append(GTK_BOX(buttons), copy_button);
	}
	GtkWidget *close_button = gtk_button_new_with_label(atl_failure_label(ATL_LABEL_CLOSE, in));
	gtk_box_append(GTK_BOX(buttons), close_button);
	gtk_box_append(GTK_BOX(box), buttons);

	GtkWidget *crash_window = gtk_window_new();
	gtk_window_set_title(GTK_WINDOW(crash_window), title);
	GtkWidget *header = gtk_header_bar_new();
	gtk_header_bar_set_title_widget(GTK_HEADER_BAR(header), gtk_label_new(NULL)); // the title is in the box
	gtk_window_set_titlebar(GTK_WINDOW(crash_window), header);
	gtk_window_set_default_size(GTK_WINDOW(crash_window), 480, -1);
	gtk_window_set_child(GTK_WINDOW(crash_window), box);
	gtk_window_set_focus(GTK_WINDOW(crash_window), close_button);
	g_signal_connect_swapped(close_button, "clicked", G_CALLBACK(gtk_window_close), crash_window);
	return crash_window;
}

static gboolean quit(gpointer loop)
{
	g_main_loop_quit(loop);
	return G_SOURCE_REMOVE;
}

static void stored(GObject *clipboard, GAsyncResult *result, gpointer loop)
{
	gdk_clipboard_store_finish(GDK_CLIPBOARD(clipboard), result, NULL); // not every desktop keeps it
	quit(loop);
}

// a copied report stays with the desktop after this process
static gboolean close_requested(GtkWindow *crash_window, gpointer loop)
{
	gdk_clipboard_store_async(gtk_widget_get_clipboard(GTK_WIDGET(crash_window)), G_PRIORITY_DEFAULT, NULL, stored, loop);
	g_timeout_add_seconds(STORE_SECONDS, quit, loop);
	return FALSE;
}

static void wait_for_app_end(void)
{
	gint64 deadline = g_get_monotonic_time() / 1000 + APP_END_MS, left = APP_END_MS;
	struct pollfd app = {APP_FD, POLLIN, 0};
	while (left > 0 && poll(&app, 1, left) < 0 && errno == EINTR)
		left = deadline - g_get_monotonic_time() / 1000;
	close(APP_FD);
}

int crash_window_main(int argc, char **argv)
{
	int code = 0;
	while (argc >= 2 && code < ATL_FAILURE_CODES && strcmp(atl_failure_id(code), argv[0]))
		code++;
	if (argc < 2 || code == ATL_FAILURE_CODES) {
		fprintf(stderr, "error: " CRASH_WINDOW_OPTION " takes a failure's code, the app's name and a report's path\n");
		return 1;
	}
	wait_for_app_end();
	// the GPU's driver can take seconds to start, and may be what failed
	g_setenv("GSK_RENDERER", "cairo", FALSE);
	if (!gtk_init_check())
		return 1;
	GMainLoop *loop = g_main_loop_new(NULL, FALSE);
	GtkWidget *crash_window = crash_window_new(code, argv[1], argc > 2 ? argv[2] : NULL);
	g_signal_connect(crash_window, "close-request", G_CALLBACK(close_requested), loop);
	gtk_window_present(GTK_WINDOW(crash_window));
#ifdef ATL_TEST_HOOKS
	const char *app_agent = getenv("ATL_DBG_AGENT"); // its process may still have the socket
	if (app_agent) {
		char *path = g_strconcat(app_agent, ".crash-window", NULL);
		g_setenv("ATL_DBG_AGENT", path, TRUE);
		g_free(path);
	}
	window = crash_window;
	agent_start();
#endif
	g_main_loop_run(loop);
	return 0;
}
