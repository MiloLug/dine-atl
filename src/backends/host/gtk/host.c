/* SPDX-License-Identifier: MIT */
#include <errno.h>
#include <gtk/gtk.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/upcall.h"
#include "src/slots/host.h"

#include "crash_window.h"
#include "host_gtk.h"

static GApplication *application; // set before the app runs

bool host_task_to_back(struct atl_app *app)
{
	return false;
}

void host_task_moved(struct atl_app *app, bool front, bool by_host) {}

void host_gesture_exclusion_changed(struct atl_app *app, const struct atl_gesture_exclusion *exclusion) {}

static gboolean quit(gpointer data)
{
	g_application_quit(application);
	return G_SOURCE_REMOVE;
}

void host_app_end(struct atl_app *app)
{
	g_idle_add_full(G_PRIORITY_DEFAULT, quit, NULL, NULL);
}

void host_app_ending(struct atl_app *app) {}

void host_app_failed(struct atl_app *app, const struct atl_failure *failure, const char *report)
{
	atl_crash_window(failure, report);
}

void host_failed_outside(const char *report) {}

static int end_status;

// main ends the process
void host_app_ended(struct atl_app *app, const struct atl_failure *failure, const char *report, int status)
{
	end_status = status;
}

int host_gtk_end_status(void)
{
	return end_status;
}

void host_keep_screen_on(struct atl_app *app, bool on)
{
	static guint cookie;
	if (on && !cookie) {
		cookie = gtk_application_inhibit(GTK_APPLICATION(application), gtk_application_get_active_window(GTK_APPLICATION(application)),
		                                 GTK_APPLICATION_INHIBIT_IDLE | GTK_APPLICATION_INHIBIT_SUSPEND, "the app keeps the screen on");
	} else if (!on && cookie) {
		gtk_application_uninhibit(GTK_APPLICATION(application), cookie);
		cookie = 0;
	}
}

/* The screen's brightness: GNOME's power settings in percent, or a backlight's own units.
 *
 * What the desktop had is in a file per process that changed it, "<way> <level>" with GNOME_WAY or
 * the backlight's directory as the way: a process that finds a dead one's file gives it back. */

#define GNOME_WAY  "gnome"
#define BACKLIGHTS "/sys/class/backlight"
#define SAVED      "atl-brightness-"
#define BUS_WAIT_MS 1000

struct brightness {
	char *way;
	int level;
};

static struct brightness original; // the desktop's, while this process has another; way NULL: it has none

static GVariant *power_call(const char *method, GVariant *parameters)
{
	GDBusConnection *bus = g_bus_get_sync(G_BUS_TYPE_SESSION, NULL, NULL);
	if (!bus) {
		g_variant_unref(g_variant_ref_sink(parameters));
		return NULL;
	}
	GVariant *reply = g_dbus_connection_call_sync(bus, "org.gnome.SettingsDaemon.Power", "/org/gnome/SettingsDaemon/Power",
	                                              "org.freedesktop.DBus.Properties", method, parameters, NULL, G_DBUS_CALL_FLAGS_NO_AUTO_START,
	                                              BUS_WAIT_MS, NULL, NULL);
	g_object_unref(bus);
	return reply;
}

#define POWER_SCREEN "org.gnome.SettingsDaemon.Power.Screen"

static int gnome_get(void) // -1: no such service, or a screen without brightness
{
	GVariant *reply = power_call("Get", g_variant_new("(ss)", POWER_SCREEN, "Brightness"));
	if (!reply)
		return -1;
	int level = -1;
	GVariant *value = NULL;
	if (g_variant_is_of_type(reply, G_VARIANT_TYPE("(v)")))
		g_variant_get(reply, "(v)", &value);
	if (value && g_variant_is_of_type(value, G_VARIANT_TYPE_INT32))
		level = g_variant_get_int32(value);
	g_clear_pointer(&value, g_variant_unref);
	g_variant_unref(reply);
	return level;
}

static int file_number(const char *dir, const char *name) // -1: none
{
	char *path = g_build_filename(dir, name, NULL), *text = NULL;
	int number = g_file_get_contents(path, &text, NULL, NULL) ? atoi(text) : -1;
	g_free(text);
	g_free(path);
	return number;
}

