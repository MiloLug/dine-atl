/* SPDX-License-Identifier: MIT */
/* The records (records/ui.c) as C uses them after a failure: a root Java never made, and a window that is
 * closed. The hooks read the root at once, as uikit's do. */

#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/backends/ui/records/records.h"
#include "src/shared/app.h"
#include "src/shared/upcall.h"
#include "src/shared/windows.h"
#include "src/slots/gfx.h"
#include "src/slots/loop.h"

static int failures;
static const char *step;

#define CHECK(condition) do { \
		if (!(condition)) { \
			printf("%s: line %d: %s\n", step, __LINE__, #condition); \
			failures++; \
		} \
	} while (0)

// the backend

static int hooks; // calls of the window's hooks
static bool closed;

static void window_hook(void)
{
	CHECK(!closed); // records_window_closed is the last one
	hooks++;
}

static void root_hook(const struct ui_view *root)
{
	CHECK(root->visibility == UI_VIEW_VISIBLE);
	window_hook();
}

void records_window_created(struct ui_window *window, void *surface) {}
void records_root_added(struct ui_window *window, struct ui_view *root) { root_hook(root); }
void records_root_shown(struct ui_window *window, struct ui_view *root) { root_hook(root); }
void records_root_removed(struct ui_window *window, struct ui_view *root) { root_hook(root); }
void records_roots_changed(struct ui_window *window) { window_hook(); }
void records_frame_changed(struct ui_window *window) { window_hook(); }
void records_layout_done(struct ui_window *window) { window_hook(); }
void records_draw_done(struct ui_window *window) { window_hook(); }
void records_draw_wanted(struct ui_window *window) { window_hook(); }
void records_window_detached(struct ui_window *window) {}
void *records_host_view(struct ui_window *window) { return NULL; }
void records_window_closed(struct ui_window *window)
{
	window_hook();
	closed = true;
}

void records_view_created(struct ui_view *view) {}
void records_child_added(struct ui_view *parent, struct ui_view *child, size_t index) {}
void records_child_removed(struct ui_view *parent, struct ui_view *child) {}
void records_view_freed(struct ui_view *view) {}
void records_padding_changed(struct ui_view *view) {}
void records_background_changed(struct ui_view *view, uint32_t argb) {}
void records_visibility_changed(struct ui_view *view) {}
void records_progress_changed(struct ui_view *view) {}
void records_text_changed(struct ui_view *view) {}
void records_button_changed(struct ui_view *view) {}
void records_text_color_changed(struct ui_view *view, uint32_t argb) {}
void records_selectable_changed(struct ui_view *view) {}
void records_edit_config_changed(struct ui_view *view) {}
void records_edit_state_changed(struct ui_view *view, const char *text, int start, int end, uint32_t ack) {}
bool records_edit_keyboard(struct ui_view *view, bool shown) { return false; }
void records_text_extent(struct ui_view *view, int max_width, int *width, int *height) { *width = *height = 0; }
void records_view_drawn(struct ui_view *view) {}
void records_scroll_changed(struct ui_view *view, bool animated) {}

// the app: its loop holds one post

static struct ui_window *app_window;
static void (*posted)(void *data);
static void *posted_data;
static bool close_in_layout;

struct loop_main *atl_app_loop(struct atl_app *app) { return NULL; }
struct ui_window *atl_thread_app_window(void) { return app_window; }

bool loop_main_post(struct loop_main *loop, void (*fn)(void *data), void *data)
{
	CHECK(!posted);
	posted = fn;
	posted_data = data;
	return true;
}

static bool run_posted(void)
{
	void (*fn)(void *data) = posted;
	posted = NULL;
	if (fn)
		fn(posted_data);
	return fn;
}

const struct atl_window_config *atl_screen_get(void)
{
	static const struct atl_window_config screen = {.width = 100, .height = 100, .density_dpi = 160};
	return &screen;
}

int64_t atl_uptime_ms(void) { return 0; }
void atl_app_window_size(struct atl_app *app, int *width, int *height) { *width = *height = 100; }

// Java

static int layouts, cancels;

