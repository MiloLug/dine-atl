/* SPDX-License-Identifier: MIT */
#define _GNU_SOURCE // pipe2
#include <errno.h>
#include <fcntl.h>
#include <getopt.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <unistd.h>

#include "src/api-impl-jni/app/android_app_Activity.h"
#include "src/api-impl-jni/defines.h"
#include "jni_calls.h"
#include "src/backends/ui/headless/input.h"
#include "src/shared/app.h"
#include "src/shared/host_linux.h"
#include "src/shared/nav.h"
#include "src/shared/startup.h"
#include "src/shared/test_fail.h"
#include "src/shared/test_hooks.h"
#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "host_cli.h"

/* Plain C entry for builds without a desktop toolkit: an app, in the one-process mode several, each
 * with its main activity or an instrumentation; or an install or uninstall into the prefix. */

#if ATL_ONE_PROCESS
#define MORE_APPS " [{-l ACTIVITY | --instrument CLASS} APK...]..."
#else
#define MORE_APPS ""
#endif
#define USAGE "usage: %s [-b] [-c] [-d DPI] [-X JVM_OPTION]... [-l ACTIVITY | --instrument CLASS] APK..." MORE_APPS "\n" \
              "       %s [-b] [-c] [-d DPI] [-X JVM_OPTION]... [-l ACTIVITY | --instrument CLASS] --package PACKAGE\n"                                \
              "       %s --install [--allow-fake-signature] [-X JVM_OPTION]... APK...\n"                                                           \
              "       %s --uninstall PACKAGE [-X JVM_OPTION]...\n"

// each app runs on its own thread, with the process main thread's stack size (host_linux.c)
#define APP_THREAD_STACK (8 * 1024 * 1024)

/* "insets" and 12 or 20 dp: system gestures, mandatory gestures, navigation bars, then status bars
 * and the IME (else none), each left top right bottom */
static bool parse_insets(const char *line, struct atl_window_insets *insets)
{
	if (strncmp(line, "insets ", 7))
		return false;
	struct atl_edges *edges[] = {&insets->system_gestures, &insets->mandatory_gestures, &insets->navigation_bars, &insets->status_bars, &insets->ime};
	float dp[20];
	int n = 0, used;
	for (const char *at = line + 7; n < 20 && sscanf(at, "%f%n", &dp[n], &used) == 1; at += used)
		n++;
	if (n != 12 && n != 20)
		return false;
	*insets = (struct atl_window_insets){0};
	for (int i = 0; i < n / 4; i++)
		*edges[i] = (struct atl_edges){dp[i * 4], dp[i * 4 + 1], dp[i * 4 + 2], dp[i * 4 + 3]};
	return true;
}

// "touch down|move|up|cancel <id> <x> <y>", px in the window
static bool parse_touch(struct ui_window *window, const char *line)
{
	static const char *const kinds[] = {[HEADLESS_TOUCH_DOWN] = "down", [HEADLESS_TOUCH_MOVE] = "move", [HEADLESS_TOUCH_UP] = "up", [HEADLESS_TOUCH_CANCEL] = "cancel"};
	char kind[8];
	int id;
	float x, y;
	if (sscanf(line, "touch %7s %d %f %f", kind, &id, &x, &y) != 4)
		return false;
	for (size_t i = 0; i < sizeof(kinds) / sizeof(*kinds); i++) {
		if (!strcmp(kind, kinds[i])) {
			headless_touch(window, i, id, x, y);
			return true;
		}
	}
	return false;
}

// "key down|up|cancel <keycode> [<meta> [<unicode>]]": KeyEvent's code and META_* flags, decimal;
// cancel is an UP of a press the system canceled
static bool parse_key(struct ui_window *window, const char *line)
{
	static const char *const kinds[] = {[HEADLESS_KEY_DOWN] = "down", [HEADLESS_KEY_UP] = "up", [HEADLESS_KEY_CANCEL] = "cancel"};
	char action[8];
	int code, meta = 0, unicode = 0;
	if (sscanf(line, "key %7s %d %d %d", action, &code, &meta, &unicode) < 2)
		return false;
	for (size_t i = 0; i < sizeof(kinds) / sizeof(*kinds); i++) {
		if (!strcmp(action, kinds[i])) {
			headless_key(window, i, code, meta, unicode);
			return true;
		}
	}
	return false;
}

