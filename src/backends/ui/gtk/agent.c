/* SPDX-License-Identifier: MIT */
#include <errno.h>
#include <gtk/gtk.h>
#include <stdio.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

#include "src/api-impl-jni/app/android_app_Activity.h"
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"
#include "src/api-impl-jni/widgets/WrapperWidget.h"
#include "src/shared/app.h"
#include "src/shared/input.h"
#include "src/shared/windows.h"

#include "gtk_ui.h"

/* Debug agent behind `tools/dine dbg ui …` on the gtk build (ATL_DBG_AGENT), with uidrive's wire
 * format (PROTOCOL.md in github.com/MiloLug/dine-uidrive, which lists this agent's differences): one
 * request line, one JSON reply line per connection.
 *   ls               {"labels": [[isElement, label], …]}: the shown text of the app window, then of
 *                    the other toplevels; an element is one `activate` can act on
 *   activate N "LABEL"  acts on element N of the last walk if it still has LABEL: a view gets a tap
 *                    at its centre through Java's dispatch, an EditText GTK's focus, a dialog's own
 *                    button or row its activation; replies before the action runs. A view whose
 *                    centre an ancestor's bounds cut off gets {"error": "off screen: …"}
 *   insert N ["LABEL", "TEXT"]  inserts TEXT at the cursor of element N's EditText, focusing it
 *                    first; also run after the reply
 *   back             Android's Back, also run after the reply; its result is what it closed:
 *                    "menu", "dialog", "window" (another window over the activity), "activity" (it
 *                    finishes), or null
 *   settle MS        waits until the last action ran and the labels hold still, or MS pass (at most
 *                    10 s): {"labels", "settled", "ran", "result": back's, or the action's bool}
 *   at N "LABEL"     the centre of element N if it still has LABEL: {"x", "y"} px in the app window,
 *                    the space `touch` takes; "off screen" as activate's
 *   state N "LABEL"  element N's toolkit state if it still has LABEL: {"sensitive": GTK gives it
 *                    input (its ancestors too), "focused": it is its window's focus widget}
 *   touch down|move|up|cancel SEQ X Y  one pointer's event at X, Y px in the app window, through the
 *                    function GTK's own events reach (input_pointer); SEQ is the pointer's made-up
 *                    handle, 0 the mouse. Runs before the reply: {"ok": true, "claimed": whether the
 *                    gesture is Java's}
 *   key down|up KEYVAL KEYCODE [STATE]  one key event of the app window's key controllers (GDK keyval,
 *                    hardware keycode, GdkModifierType bits), the capture phase's and, when that
 *                    leaves it, the bubble phase's, as a key a text widget left goes on; runs before the
 *                    reply: {"ok": true, "handled": whether Java took it}
 *   dump             the app window's view tree on stdout, ending in "viewtree: end", once the main
 *                    loop has no ready work (at most 1 s, then "dump: busy: …" first); replies after
 *                    the print: {"ok": true}
 * A line that doesn't parse gets {"error": "usage: …"}, an unknown verb {"error": "unknown verb \"…\""},
 * a line over 4095 bytes or not UTF-8 an error saying so. */

extern GtkWidget *window; // the gtk host's app window

#define OFF_SCREEN "{\"error\":\"off screen: its centre is outside a parent's bounds\"}"

// main thread only
static GPtrArray *items;  // the last walk's labelled widgets, held
static GString *labels;   // their [isElement, label] pairs, as JSON
static char *before;      // labels when the last action was asked for
static char *result;      // that action's result as JSON; NULL until it ran

static void json_string(GString *out, const char *s)
{
	g_string_append_c(out, '"');
	for (; *s; s++) {
		if (*s == '"' || *s == '\\')
			g_string_append_printf(out, "\\%c", *s);
		else if ((unsigned char)*s < 0x20)
			g_string_append_printf(out, "\\u%04x", *s);
		else
			g_string_append_c(out, *s);
	}
	g_string_append_c(out, '"');
}

