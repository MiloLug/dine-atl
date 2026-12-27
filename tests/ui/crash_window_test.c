/* SPDX-License-Identifier: MIT */
/* The crash window's texts and its copy, and the process it is started in: atl_crash_window runs this
 * test again, which then writes down what it was given, or waits as the crash window does. */

#define _GNU_SOURCE
#include <dirent.h>
#include <fcntl.h>
#include <gtk/gtk.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <sys/wait.h>
#include <unistd.h>

#include "src/backends/host/gtk/crash_window.h"

static int failures;

static void check_at(int line, bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: line %d: %s\n", line, what);
	}
}
#define CHECK(condition) check_at(__LINE__, condition, #condition)

static char dir[] = "/tmp/atl-crash-window-XXXXXX";

char *get_prefix_dir(void)
{
	return dir;
}

static bool is_text(GtkWidget *widget, const char *text)
{
	return GTK_IS_LABEL(widget) && g_str_equal(gtk_label_get_text(GTK_LABEL(widget)), text);
}

static bool is_view(GtkWidget *widget, const char *unused)
{
	return GTK_IS_TEXT_VIEW(widget);
}

static GtkWidget *find(GtkWidget *widget, bool (*matches)(GtkWidget *, const char *), const char *text)
{
	if (matches(widget, text))
		return widget;
	GtkWidget *found = NULL;
	for (GtkWidget *child = gtk_widget_get_first_child(widget); child && !found; child = gtk_widget_get_next_sibling(child))
		found = find(child, matches, text);
	return found;
}

static bool shows(GtkWidget *window, const char *text)
{
	return find(window, is_text, text) != NULL;
}

static void click(GtkWidget *window, const char *label)
{
	GtkWidget *text = find(window, is_text, label);
	g_signal_emit_by_name(gtk_widget_get_ancestor(text, GTK_TYPE_BUTTON), "clicked");
}

// g_free it; NULL: no details in this window
static char *details_of(GtkWidget *window)
{
	click(window, "Copy");
	GtkWidget *expander = gtk_widget_get_ancestor(find(window, is_text, "Details"), GTK_TYPE_EXPANDER);
	gtk_expander_set_expanded(GTK_EXPANDER(expander), TRUE);
	GtkWidget *view = find(gtk_expander_get_child(GTK_EXPANDER(expander)), is_view, NULL);
	char *text;
	g_object_get(gtk_text_view_get_buffer(GTK_TEXT_VIEW(view)), "text", &text, NULL);
	return text;
}

static void copied(GObject *clipboard, GAsyncResult *result, gpointer text)
{
	*(char **)text = gdk_clipboard_read_text_finish(GDK_CLIPBOARD(clipboard), result, NULL) ?: g_strdup("nothing");
}

static bool clipboard_holds(const char *wanted)
{
	char *text = NULL;
	gdk_clipboard_read_text_async(gdk_display_get_clipboard(gdk_display_get_default()), NULL, copied, &text);
	while (!text)
		g_main_context_iteration(NULL, TRUE);
	bool same = g_str_equal(text, wanted);
	g_free(text);
	return same;
}

static char *write_report(const char *text)
{
	char *path = g_build_filename(dir, "report.txt", NULL);
	g_file_set_contents(path, text, -1, NULL);
	return path;
}

static void test_languages(const char *report)
{
	static const struct {
		const char *all, *list;
		bool spanish;
	} rows[] = {
		{"es_ES.UTF-8", NULL, true}, {"es", NULL, true}, {"es_MX.UTF-8@x", NULL, true}, {"en_US.UTF-8", NULL, false},
		{"C.UTF-8", NULL, false}, {"et_EE.UTF-8", NULL, false}, {"de_DE.UTF-8", NULL, false},
		{"de_DE.UTF-8", "ca:es:en", true}, {"es_ES.UTF-8", "en:es", false},
	};
	for (size_t i = 0; i < G_N_ELEMENTS(rows); i++) {
		g_setenv("LC_ALL", rows[i].all, TRUE);
		if (rows[i].list)
			g_setenv("LANGUAGE", rows[i].list, TRUE);
		else
			g_unsetenv("LANGUAGE");
		GtkWidget *window = crash_window_new(ATL_FAILURE_NO_NATIVE_CODE, "Señal 😀", report);
		const char *title = rows[i].spanish ? "Señal 😀 se ha detenido" : "Señal 😀 has stopped";
		bool right = g_str_equal(gtk_window_get_title(GTK_WINDOW(window)), title) && shows(window, title) && shows(window, "A09")
		             && shows(window, atl_failure_message(ATL_FAILURE_NO_NATIVE_CODE, rows[i].spanish ? "es" : "en"))
		             && shows(window, rows[i].spanish ? "Detalles" : "Details") && shows(window, rows[i].spanish ? "Copiar" : "Copy")
		             && shows(window, rows[i].spanish ? "Cerrar" : "Close");
		if (!right) {
			printf("FAIL: the texts for LC_ALL=%s LANGUAGE=%s\n", rows[i].all, rows[i].list ?: "");
			failures++;
		}
		gtk_window_destroy(GTK_WINDOW(window));
	}
	g_setenv("LC_ALL", "C.UTF-8", TRUE);
	g_unsetenv("LANGUAGE");
}