static void set_level(const struct brightness *brightness)
{
	if (!strcmp(brightness->way, GNOME_WAY)) {
		GVariant *reply = power_call("Set", g_variant_new("(ssv)", POWER_SCREEN, "Brightness", g_variant_new_int32(brightness->level)));
		g_clear_pointer(&reply, g_variant_unref);
		return;
	}
	char *path = g_build_filename(brightness->way, "brightness", NULL);
	FILE *file = fopen(path, "w");
	g_free(path);
	if (!file)
		return;
	fprintf(file, "%d", brightness->level);
	fclose(file);
}

// the desktop's level now; false: this machine has no way to set one
static bool read_level(struct brightness *brightness)
{
	int level = gnome_get();
	if (level >= 0) {
		*brightness = (struct brightness){g_strdup(GNOME_WAY), level};
		return true;
	}
	GDir *dir = g_dir_open(BACKLIGHTS, 0, NULL);
	bool found = false;
	for (const char *name; dir && !found && (name = g_dir_read_name(dir));) {
		char *way = g_build_filename(BACKLIGHTS, name, NULL), *file = g_build_filename(way, "brightness", NULL);
		level = file_number(way, "brightness");
		found = level >= 0 && !access(file, W_OK);
		if (found)
			*brightness = (struct brightness){g_strdup(way), level};
		g_free(file);
		g_free(way);
	}
	if (dir)
		g_dir_close(dir);
	return found;
}

static char *saved_path(int pid)
{
	return g_strdup_printf("%s/" SAVED "%d", g_get_user_runtime_dir(), pid);
}

static bool read_saved(int pid, struct brightness *brightness)
{
	char *path = saved_path(pid), *text = NULL;
	char *space = g_file_get_contents(path, &text, NULL, NULL) ? strrchr(text, ' ') : NULL;
	if (space)
		*brightness = (struct brightness){g_strndup(text, space - text), atoi(space + 1)};
	g_free(text);
	g_free(path);
	return space != NULL;
}

/* The level that another process keeps, a live one's, or a dead one's when dead: the files of all dead ones then go. */
static bool take_saved(bool dead, struct brightness *brightness)
{
	GDir *dir = g_dir_open(g_get_user_runtime_dir(), 0, NULL);
	bool found = false;
	for (const char *name; dir && (dead || !found) && (name = g_dir_read_name(dir));) {
		int pid = g_str_has_prefix(name, SAVED) ? atoi(name + strlen(SAVED)) : 0;
		if (pid <= 0 || pid == getpid() || (kill(pid, 0) && errno == ESRCH) != dead)
			continue;
		if (!found)
			found = read_saved(pid, brightness);
		if (dead) {
			char *path = saved_path(pid);
			unlink(path);
			g_free(path);
		}
	}
	if (dir)
		g_dir_close(dir);
	return found;
}

static void restore_brightness(void)
{
	if (!original.way)
		return;
	char *path = saved_path(getpid());
	unlink(path);
	g_free(path);
	struct brightness other;
	if (take_saved(false, &other)) // it gives the desktop's level back when it ends
		g_free(other.way);
	else
		set_level(&original);
	g_clear_pointer(&original.way, g_free);
}

static bool keep_original(void)
{
	if (original.way)
		return true;
	if (!take_saved(false, &original) && !read_level(&original))
		return false;
	char *path = saved_path(getpid()), *text = g_strdup_printf("%s %d", original.way, original.level);
	g_file_set_contents(path, text, -1, NULL);
	g_free(text);
	g_free(path);
	return true;
}

void host_screen_brightness(struct atl_app *app, float brightness)
{
	if (brightness < 0) {
		restore_brightness();
		return;
	}
	if (!keep_original())
		return;
	int max = !strcmp(original.way, GNOME_WAY) ? 100 : file_number(original.way, "max_brightness");
	int level = CLAMP((int)(brightness * max + .5f), MAX(1, max / 100), MAX(1, max)); // 0 turns some panels off
	set_level(&(struct brightness){original.way, level});
}

void host_gtk_init(GApplication *gtk_application)
{
	application = gtk_application;
	struct brightness left;
	if (take_saved(true, &left)) {
		struct brightness other;
		if (take_saved(false, &other))
			g_free(other.way);
		else
			set_level(&left);
		g_free(left.way);
	}
	g_signal_connect(application, "shutdown", G_CALLBACK(restore_brightness), NULL);
}