// "\n" a newline, "\\" a backslash
static char *unescape(const char *text)
{
	char *out = malloc(strlen(text) + 1), *o = out;
	for (; *text; text++) {
		if (*text == '\\' && (text[1] == 'n' || text[1] == '\\'))
			*o++ = *++text == 'n' ? '\n' : '\\';
		else
			*o++ = *text;
	}
	*o = '\0';
	return out;
}

/* "text commit|compose <text>", "text delete <before> <after>", "text select <start> <end>",
 * "text tap <x> <y>", "text action|dismiss|hold|release": the keyboard's field, UTF-16 positions */
static bool parse_text(struct ui_window *window, const char *line)
{
	static const struct {
		const char *name;
		enum headless_text_what what;
	} kinds[] = {
		{"commit ", HEADLESS_TEXT_COMMIT}, {"compose ", HEADLESS_TEXT_COMPOSE}, {"delete ", HEADLESS_TEXT_DELETE}, {"select ", HEADLESS_TEXT_SELECT},
		{"tap ", HEADLESS_TEXT_TAP}, {"action", HEADLESS_TEXT_ACTION}, {"dismiss", HEADLESS_TEXT_DISMISS}, {"hold", HEADLESS_TEXT_HOLD},
		{"release", HEADLESS_TEXT_RELEASE},
	};
	if (strncmp(line, "text ", 5))
		return false;
	line += 5;
	for (size_t i = 0; i < sizeof(kinds) / sizeof(*kinds); i++) {
		size_t length = strlen(kinds[i].name);
		if (strncmp(line, kinds[i].name, length) || (kinds[i].name[length - 1] != ' ' && line[length]))
			continue;
		const char *rest = line + length;
		struct headless_text text = {.what = kinds[i].what, .text = ""};
		if (text.what == HEADLESS_TEXT_DELETE || text.what == HEADLESS_TEXT_SELECT) {
			if (sscanf(rest, "%d %d", &text.a, &text.b) != 2)
				return false;
		} else if (text.what == HEADLESS_TEXT_TAP) {
			if (sscanf(rest, "%f %f", &text.x, &text.y) != 2)
				return false;
		}
		char *unescaped = text.what == HEADLESS_TEXT_COMMIT || text.what == HEADLESS_TEXT_COMPOSE ? unescape(rest) : NULL;
		if (unescaped)
			text.text = unescaped;
		headless_text(window, &text);
		free(unescaped);
		return true;
	}
	return false;
}

static void command(void *data, char *line)
{
	struct atl_app *app = data;
	struct atl_window_insets insets;
	float width, height;
	if (!strcmp(line, "back"))
		atl_nav_back(app);
	else if (!strcmp(line, "minimize"))
		atl_nav_home(app);
	else if (!strcmp(line, "restore"))
		atl_nav_front(app);
	else if (parse_insets(line, &insets))
		atl_nav_set_insets(app, &insets);
	else if (sscanf(line, "size %f %f", &width, &height) == 2)
		atl_nav_set_window_size(app, width, height);
	else if (!strcmp(line, "night 0") || !strcmp(line, "night 1"))
		atl_nav_set_night(app, line[6] == '1' ? /*UI_MODE_NIGHT_YES*/ 0x20 : /*UI_MODE_NIGHT_NO*/ 0x10);
	else if (!strcmp(line, "dump"))
		atl_test_dump(app);
	else if (!strncmp(line, "fail ", 5) && atl_fail_command(app, line + 5))
		;
	else if (!strncmp(line, "tap ", 4))
		headless_tap(app->window, line + 4);
	else if (!strncmp(line, "answer ", 7))
		headless_answer(app, line + 7);
	else if (!parse_touch(app->window, line) && !parse_key(app->window, line) && !parse_text(app->window, line))
		fprintf(stderr, "commands: back, minimize, restore, insets <12 or 20 dp>, size <width> <height> (dp), night 0|1, dump, tap <text>, answer <label>, touch down|move|up|cancel <id> <x> <y>, "
		                "key down|up|cancel <code> [<meta> [<unicode>]], text commit|compose <text>, text delete <before> <after>, "
		                "text select <start> <end>, text tap <x> <y>, text action|dismiss|hold|release"
		                "%s; not \"%s\"\n",
		        ATL_ONE_PROCESS ? ", close, wait, start <activity> <apk>, fail <n> throw|stop, fail settle|end (test builds)" : "", line);
}