static void test_details(void)
{
	char *path = write_report("code: A01\n\n\tat a.b(\xff)\n");
	GtkWidget *window = crash_window_new(ATL_FAILURE_EXCEPTION, "App \xff", path);
	CHECK(shows(window, "App \uFFFD has stopped"));
	char *text = details_of(window);
	CHECK(g_str_equal(text, "code: A01\n\n\tat a.b(\uFFFD)\n"));
	CHECK(clipboard_holds(text));
	g_free(text);
	gtk_window_destroy(GTK_WINDOW(window));

	unlink(path);
	window = crash_window_new(ATL_FAILURE_EXCEPTION, "App", path);
	CHECK(shows(window, "App has stopped") && shows(window, "A01"));
	text = details_of(window);
	CHECK(strstr(text, path) && strstr(text, "No such file"));
	CHECK(clipboard_holds(text));
	g_free(text);
	gtk_window_destroy(GTK_WINDOW(window));
	g_free(path);

	window = crash_window_new(ATL_FAILURE_EXCEPTION, "App", NULL);
	CHECK(shows(window, "App has stopped") && shows(window, "Close") && !shows(window, "Copy") && !shows(window, "Details"));
	gtk_window_destroy(GTK_WINDOW(window));
}

// the started process: its arguments and state, a line each; of one that waited, only that it then had no display
static int write_down(int argc, char **argv)
{
	int status = getenv("CRASH_WINDOW_TEST_WAITS") ? crash_window_main(argc - 2, argv + 2) : 0;
	FILE *out = fopen(getenv("CRASH_WINDOW_TEST_PART"), "w");
	if (status) {
		fprintf(out, "no display\n");
		fclose(out);
		return rename(getenv("CRASH_WINDOW_TEST_PART"), getenv("CRASH_WINDOW_TEST_OUT"));
	}
	for (int i = 1; i < argc; i++)
		fprintf(out, "arg %s\n", argv[i]);
	fprintf(out, "locale %s\n", getenv("LC_ALL") ?: "none");
	fprintf(out, "own session %d\n", getsid(0) == getpid());
	sigset_t blocked;
	sigprocmask(SIG_SETMASK, NULL, &blocked);
	fprintf(out, "blocked %d\n", sigismember(&blocked, SIGTERM));
	fprintf(out, "nice %d\n", getpriority(PRIO_PROCESS, 0));
	for (int fd = 0; fd < 3; fd++) {
		char *file = g_strdup_printf("/proc/self/fd/%d", fd), *target = g_file_read_link(file, NULL);
		fprintf(out, "fd %d %s\n", fd, target ?: "closed");
		g_free(target);
		g_free(file);
	}
	struct pollfd app = {3, POLLIN, 0};
	fprintf(out, "app runs %d\n", poll(&app, 1, 0) == 0);
	int others = 0;
	DIR *fds = opendir("/proc/self/fd");
	for (struct dirent *entry; (entry = readdir(fds));)
		others += atoi(entry->d_name) > 3 && atoi(entry->d_name) != dirfd(fds) && atoi(entry->d_name) != fileno(out);
	closedir(fds);
	fprintf(out, "other fds %d\n", others);
	fclose(out);
	rename(getenv("CRASH_WINDOW_TEST_PART"), getenv("CRASH_WINDOW_TEST_OUT"));
	return 0;
}

static char *started_with(const char *path)
{
	char *text = NULL;
	for (int i = 0; i < 1000 && !g_file_get_contents(path, &text, NULL, NULL); i++)
		g_usleep(10000);
	unlink(path);
	return text ?: g_strdup("nothing was started");
}

#define DESCRIPTORS 64

static bool start_without_descriptors(const struct atl_failure *failure, const char *report)
{
	int used[DESCRIPTORS], count = 0;
	while ((used[count] = dup(STDERR_FILENO)) >= 0) // not close-on-exec
		count++;
	bool started = atl_crash_window(failure, report);
	while (count)
		close(used[--count]);
	return started;
}

// a window that doesn't notice the app's end comes only after APP_END_MS, which is long in this test
static void test_app_end(const char *out)
{
	g_unsetenv("ATL_CRASH_WINDOW");
	pid_t app = fork();
	if (!app) {
		g_setenv("CRASH_WINDOW_TEST_WAITS", "1", TRUE);
		g_setenv("WAYLAND_DISPLAY", "/none", TRUE);
		g_unsetenv("DISPLAY");
		crash_window_init();
		_exit(!atl_crash_window(&(struct atl_failure){.code = ATL_FAILURE_EXCEPTION, .app = "App"}, NULL));
	}
	int status;
	CHECK(waitpid(app, &status, 0) == app && !status);
	char *got = started_with(out);
	CHECK(g_str_equal(got, "no display\n"));
	g_free(got);
}