// 4 hex digits at s
static bool hex4(const char *s, unsigned *value)
{
	for (int i = 0; i < 4; i++) {
		if (!g_ascii_isxdigit(s[i]))
			return false;
	}
	*value = g_ascii_xdigit_value(s[0]) << 12 | g_ascii_xdigit_value(s[1]) << 8 | g_ascii_xdigit_value(s[2]) << 4 | g_ascii_xdigit_value(s[3]);
	return true;
}

// a JSON string at *p, as Python's json.dumps writes them (\u escapes, surrogate pairs); NULL if malformed
static char *parse_json_string(const char **p)
{
	const char *s = *p;
	while (*s == ' ')
		s++;
	if (*s++ != '"')
		return NULL;
	GString *out = g_string_new(NULL);
	while (*s && *s != '"') {
		if (*s != '\\') {
			g_string_append_c(out, *s++);
			continue;
		}
		s++;
		const char *plain = strchr("\"\\/bfnrt", *s);
		if (plain && *s) {
			g_string_append_c(out, "\"\\/\b\f\n\r\t"[plain - "\"\\/bfnrt"]);
			s++;
			continue;
		}
		// a NUL would cut the C string, a lone surrogate isn't UTF-8
		unsigned unit, low;
		if (*s != 'u' || !hex4(s + 1, &unit) || !unit || (unit >= 0xdc00 && unit < 0xe000))
			goto bad;
		s += 5;
		if (unit >= 0xd800 && unit < 0xdc00) {
			if (s[0] != '\\' || s[1] != 'u' || !hex4(s + 2, &low) || low < 0xdc00 || low >= 0xe000)
				goto bad;
			unit = 0x10000 + ((unit - 0xd800) << 10) + (low - 0xdc00);
			s += 6;
		}
		g_string_append_unichar(out, unit);
	}
	if (*s != '"')
		goto bad;
	*p = s + 1;
	return g_string_free(out, FALSE);
bad:
	g_string_free(out, TRUE);
	return NULL;
}

static bool on_screen(GtkWidget *widget)
{
	GtkWidget *native = GTK_WIDGET(gtk_widget_get_native(widget));
	graphene_rect_t bounds;
	if (!native || !gtk_widget_compute_bounds(widget, native, &bounds))
		return false;
	return bounds.origin.x < gtk_widget_get_width(native) && bounds.origin.y < gtk_widget_get_height(native)
	       && bounds.origin.x + bounds.size.width > 0 && bounds.origin.y + bounds.size.height > 0;
}

static bool actionable(GtkWidget *widget)
{
	return GTK_IS_TEXT(widget) || gtk_widget_get_ancestor(widget, wrapper_widget_get_type())
	       || gtk_widget_get_ancestor(widget, GTK_TYPE_BUTTON) || gtk_widget_get_ancestor(widget, GTK_TYPE_LIST_BOX_ROW);
}

// an EditText's hint stays in its label once it holds text, so `activate name` still finds it
static char *label_of(GtkWidget *widget)
{
	if (GTK_IS_LABEL(widget))
		return g_strdup(gtk_label_get_text(GTK_LABEL(widget)));
	const char *text = gtk_editable_get_text(GTK_EDITABLE(widget));
	const char *hint = gtk_text_get_placeholder_text(GTK_TEXT(widget)) ?: "";
	return *text && *hint ? g_strdup_printf("%s: %s", hint, text) : g_strdup(*text ? text : hint);
}

static void add_item(GtkWidget *widget)
{
	char *label = label_of(widget);
	if (*label && on_screen(widget)) {
		g_ptr_array_add(items, g_object_ref(widget));
		g_string_append_printf(labels, "%s[%s,", items->len > 1 ? "," : "", actionable(widget) ? "true" : "false");
		json_string(labels, label);
		g_string_append_c(labels, ']');
	}
	g_free(label);
}

static void walk_widget(GtkWidget *widget)
{
	if (!gtk_widget_get_mapped(widget))
		return;
	// a GtkText's placeholder is a child label
	if (GTK_IS_TEXT(widget) || GTK_IS_LABEL(widget)) {
		add_item(widget);
		return;
	}
	for (GtkWidget *child = gtk_widget_get_first_child(widget); child; child = gtk_widget_get_next_sibling(child))
		walk_widget(child);
}