/* Lines of fd, one at a time; the loop slot has no fd watch. read(2), not getline: stdio holds stdin's lock
 * while it waits, and exit() takes every stream's lock to flush it, so an app exiting between lines
 * would hang (:=bug-tracker::ATL-188=:) */
static void read_lines(int fd, void (*take)(void *data, char *line), void *data)
{
	char *buf = NULL;
	size_t size = 0, len = 0;
	for (;;) {
		if (len + 1 >= size)
			buf = realloc(buf, size = size ? size * 2 : 1024);
		ssize_t n = read(fd, buf + len, size - len - 1);
		if (n <= 0) {
			if (n < 0 && errno == EINTR)
				continue;
			break;
		}
		len += n;
		char *start = buf, *end;
		while ((end = memchr(start, '\n', buf + len - start))) {
			*end = '\0';
			take(data, start);
			start = end + 1;
		}
		len -= start - buf;
		memmove(buf, start, len);
	}
	if (len) { // a last line with no newline, as getline returns it
		buf[len] = '\0';
		take(data, buf);
	}
	free(buf);
}

/* One app of the command line, where an -l or --instrument opens the next one, and the APKs after it are
 * its splits (APKs before the first opener belong to the first app); or of a `start` line. */
struct cli_app {
	struct cli_app *next; // of `later`
	int number;           // from 1, in the order they were added
	char **apks; // the base first
	int napks;
	const char *activity;        // NULL: the main activity
	const char *instrumentation; // NULL: none
	struct atl_app *app;
	bool prepared;
	pthread_t thread;
	int commands[2]; // one-process -c: a pipe of its lines: an app slow to take one holds up the others only once it is full
	bool closed;     // of the pipe's end that the stdin thread writes
};

static JavaVM *vm;
static bool commands;
static struct cli_app *apps; // the command line's
static int n_apps;
static struct cli_app *later; // of `start` lines, the newest first: the stdin thread's
static atomic_bool all_started;

static void app_started(const struct cli_app *cli)
{
	if (!ATL_ONE_PROCESS)
		return;
	printf("atl: app %d started: %s\n", cli->number, cli->app->package);
	fflush(stdout);
}

// -c: system navigation and input for the app (data), one command per line
static void *read_commands(void *data)
{
	struct cli_app *cli = data;
	read_lines(ATL_ONE_PROCESS ? cli->commands[0] : STDIN_FILENO, command, cli->app);
	if (ATL_ONE_PROCESS)
		close(cli->commands[0]);
	return NULL;
}

static void start_reader(void *(*reader)(void *data), void *data)
{
	pthread_t thread;
	if (pthread_create(&thread, NULL, reader, data)) {
		fprintf(stderr, "error: can't start a thread for commands\n");
		exit(1);
	}
	pthread_detach(thread);
}