struct nicer_start {
	const struct atl_failure *failure;
	const char *report;
	bool started;
};

static void *start_from_a_nicer_thread(void *data)
{
	struct nicer_start *start = data;
	setpriority(PRIO_PROCESS, gettid(), getpriority(PRIO_PROCESS, 0) + 3);
	start->started = start_without_descriptors(start->failure, start->report);
	return NULL;
}

// ART's threads block it and one waits for it
static void test_quit_signal(void)
{
	pid_t app = fork();
	if (!app) {
		sigset_t quit;
		sigemptyset(&quit);
		sigaddset(&quit, SIGQUIT);
		sigprocmask(SIG_BLOCK, &quit, NULL);
		crash_window_init();
		kill(getpid(), SIGQUIT);
		usleep(100000);
		_exit(sigtimedwait(&quit, NULL, &(struct timespec){1}) != SIGQUIT);
	}
	int status;
	CHECK(waitpid(app, &status, 0) == app && !status);
}

static void test_start(const char *out)
{
	g_setenv("LC_ALL", "es_ES.UTF-8", TRUE);
	g_unsetenv("ATL_CRASH_WINDOW");
	crash_window_init();
	g_setenv("LC_ALL", "C.UTF-8", TRUE);
	g_setenv("ATL_CRASH_WINDOW", "0", TRUE); // the app's own change
	sigset_t term, before;
	sigemptyset(&term);
	sigaddset(&term, SIGTERM);
	sigprocmask(SIG_BLOCK, &term, &before);
	struct rlimit limit;
	getrlimit(RLIMIT_NOFILE, &limit);
	limit.rlim_cur = DESCRIPTORS;
	setrlimit(RLIMIT_NOFILE, &limit);

	const struct atl_failure failure = {.code = ATL_FAILURE_JNI, .app = "Señal %s"};
	char *state = g_strdup_printf("locale es_ES.UTF-8\nown session 1\nblocked 0\nnice %d\nfd 0 /dev/null\nfd 1 /dev/null\n"
	                              "fd 2 /dev/null\napp runs 1\nother fds 0\n", getpriority(PRIO_PROCESS, 0));
	struct nicer_start start = {&failure, "/a report"};
	pthread_t thread;
	pthread_create(&thread, NULL, start_from_a_nicer_thread, &start);
	pthread_join(thread, NULL);
	CHECK(start.started);
	char *got = started_with(out), *want = g_strconcat("arg --crash-window\narg A04\narg Señal %s\narg /a report\n", state, NULL);
	CHECK(g_str_equal(got, want));
	if (!g_str_equal(got, want))
		printf("%s", got);
	g_free(want);
	g_free(got);

	CHECK(atl_crash_window(&(struct atl_failure){.code = ATL_FAILURE_OUTSIDE_APPS}, NULL));
	got = started_with(out);
	want = g_strconcat("arg --crash-window\narg D02\narg \n", state, NULL);
	CHECK(g_str_equal(got, want));
	g_free(want);
	g_free(got);
	g_free(state);
	sigprocmask(SIG_SETMASK, &before, NULL);

	struct rlimit none = {0, 0};
	setrlimit(RLIMIT_NPROC, &none);
	CHECK(!atl_crash_window(&failure, NULL));
}

static void test_switch(void)
{
	const struct atl_failure failure = {.code = ATL_FAILURE_EXCEPTION, .app = "App"};
	static const char *const off[] = {"0", "false"};
	for (size_t i = 0; i < G_N_ELEMENTS(off); i++) {
		g_setenv("ATL_CRASH_WINDOW", off[i], TRUE);
		crash_window_init();
		g_unsetenv("ATL_CRASH_WINDOW");
		CHECK(!atl_crash_window(&failure, NULL));
	}
}

int main(int argc, char **argv)
{
	if (argc > 1)
		return write_down(argc, argv);
	if (!mkdtemp(dir) || !gtk_init_check())
		return 1;
	char *report = write_report("a report\n");
	test_languages(report);
	unlink(report);
	g_free(report);
	test_details();
	test_switch();
	char *out = g_build_filename(dir, "started", NULL), *part = g_build_filename(dir, "part", NULL);
	g_setenv("CRASH_WINDOW_TEST_OUT", out, TRUE);
	g_setenv("CRASH_WINDOW_TEST_PART", part, TRUE);
	test_app_end(out);
	test_quit_signal();
	test_start(out); // last: it limits the descriptors and the processes
	g_free(part);
	g_free(out);
	rmdir(dir);
	return failures != 0;
}