static void walk(void)
{
	if (items)
		g_ptr_array_unref(items);
	items = g_ptr_array_new_with_free_func(g_object_unref);
	if (labels)
		g_string_free(labels, TRUE);
	labels = g_string_new("[");
	walk_widget(window);
	GList *toplevels = gtk_window_list_toplevels();
	for (GList *l = toplevels; l; l = l->next) {
		if (l->data != window)
			walk_widget(l->data);
	}
	g_list_free(toplevels);
	g_string_append_c(labels, ']');
}

static bool moving(void)
{
	return gtk_stack_get_transition_running(window_stack((struct ui_window *)window));
}

// GTK keeps a real press on an EditText; a dialog's own buttons and rows are GTK's
static bool activate(GtkWidget *widget)
{
	if (GTK_IS_TEXT(widget))
		return gtk_widget_grab_focus(widget);
	GtkWidget *view = gtk_widget_get_ancestor(widget, wrapper_widget_get_type());
	if (view)
		return input_tap(view);
	GtkWidget *control = gtk_widget_get_ancestor(widget, GTK_TYPE_BUTTON) ?: gtk_widget_get_ancestor(widget, GTK_TYPE_LIST_BOX_ROW);
	return control && gtk_widget_activate(control);
}

static bool insert(GtkWidget *widget, const char *text)
{
	if (!GTK_IS_TEXT(widget) || !(gtk_widget_has_focus(widget) || gtk_widget_grab_focus(widget)))
		return false;
	int position = gtk_editable_get_position(GTK_EDITABLE(widget));
	gtk_editable_insert_text(GTK_EDITABLE(widget), text, -1, &position);
	gtk_editable_set_position(GTK_EDITABLE(widget), position);
	return true;
}

struct call {
	void (*fn)(void *data);
	void *data;
	GMutex mutex;
	GCond cond;
	bool done;
};

static gboolean run_call(gpointer data)
{
	struct call *call = data;
	call->fn(call->data);
	g_mutex_lock(&call->mutex);
	call->done = true;
	g_cond_signal(&call->cond);
	g_mutex_unlock(&call->mutex);
	return G_SOURCE_REMOVE;
}

static void on_main(void (*fn)(void *data), void *data)
{
	struct call call = {.fn = fn, .data = data};
	g_mutex_init(&call.mutex);
	g_cond_init(&call.cond);
	// not g_main_context_invoke: the default context is this thread's too, and invoke runs the call
	// right here whenever the main thread lets go of it between iterations
	g_idle_add_full(G_PRIORITY_DEFAULT, run_call, &call, NULL);
	g_mutex_lock(&call.mutex);
	while (!call.done)
		g_cond_wait(&call.cond, &call.mutex);
	g_mutex_unlock(&call.mutex);
	g_mutex_clear(&call.mutex);
	g_cond_clear(&call.cond);
}

#define DUMP_WAIT_MS 1000

struct dump {
	int64_t deadline;
	GMutex mutex;
	GCond cond;
	bool done;
};

// Reposted behind whatever is ready, Java's due messages and the idles an action queues once it ran
// (the edit report after an insert): the agent's own DEFAULT idles would come ahead of them.
static gboolean run_dump(gpointer data)
{
	struct dump *dump = data;
	if (g_main_context_pending(NULL)) {
		if (atl_uptime_ms() < dump->deadline) {
			g_idle_add_full(G_PRIORITY_DEFAULT_IDLE, run_dump, dump, NULL);
			return G_SOURCE_REMOVE;
		}
		printf("dump: busy: the main loop stayed busy for %d ms\n", DUMP_WAIT_MS);
	}
	flockfile(stdout);
	ui_window_dump((struct ui_window *)window, stdout);
	funlockfile(stdout);
	g_mutex_lock(&dump->mutex);
	dump->done = true;
	g_cond_signal(&dump->cond);
	g_mutex_unlock(&dump->mutex);
	return G_SOURCE_REMOVE;
}