void atl_upcall_view_measure(struct atl_ref *view, int width_spec, int height_spec) {}
void atl_upcall_view_layout(struct atl_ref *view, int width, int height)
{
	layouts++;
	if (close_in_layout)
		ui_window_close(app_window);
}
void atl_upcall_view_draw(struct atl_ref *view, struct gfx_canvas *canvas) {}
void atl_upcall_view_compute_scroll(struct atl_ref *view) {}
void atl_upcall_window_ready(struct atl_app *app) {}
void atl_upcall_global_layout(struct atl_ref *observer) {}
bool atl_upcall_pre_draw(struct atl_ref *observer) { return false; }
void atl_upcall_frame_request(struct ui_window *window) {}
bool atl_upcall_touch(struct atl_ref *root, const struct atl_touch *touch) { return true; }
void atl_upcall_touch_posted(struct atl_app *app, struct atl_ref *root, const struct atl_touch *touch) { cancels++; }
bool atl_upcall_key(struct atl_ref *root, const struct atl_key *key) { return true; }
void atl_upcall_edit_report(struct atl_ref *view, const struct atl_edit_report *report) {}
struct atl_ref *atl_ref_dup(struct atl_ref *ref) { return ref; }
void atl_ref_free(struct atl_ref *ref) {}

// the windows over the activity: none here

void windows_place(struct atl_subwindow *window, int screen_width, int screen_height, struct atl_window_frame *frame)
{
	*frame = (struct atl_window_frame){0};
}
void windows_area(struct atl_app *app, const struct atl_subwindow *window, int *width, int *height) { *width = *height = 100; }
int windows_pan(struct atl_app *app, const struct atl_subwindow *window) { return 0; }
const struct atl_window_frame *windows_frame(const struct atl_subwindow *window)
{
	static const struct atl_window_frame frame;
	return &frame;
}
const struct ui_root *windows_touch_target(const struct ui_root *roots, size_t n, float x, float y) { return NULL; }
size_t windows_outside_touches(const struct ui_root *roots, size_t n, const struct ui_root *target, const struct atl_touch *down,
                               size_t *indexes, struct atl_touch *touches) { return 0; }
bool windows_in_chrome(const struct atl_subwindow *window, float x, float y) { return false; }

struct gfx_canvas *gfx_canvas_new(void) { return malloc(1); }
void gfx_canvas_free(struct gfx_canvas *canvas) { free(canvas); }
void gfx_drawable_ref(struct gfx_drawable *drawable) {}
void gfx_drawable_unref(struct gfx_drawable *drawable) {}

static struct ui_view *new_root(void)
{
	return ui_view_new((struct atl_ref *)&failures, "Root", &(struct ui_view_traits){.draws = true});
}

static void null_roots(void)
{
	step = "a NULL root";
	struct ui_view *root = new_root();
	ui_window_add_activity(app_window, root);
	ui_window_show_activity(app_window, root);
	CHECK(run_posted());
	records_touch(app_window, &(struct atl_touch){.action = ATL_ACTION_DOWN, .count = 1});
	int before = hooks;
	ui_window_add_activity(app_window, NULL);
	ui_window_show_activity(app_window, NULL);
	ui_window_remove_activity(app_window, NULL);
	CHECK(hooks == before);
	CHECK(app_window->shown == root && app_window->touched == root);
	CHECK(!posted && !cancels);

	step = "a remove with no touch";
	records_touch(app_window, &(struct atl_touch){.action = ATL_ACTION_UP, .count = 1});
	ui_window_remove_activity(app_window, NULL); // touched is NULL too
	CHECK(!cancels);

	step = "a root with no view";
	ui_window_set_roots(app_window, &(struct ui_root){0}, 1);
	int laid_out = layouts;
	CHECK(run_posted());
	CHECK(layouts == laid_out + 1); // the activity's alone
	ui_window_set_roots(app_window, NULL, 0);
	CHECK(run_posted());
}

static void closed_window(void)
{
	step = "a close in a layout pass";
	struct ui_view *root = app_window->shown;
	ui_view_request_layout(root);
	close_in_layout = true;
	CHECK(run_posted()); // records_layout_done would come after the close
	close_in_layout = false;
	CHECK(closed);

	step = "a closed window";
	ui_window_close(app_window); // no second records_window_closed
	ui_window_set_roots(app_window, &(struct ui_root){.view = root}, 1);
	ui_window_add_activity(app_window, root);
	ui_window_show_activity(app_window, root);
	ui_window_remove_activity(app_window, root);
	ui_window_set_frame(app_window, &(struct ui_frame){.has_color = true});
	ui_window_frame(app_window);
	records_draw_pass(app_window);
	ui_view_request_layout(root);
	ui_view_invalidate(root);
	CHECK(!posted);
	ui_window_unobserve(app_window, ui_window_observe(app_window, NULL, UI_OBSERVE_LAYOUT)); // still frees
}

int main(void)
{
	app_window = ui_window_new(NULL, NULL);
	null_roots();
	closed_window();
	if (!failures)
		printf("ok\n");
	return failures != 0;
}