// false: the app has ended before its loop
static bool start_code(JNIEnv *env, struct cli_app *cli)
{
	struct atl_app *app = cli->app;
	if (cli->instrumentation) {
		bool created = atl_instrumentation_create(env, app, cli->instrumentation);
		atl_watch_started(app);
		return created;
	}
	jobject main_activity = atl_activity_create_main(env, app, cli->activity, NULL);
	if (!main_activity)
		return false;
	activity_start(env, app, main_activity);
	(*env)->DeleteLocalRef(env, main_activity);
	return true;
}

// of an app that will read none
static void close_commands(struct cli_app *cli)
{
	if (ATL_ONE_PROCESS && commands)
		close(cli->commands[0]);
}

static void *run_app(void *data)
{
	struct cli_app *cli = data;
	struct atl_app *app = cli->app;
	bool reads = false;
	JNIEnv *env;
	JavaVMAttachArgs args = {.version = JNI_VERSION_1_6, .name = "main"};
	atl_watch_start(app);
	if ((*vm)->AttachCurrentThread(vm, (void **)&env, &args) != JNI_OK) {
		atl_app_start_failed(NULL, app, "its main thread can't attach to the VM");
		close_commands(cli);
		atl_app_main_over(app);
		return NULL;
	}
	if (!cli->prepared) // a later one: here, since the stdin thread isn't attached
		cli->prepared = atl_app_prepare(env, app, cli->apks, cli->napks, NULL) == 0;
	if (cli->prepared) {
		app_started(cli);
		atl_fail_at_start(app);
		if (atl_app_create(env, app, ui_window_new(app, NULL))) {
			reads = commands;
			if (reads)
				start_reader(read_commands, cli);
			if (start_code(env, cli))
				loop_main_run(app->loop);
		}
	}
	if (!reads)
		close_commands(cli);
	atl_app_main_over(app);
	atl_fail_print(app); // attached: the detach may let the process end
	// ART aborts the process when a thread it knows exits attached
	(*vm)->DetachCurrentThread(vm);
	return NULL;
}

// env: NULL on a thread not attached
static void start_main_thread(JNIEnv *env, struct cli_app *cli)
{
	pthread_attr_t attr;
	pthread_attr_init(&attr);
	pthread_attr_setstacksize(&attr, APP_THREAD_STACK);
	if (ATL_ONE_PROCESS) // nobody joins it
		pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
	if (pthread_create(&cli->thread, &attr, run_app, cli)) {
		cli->thread = 0;
		atl_app_start_failed(env, cli->app, "its main thread can't be started");
		close_commands(cli);
		atl_app_main_over(cli->app);
	}
	pthread_attr_destroy(&attr);
}

// "<activity> <apk>": one more app
static void start_later(const char *line)
{
	const char *apk = strchr(line, ' ');
	if (!apk || !apk[1] || !atomic_load(&all_started)) {
		fprintf(stderr, "commands: start <activity> <apk>, once the command line's apps have started; not \"start %s\"\n", line);
		return;
	}
	struct cli_app *cli = calloc(1, sizeof(*cli));
	char *activity = strndup(line, apk - line);
	char **apks = calloc(1, sizeof(*apks));
	if (!cli || !activity || !apks || !(apks[0] = strdup(apk + 1)) || pipe2(cli->commands, O_CLOEXEC))
		abort();
	cli->activity = activity;
	cli->apks = apks;
	cli->napks = 1;
	cli->app = atl_app_new();
	cli->number = cli_host_add(cli->app, apks[0]);
	if (!cli->number) {
		fprintf(stderr, "commands: every app has ended; not \"start %s\"\n", line);
		close(cli->commands[0]);
		close(cli->commands[1]);
		return;
	}
	cli->next = later;
	later = cli;
	start_main_thread(NULL, cli);
}

// NULL: none has that number
static struct cli_app *numbered(int n)
{
	if (n >= 1 && n <= n_apps)
		return &apps[n - 1];
	struct cli_app *cli = later;
	while (cli && cli->number != n)
		cli = cli->next;
	return cli;
}