static void reply(int fd, const char *json)
{
	char *line = g_strconcat(json, "\n", NULL);
	for (size_t off = 0, len = strlen(line); off < len;) {
		ssize_t n = send(fd, line + off, len - off, MSG_NOSIGNAL);
		if (n <= 0)
			break;
		off += n;
	}
	g_free(line);
}

static void get_labels(void *data)
{
	walk();
	*(char **)data = g_strdup(labels->str);
}

struct feed_key {
	int action;
	guint keyval, keycode;
	GdkModifierType state;
	bool handled;
};

static void feed_key(void *data)
{
	struct feed_key *feed = data;
	GtkWindow *app_window = GTK_WINDOW(window);
	feed->handled = input_key(app_window, GTK_PHASE_CAPTURE, feed->keyval, feed->keycode, feed->state, feed->action)
	                || input_key(app_window, GTK_PHASE_BUBBLE, feed->keyval, feed->keycode, feed->state, feed->action);
}

struct action {
	enum { ACTION_ACTIVATE, ACTION_INSERT, ACTION_BACK } kind;
	int n;
	char *label; // the element's, as the caller saw it
	char *text;
	guint keyval, keycode; // ACTION_INSERT: a key pressed and released right after the text, in the same main-loop call; 0: none
	GtkWidget *widget;
};

static void action_free(struct action *action)
{
	g_clear_object(&action->widget);
	g_free(action->label);
	g_free(action->text);
	g_free(action);
}

// Back, run here since gtk's main thread is the Android one, and what it closed by the state just
// before and after; NULL: no menu, shown window or activity
static const char *back(void)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 4);
	jobject menu = jc_get_ATLLoadedApp_open_menu(env, host_app->record);
	jobject activity = host_app->front_activity ? (*env)->NewLocalRef(env, host_app->front_activity) : NULL;
	bool finishing = activity && jc_get_Activity_finishing(env, activity);
	size_t n;
	struct atl_subwindow **shown = windows_test_shown(host_app, &n);
	activity_back(host_app);
	const char *closed = windows_test_closed(shown, n);
	if (menu && !jc_get_ATLLoadedApp_open_menu(env, host_app->record))
		closed = "menu";
	else if (!closed && activity && !finishing && jc_get_Activity_finishing(env, activity))
		closed = "activity";
	clear_app_exception(env);
	free(shown);
	(*env)->PopLocalFrame(env, NULL);
	return closed;
}

static gboolean run_action(gpointer data)
{
	struct action *action = data;
	g_free(result);
	if (action->kind == ACTION_BACK) {
		const char *closed = back();
		result = closed ? g_strdup_printf("\"%s\"", closed) : g_strdup("null");
	} else if (action->kind == ACTION_ACTIVATE) {
		result = g_strdup(activate(action->widget) ? "true" : "false");
	} else {
		bool inserted = insert(action->widget, action->text);
		result = g_strdup(inserted ? "true" : "false");
		if (inserted && action->keyval) {
			feed_key(&(struct feed_key){.action = ATL_KEY_DOWN, .keyval = action->keyval, .keycode = action->keycode});
			feed_key(&(struct feed_key){.action = ATL_KEY_UP, .keyval = action->keyval, .keycode = action->keycode});
		}
	}
	action_free(action);
	return G_SOURCE_REMOVE;
}

static bool same_label(int n, const char *label)
{
	if (!items || n < 0 || n >= (int)items->len)
		return false;
	char *now = label_of(items->pdata[n]);
	bool same = !strcmp(now, label);
	g_free(now);
	return same;
}