// its thread for commands then ends
static void close_if_ended(struct cli_app *cli)
{
	if (cli->closed || !cli_host_ended(cli->app))
		return;
	close(cli->commands[1]);
	cli->closed = true;
}

// "@<n> <command>" for app n, from 1; without "@<n>" for app 1
static void route(void *data, char *line)
{
	int n = 1, skip = 0;
	const char *rest = line;
	for (int i = 0; i < n_apps; i++)
		close_if_ended(&apps[i]);
	for (struct cli_app *cli = later; cli; cli = cli->next)
		close_if_ended(cli);
	if (!strncmp(line, "start ", 6)) {
		start_later(line + 6);
		return;
	}
	if (*line == '@' && sscanf(line, "@%d %n", &n, &skip) == 1)
		rest += skip;
	struct cli_app *cli = *line == '@' && !skip ? NULL : numbered(n);
	if (!cli)
		fprintf(stderr, "commands: no such app, of %d; not \"%s\"\n", later ? later->number : n_apps, line);
	else if (cli_host_ended(cli->app))
		fprintf(stderr, "commands: app %d has ended; not \"%s\"\n", n, line);
	else if (!strcmp(rest, "close")) // here: the app may have no thread for commands yet, or a stuck main thread
		atl_app_close(cli->app);
#if ATL_ONE_PROCESS
	else if (!strcmp(rest, "wait"))
		atl_app_wait(cli->app);
#endif
	else {
		bool home = !strcmp(rest, "minimize");
		if (home || !strcmp(rest, "restore")) // at once, for the same reason
			atl_watch_shown(cli->app, !home);
		dprintf(cli->commands[1], "%s\n", rest);
	}
}

static void *read_stdin(void *data)
{
	read_lines(STDIN_FILENO, route, NULL);
	return NULL;
}