// whether x, y (px in the widget's native) is inside every ancestor that clips it: Java's dispatch
// hit-tests each view, so a point outside one reaches another view; GTK clips at overflow hidden
static bool unclipped(GtkWidget *widget, double x, double y)
{
	GtkWidget *native = GTK_WIDGET(gtk_widget_get_native(widget));
	for (GtkWidget *parent = gtk_widget_get_parent(widget); parent && parent != native; parent = gtk_widget_get_parent(parent)) {
		float width = gtk_widget_get_width(parent), height = gtk_widget_get_height(parent);
		if (WRAPPER_IS_WIDGET(parent)) {
			// wrappers laid out from Java get allocated 0x0 and keep their size in real_width and real_height
			width = WRAPPER_WIDGET(parent)->real_width ?: width;
			height = WRAPPER_WIDGET(parent)->real_height ?: height;
		} else if (gtk_widget_get_overflow(parent) != GTK_OVERFLOW_HIDDEN) {
			continue;
		}
		graphene_point_t origin;
		if (!gtk_widget_compute_point(parent, native, &GRAPHENE_POINT_INIT(0, 0), &origin))
			return false;
		if (x < origin.x || x >= origin.x + width || y < origin.y || y >= origin.y + height)
			return false;
	}
	return true;
}

struct element_at {
	int n;
	const char *label;
	double x, y;
	bool ok, off_screen;
};

// the centre of the element in the app window, px
static void element_centre(void *data)
{
	struct element_at *at = data;
	if (!same_label(at->n, at->label))
		return;
	GtkWidget *widget = items->pdata[at->n];
	graphene_rect_t bounds;
	if (gtk_widget_get_native(widget) != GTK_NATIVE(window) || !gtk_widget_compute_bounds(widget, GTK_WIDGET(window), &bounds))
		return;
	at->x = bounds.origin.x + bounds.size.width / 2;
	at->y = bounds.origin.y + bounds.size.height / 2;
	at->off_screen = !unclipped(widget, at->x, at->y);
	at->ok = true;
}

// whether activate's tap on a view (input_tap: its centre) lands outside an ancestor's bounds
static bool tap_off_screen(GtkWidget *widget)
{
	if (GTK_IS_TEXT(widget))
		return false;
	GtkWidget *view = gtk_widget_get_ancestor(widget, wrapper_widget_get_type());
	if (!view)
		return false;
	WrapperWidget *wrapper = WRAPPER_WIDGET(view);
	float width = wrapper->real_width ?: gtk_widget_get_width(view);
	float height = wrapper->real_height ?: gtk_widget_get_height(view);
	graphene_point_t centre;
	if (!gtk_widget_compute_point(view, GTK_WIDGET(gtk_widget_get_native(view)), &GRAPHENE_POINT_INIT(width / 2, height / 2), &centre))
		return false;
	return !unclipped(view, centre.x, centre.y);
}

struct element_state {
	int n;
	const char *label;
	bool sensitive, focused, ok;
};

static void element_state(void *data)
{
	struct element_state *state = data;
	if (!same_label(state->n, state->label))
		return;
	GtkWidget *widget = items->pdata[state->n];
	state->sensitive = gtk_widget_is_sensitive(widget);
	GtkRoot *root = gtk_widget_get_root(widget);
	state->focused = root && gtk_root_get_focus(root) == widget; // gtk_widget_has_focus needs an active window
	state->ok = true;
}

struct feed {
	enum input_pointer what;
	int sequence;
	double x, y;
	bool claimed;
};

static void feed_pointer(void *data)
{
	struct feed *feed = data;
	feed->claimed = input_pointer(feed->what, GTK_NATIVE(window), GINT_TO_POINTER(feed->sequence), feed->x, feed->y);
}

struct ask {
	struct action *action;
	bool ok, off_screen;
};

static void ask_action(void *data)
{
	struct ask *ask = data;
	struct action *action = ask->action;
	if (action->kind == ACTION_BACK) {
		walk();
	} else if (!same_label(action->n, action->label)) {
		return;
	} else if (action->kind == ACTION_ACTIVATE && tap_off_screen(items->pdata[action->n])) {
		ask->off_screen = true;
		return;
	} else {
		action->widget = g_object_ref(items->pdata[action->n]);
	}
	ask->ok = true;
	g_free(before);
	before = g_strdup(labels->str);
	g_clear_pointer(&result, g_free);
}

static void ask(int fd, struct action *action)
{
	struct ask ask = {.action = action};
	on_main(ask_action, &ask);
	reply(fd, ask.ok ? "{\"ok\":true}" : ask.off_screen ? OFF_SCREEN : "{\"error\":\"the screen changed since the last ls\"}");
	// After the reply: the action may end the process. It runs for a client that is gone, too.
	if (ask.ok)
		g_idle_add_full(G_PRIORITY_DEFAULT, run_action, action, NULL);
	else
		action_free(action);
}

struct snapshot {
	char *labels, *before, *result;
	bool moving;
};

static void get_snapshot(void *data)
{
	struct snapshot *snap = data;
	walk();
	snap->labels = g_strdup(labels->str);
	snap->before = g_strdup(before ?: "");
	snap->result = g_strdup(result);
	snap->moving = moving();
}

// The minimum wait when the screen looks unchanged: a new activity can show a frame or two after
// the action.
static void settle(int fd, int ms)
{
	gint64 start = g_get_monotonic_time();
	char *prev = NULL;
	struct snapshot snap = {0};
	bool settled = false;
	for (;;) {
		g_free(snap.labels);
		g_free(snap.before);
		g_free(snap.result);
		on_main(get_snapshot, &snap);
		gint64 elapsed_ms = (g_get_monotonic_time() - start) / 1000;
		if (snap.result && !snap.moving && prev && !strcmp(snap.labels, prev)
		    && (strcmp(snap.labels, snap.before) || elapsed_ms >= 300)) {
			settled = true;
			break;
		}
		if (elapsed_ms >= ms)
			break;
		g_free(prev);
		prev = g_strdup(snap.labels);
		g_usleep(100000);
	}
	char *json = g_strdup_printf("{\"labels\":%s,\"settled\":%s,\"ran\":%s,\"result\":%s}", snap.labels,
	                             settled ? "true" : "false", snap.result ? "true" : "false", snap.result ?: "null");
	reply(fd, json);
	g_free(json);
	g_free(prev);
	g_free(snap.labels);
	g_free(snap.before);
	g_free(snap.result);
}

// NULL when the connection ends before the newline, or (*too_long) when the line doesn't fit; the
// rest of a long line is read, since closing on unread bytes resets the connection before the reply
static char *read_line(int fd, bool *too_long)
{
	char buf[4096];
	for (size_t n = 0; n < sizeof(buf); n++) {
		if (recv(fd, buf + n, 1, 0) != 1)
			return NULL;
		if (buf[n] == '\n')
			return g_strndup(buf, n);
	}
	for (ssize_t got; (got = recv(fd, buf, sizeof(buf), 0)) > 0;) {
		if (memchr(buf, '\n', got)) {
			*too_long = true;
			break;
		}
	}
	return NULL;
}

static void fail(int fd, const char *error)
{
	GString *out = g_string_new("{\"error\":");
	json_string(out, error);
	g_string_append_c(out, '}');
	reply(fd, out->str);
	g_string_free(out, TRUE);
}

// the bound uidrive's iOS agent takes
static bool digits(const char *s)
{
	size_t len = strspn(s, "0123456789");
	return len > 0 && len < 9 && !s[len];
}

// "N <json>" after a verb: N, and *json past it
static bool index_arg(const char **rest, int *n)
{
	char *end;
	long value = strtol(*rest, &end, 10);
	if (end == *rest || *end != ' ' || value < 0 || value > 99999)
		return false;
	*n = value;
	*rest = end + 1;
	return true;
}