int main(int argc, char **argv)
{
	atl_linux_host_init();
#ifdef ATL_TEST_HOOKS
	// set by tools/dine dbg: Yama lets only ancestors attach otherwise, and its lldb is a sibling
	if (getenv("ATL_DBG_ATTACH"))
		prctl(PR_SET_PTRACER, PR_SET_PTRACER_ANY);
#endif

	struct atl_window_config window = {ATL_WINDOW_WIDTH_DEFAULT, ATL_WINDOW_HEIGHT_DEFAULT, ATL_DENSITY_DPI_DEFAULT, UI_DISPLAY_UNKNOWN};
	char **jvm_options = calloc(argc + 2, sizeof(*jvm_options));
	int n_jvm_options = 0;
	bool install = false;
	bool home_first = false; // -b: Home comes before the apps start
	bool allow_fake_signature = false;
	const char *uninstall = NULL;
	const char *package = NULL;
	apps = calloc(argc, sizeof(*apps));
	bool usage = false;
	static const struct option long_options[] = {
		{"instrument", required_argument, NULL, 'I'},
		{"install", no_argument, NULL, 'i'},
		{"allow-fake-signature", no_argument, NULL, 'F'},
		{"uninstall", required_argument, NULL, 'U'},
		{"package", required_argument, NULL, 'P'},
		{0},
	};
	int opt;
	// "-": APKs come in order (as 1), so each belongs to the app opened before it
	while ((opt = getopt_long(argc, argv, "-bcd:l:X:", long_options, NULL)) != -1) {
		struct cli_app *current = n_apps ? &apps[n_apps - 1] : NULL;
		switch (opt) {
			case 1:
				if (!current)
					current = &apps[n_apps++];
				if (!current->apks)
					current->apks = calloc(argc, sizeof(*current->apks));
				current->apks[current->napks++] = optarg;
				break;
			case 'I':
			case 'l':
				if (!current || current->activity || current->instrumentation)
					current = &apps[n_apps++];
				*(opt == 'I' ? &current->instrumentation : &current->activity) = optarg;
				break;
			case 'b':
				home_first = true;
				break;
			case 'c':
				commands = true;
				break;
			case 'i':
				install = true;
				break;
			case 'F':
				allow_fake_signature = true;
				break;
			case 'U':
				uninstall = optarg;
				break;
			case 'P':
				package = optarg;
				break;
			case 'd':
				window.density_dpi = atoi(optarg);
				usage |= window.density_dpi <= 0;
				break;
			case 'X':
				jvm_options[n_jvm_options++] = optarg;
				break;
			default:
				usage = true;
		}
	}
	bool app = !install && !uninstall;
	if (!ATL_ONE_PROCESS && app && n_apps > 1) {
		fprintf(stderr, "error: this build runs one app per process; several run in the one-process build (tools/dine linux build atl-headless-one)\n");
		return 1;
	}
	bool openers = false, apkless = false;
	for (int i = 0; i < n_apps; i++) {
		openers |= apps[i].activity || apps[i].instrumentation;
		apkless |= !apps[i].napks;
	}
	if (package) // its activity or instrumentation, if any, opened an app without APKs
		usage |= n_apps > 1 || (n_apps && apps[0].napks);
	else
		usage |= apkless;
	usage |= (n_apps > 0 && !package) + (package != NULL) + (uninstall != NULL) != 1 || (install && !n_apps) ||
	         (!app && (commands || openers || home_first)) || (install && n_apps > 1) || (allow_fake_signature && !install);
	if (usage) {
		fprintf(stderr, USAGE, argv[0], argv[0], argv[0], argv[0]);
		return 1;
	}
	if (ATL_ONE_PROCESS) { // after the user's: of an option given twice, ART takes the last
		jvm_options[n_jvm_options++] = "-Xint";
		jvm_options[n_jvm_options++] = "-Xusejit:false";
	}

	struct atl_paths paths;
	if (!app) {
		atl_prepare(&paths, false);
		JNIEnv *env = atl_vm_start(&paths, jvm_options, &window);
		atl_exit(env, install ? atl_install(env, apps[0].apks, apps[0].napks, allow_fake_signature) : atl_uninstall(env, uninstall));
	}
	if (!n_apps) // --package alone
		n_apps = 1;
	bool instrument = false;
	for (int i = 0; i < n_apps; i++)
		instrument |= apps[i].instrumentation != NULL;
	atl_prepare(&paths, instrument);
	JNIEnv *env = atl_vm_start(&paths, jvm_options, &window);
	(*env)->GetJavaVM(env, &vm);
	for (int i = 0; i < n_apps; i++) {
		apps[i].app = atl_app_new();
		apps[i].number = cli_host_add(apps[i].app, package ?: apps[i].apks[0]);
		if (home_first)
			atl_nav_home(apps[i].app);
		if (ATL_ONE_PROCESS && commands && pipe2(apps[i].commands, O_CLOEXEC))
			abort();
	}
	if (ATL_ONE_PROCESS && commands)
		start_reader(read_stdin, NULL);
	for (int i = 0; i < n_apps; i++) {
		apps[i].prepared = atl_app_prepare(env, apps[i].app, apps[i].apks, apps[i].napks, package) == 0;
		if (!apps[i].prepared) {
			close_commands(&apps[i]);
			atl_app_main_over(apps[i].app);
		}
	}
	if (!ATL_ONE_PROCESS && apps[0].prepared)
		atl_app_take_attaches(env, apps[0].app);

	for (int i = 0; i < n_apps; i++) {
		if (apps[i].prepared)
			start_main_thread(env, &apps[i]);
	}
	atomic_store(&all_started, true);
	// with several apps a main thread that never returns keeps no process
	if (!ATL_ONE_PROCESS && apps[0].thread)
		pthread_join(apps[0].thread, NULL);
	int exit_status = cli_host_wait();
	if (!ATL_ONE_PROCESS && exit_status == ATL_FAILED_STATUS) { // as Android ends a crashed process, without its shutdown hooks
		fflush(stdout);
		_exit(exit_status);
	}
	atl_exit(env, exit_status);
	return 0;
}