static void handle(int fd)
{
	bool too_long = false;
	char *line = read_line(fd, &too_long);
	if (!line) {
		if (too_long)
			fail(fd, "the request is over 4095 bytes");
		return;
	}
	if (!g_utf8_validate(line, -1, NULL)) {
		fail(fd, "the request isn't UTF-8");
		g_free(line);
		return;
	}
	size_t verb_len = strcspn(line, " ");
	char *verb = g_strndup(line, verb_len);
	const char *rest = line[verb_len] ? line + verb_len + 1 : NULL; // NULL: no arguments
	int n;
	if (!strcmp(verb, "ls")) {
		if (rest) {
			fail(fd, "usage: ls");
		} else {
			char *json;
			on_main(get_labels, &json);
			char *out = g_strdup_printf("{\"labels\":%s}", json);
			reply(fd, out);
			g_free(out);
			g_free(json);
		}
	} else if (!strcmp(verb, "back")) {
		if (rest)
			fail(fd, "usage: back");
		else
			ask(fd, g_memdup2(&(struct action){.kind = ACTION_BACK}, sizeof(struct action)));
	} else if (!strcmp(verb, "settle")) {
		if (rest && digits(rest))
			settle(fd, MIN(atoi(rest), 10000));
		else
			fail(fd, "usage: settle MS");
	} else if (!strcmp(verb, "activate")) {
		char *label = rest && index_arg(&rest, &n) ? parse_json_string(&rest) : NULL;
		if (label)
			ask(fd, g_memdup2(&(struct action){.kind = ACTION_ACTIVATE, .n = n, .label = label}, sizeof(struct action)));
		else
			fail(fd, "usage: activate N \"LABEL\"");
	} else if (!strcmp(verb, "at")) {
		char *label = rest && index_arg(&rest, &n) ? parse_json_string(&rest) : NULL;
		if (!label) {
			fail(fd, "usage: at N \"LABEL\"");
		} else {
			struct element_at at = {.n = n, .label = label};
			on_main(element_centre, &at);
			char *json = !at.ok        ? g_strdup("{\"error\":\"the screen changed since the last ls\"}")
			             : at.off_screen ? g_strdup(OFF_SCREEN)
			                             : g_strdup_printf("{\"x\":%.2f,\"y\":%.2f}", at.x, at.y);
			reply(fd, json);
			g_free(json);
			g_free(label);
		}
	} else if (!strcmp(verb, "state")) {
		char *label = rest && index_arg(&rest, &n) ? parse_json_string(&rest) : NULL;
		if (!label) {
			fail(fd, "usage: state N \"LABEL\"");
		} else {
			struct element_state state = {.n = n, .label = label};
			on_main(element_state, &state);
			char *json = state.ok ? g_strdup_printf("{\"sensitive\":%s,\"focused\":%s}", state.sensitive ? "true" : "false", state.focused ? "true" : "false")
			                      : g_strdup("{\"error\":\"the screen changed since the last ls\"}");
			reply(fd, json);
			g_free(json);
			g_free(label);
		}
	} else if (!strcmp(verb, "touch")) {
		static const char *const kinds[] = {[INPUT_POINTER_DOWN] = "down", [INPUT_POINTER_MOVE] = "move", [INPUT_POINTER_UP] = "up", [INPUT_POINTER_CANCEL] = "cancel"};
		char kind[8];
		struct feed feed;
		bool known = false;
		if (sscanf(line, "touch %7s %d %lf %lf", kind, &feed.sequence, &feed.x, &feed.y) == 4) {
			for (int i = 0; i < 4 && !known; i++) {
				known = !strcmp(kind, kinds[i]);
				feed.what = i;
			}
		}
		if (known) {
			on_main(feed_pointer, &feed);
			char *json = g_strdup_printf("{\"ok\":true,\"claimed\":%s}", feed.claimed ? "true" : "false");
			reply(fd, json);
			g_free(json);
		} else {
			fail(fd, "usage: touch down|move|up|cancel SEQ X Y");
		}
	} else if (!strcmp(verb, "key")) {
		char kind[8];
		struct feed_key feed = {0};
		unsigned keyval, keycode, state = 0;
		if (sscanf(line, "key %7s %u %u %u", kind, &keyval, &keycode, &state) >= 3 && (!strcmp(kind, "down") || !strcmp(kind, "up"))) {
			feed.action = !strcmp(kind, "down") ? ATL_KEY_DOWN : ATL_KEY_UP;
			feed.keyval = keyval;
			feed.keycode = keycode;
			feed.state = state;
			on_main(feed_key, &feed);
			char *json = g_strdup_printf("{\"ok\":true,\"handled\":%s}", feed.handled ? "true" : "false");
			reply(fd, json);
			g_free(json);
		} else {
			fail(fd, "usage: key down|up KEYVAL KEYCODE [STATE]");
		}
	} else if (!strcmp(verb, "dump")) {
		struct dump dump = {.deadline = atl_uptime_ms() + DUMP_WAIT_MS};
		g_mutex_init(&dump.mutex);
		g_cond_init(&dump.cond);
		g_idle_add_full(G_PRIORITY_DEFAULT_IDLE, run_dump, &dump, NULL);
		g_mutex_lock(&dump.mutex);
		while (!dump.done)
			g_cond_wait(&dump.cond, &dump.mutex);
		g_mutex_unlock(&dump.mutex);
		g_mutex_clear(&dump.mutex);
		g_cond_clear(&dump.cond);
		reply(fd, "{\"ok\":true}");
	} else if (!strcmp(verb, "insert")) {
		char *label = NULL, *text = NULL;
		unsigned keyval = 0, keycode = 0;
		int parsed = 0;
		// ["LABEL", "TEXT"], or ["LABEL", "TEXT", KEYVAL, KEYCODE]: the key follows the text in one call
		if (rest && index_arg(&rest, &n) && *rest++ == '[' && (label = parse_json_string(&rest)) && *rest++ == ','
		    && (text = parse_json_string(&rest))
		    && (*rest == ']' || (sscanf(rest, ",%u,%u]%n", &keyval, &keycode, &parsed) == 2 && rest[parsed] == '\0'))) {
			ask(fd, g_memdup2(&(struct action){.kind = ACTION_INSERT, .n = n, .label = label, .text = text, .keyval = keyval, .keycode = keycode},
			                  sizeof(struct action)));
		} else {
			g_free(label);
			g_free(text);
			fail(fd, "usage: insert N [\"LABEL\", \"TEXT\"[, KEYVAL, KEYCODE]]");
		}
	} else {
		// a gesture line missing its space would echo its whole JSON
		GString *error = g_string_new("unknown verb \"");
		if (g_utf8_strlen(verb, -1) > 32) {
			g_string_append_len(error, verb, g_utf8_offset_to_pointer(verb, 32) - verb);
			g_string_append(error, "…");
		} else {
			g_string_append(error, verb);
		}
		g_string_append_c(error, '"');
		fail(fd, error->str);
		g_string_free(error, TRUE);
	}
	g_free(verb);
	g_free(line);
}

static gpointer serve(gpointer data)
{
	int listener = GPOINTER_TO_INT(data);
	for (;;) {
		int fd = accept(listener, NULL, NULL);
		if (fd < 0) {
			if (errno == EINTR)
				continue;
			fprintf(stderr, "dbg agent: accept: %s\n", strerror(errno));
			return NULL;
		}
		handle(fd);
		close(fd);
	}
}

void agent_start(void)
{
	static bool started;
	const char *path = getenv("ATL_DBG_AGENT");
	if (!path || started)
		return;
	started = true;
	// Yama lets only ancestors attach otherwise; the debug server's lldb is a sibling
	prctl(PR_SET_PTRACER, PR_SET_PTRACER_ANY);
	struct sockaddr_un addr = {.sun_family = AF_UNIX};
	int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
	if (strlen(path) >= sizeof(addr.sun_path)) {
		fprintf(stderr, "dbg agent: socket path too long: %s\n", path);
		close(fd);
		return;
	}
	strcpy(addr.sun_path, path);
	unlink(path);
	if (bind(fd, (struct sockaddr *)&addr, sizeof(addr)) || listen(fd, 8)) {
		fprintf(stderr, "dbg agent: can't listen on %s: %s\n", path, strerror(errno));
		close(fd);
		return;
	}
	g_thread_unref(g_thread_new("dbg agent", serve, GINT_TO_POINTER(fd)));
}
