#include <errno.h>
#include <math.h>
#include <semaphore.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/shared/input.h"
#include "src/shared/upcall.h"
#include "src/shared/windows.h"
#include "src/slots/loop.h"

#include "../records/records.h"
#include "input.h"

/* No toolkit pans here: a gesture that starts on a scroll node and moves past the touch slop along
 * its axis is taken as UIKit's and GTK's scroll views take it, unless a view under the node asked
 * it not to (ui_scroll_disallow_intercept) or the node can't scroll. The app's touch is canceled
 * and the offset follows the first pointer, clamped to the child. */

#define TOUCH_SLOP_DP 8 // ViewConfiguration's

struct posted_touch {
	struct ui_window *window;
	enum headless_touch what;
	int id;
	float x, y;
};

// each app's Android main thread has its own
static __thread struct atl_touch touch; // the pointers that are down
static __thread struct ui_view *scroll; // the gesture's scroll node, or NULL
static __thread bool panning;
static __thread bool disallowed; // a view under the scroll node asked it not to take the gesture
static __thread float start_x, start_y;
static __thread int start_scroll_x, start_scroll_y;
static __thread int64_t key_down_time;

static bool contains(const struct ui_view *view, float x, float y)
{
	return view->visibility == UI_VIEW_VISIBLE && x >= view->left && x < view->right && y >= view->top && y < view->bottom;
}

// how far the child and the node's padding reach past the scroll node, px; margins don't count
static int scroll_range(const struct ui_view *view)
{
	if (!view->n_children)
		return 0;
	const struct ui_view *child = view->children[0];
	int extent = view->horizontal ? view->padding_left + child->right - child->left + view->padding_right
	                              : view->padding_top + child->bottom - child->top + view->padding_bottom;
	int size = view->horizontal ? view->right - view->left : view->bottom - view->top;
	return extent > size ? extent - size : 0;
}

// A ScrollView takes no drag while its content fits, as Android's ScrollView doesn't intercept
// then; a HorizontalScrollView takes it whatever its content
static bool takes_drag(const struct ui_view *view)
{
	return view->horizontal || view->scroll_y != 0 || scroll_range(view) > 0;
}

// the innermost scroll node that takes a drag holding the view the point hits; the point is in the
// parent's content
static struct ui_view *scroll_at(struct ui_view *view, float x, float y)
{
	float local_x = x - view->left + view->scroll_x;
	float local_y = y - view->top + view->scroll_y;
	for (size_t i = view->n_children; i-- > 0;) {
		struct ui_view *child = view->children[i];
		if (contains(child, local_x, local_y)) {
			struct ui_view *found = scroll_at(child, local_x, local_y);
			if (found)
				return found;
			break;
		}
	}
	return view->kind == NODE_SCROLL && takes_drag(view) ? view : NULL;
}

static void pan(float x, float y)
{
	int offset = scroll->horizontal ? start_scroll_x + (int)(start_x - x) : start_scroll_y + (int)(start_y - y);
	int range = scroll_range(scroll);
	offset = offset < 0 ? 0 : offset > range ? range : offset;
	int scroll_x = scroll->horizontal ? offset : scroll->scroll_x;
	int scroll_y = scroll->horizontal ? scroll->scroll_y : offset;
	if (scroll_x == scroll->scroll_x && scroll_y == scroll->scroll_y)
		return;
	scroll->scroll_x = scroll_x;
	scroll->scroll_y = scroll_y;
	atl_upcall_scrolled(scroll->ref, scroll_x, scroll_y);
}

static __thread struct ui_window *touch_window; // the gesture's: its first pointer's

static void deliver(int action)
{
	touch.action = action;
	touch.time = atl_uptime_ms();
	records_touch(touch_window, &touch);
}

static int pointer_index(int id)
{
	for (int i = 0; i < touch.count; i++) {
		if (touch.pointers[i].id == id)
			return i;
	}
	return -1;
}

static void pointer_down(const struct posted_touch *posted)
{
	if (pointer_index(posted->id) >= 0 || touch.count == ATL_POINTERS_MAX)
		return;
	int index = touch.count++;
	touch.pointers[index] = (struct atl_pointer){posted->id, posted->x, posted->y};
	if (touch.count > 1) {
		if (!panning)
			deliver(ATL_ACTION_POINTER_DOWN | index << ATL_ACTION_INDEX_SHIFT);
		return;
	}
	touch.down_time = atl_uptime_ms();
	struct ui_window *window = touch_window = posted->window;
	// the root the DOWN goes to, as records_touch picks it
	const struct ui_root *root = windows_touch_target(window->roots, window->n_roots, posted->x, posted->y);
	if (root) {
		const struct atl_window_frame *frame = windows_frame(root->window);
		scroll = scroll_at(root->view, posted->x - frame->left, posted->y - frame->top);
	} else {
		scroll = window->shown ? scroll_at(window->shown, posted->x, posted->y) : NULL;
	}
	panning = false;
	disallowed = false;
	start_x = posted->x;
	start_y = posted->y;
	if (scroll) {
		start_scroll_x = scroll->scroll_x;
		start_scroll_y = scroll->scroll_y;
	}
	deliver(ATL_ACTION_DOWN);
}

static void pointer_move(const struct posted_touch *posted, int index)
{
	touch.pointers[index].x = posted->x;
	touch.pointers[index].y = posted->y;
	if (scroll && !panning && !disallowed && index == 0) {
		float moved = scroll->horizontal ? posted->x - start_x : posted->y - start_y;
		if (fabsf(moved) > TOUCH_SLOP_DP * atl_screen_get()->density_dpi / 160.f) {
			panning = true;
			deliver(ATL_ACTION_CANCEL);
		}
	}
	if (!panning)
		deliver(ATL_ACTION_MOVE);
	else if (index == 0 && scroll)
		pan(posted->x, posted->y);
}

static void pointer_up(const struct posted_touch *posted, int index)
{
	touch.pointers[index].x = posted->x;
	touch.pointers[index].y = posted->y;
	if (posted->what == HEADLESS_TOUCH_CANCEL) {
		if (!panning)
			deliver(ATL_ACTION_CANCEL);
		touch.count = 0;
	} else {
		if (!panning)
			deliver(touch.count == 1 ? ATL_ACTION_UP : ATL_ACTION_POINTER_UP | index << ATL_ACTION_INDEX_SHIFT);
		memmove(&touch.pointers[index], &touch.pointers[index + 1], (touch.count - index - 1) * sizeof(*touch.pointers));
		touch.count--;
	}
	if (!touch.count) {
		scroll = NULL;
		panning = false;
		disallowed = false;
	}
}

static void on_touch(void *data)
{
	struct posted_touch *posted = data;
	int index = pointer_index(posted->id);
	if (posted->what == HEADLESS_TOUCH_DOWN)
		pointer_down(posted);
	else if (index < 0)
		; // not down
	else if (posted->what == HEADLESS_TOUCH_MOVE)
		pointer_move(posted, index);
	else
		pointer_up(posted, index);
	free(posted);
}

void headless_touch(struct ui_window *window, enum headless_touch what, int id, float x, float y)
{
	struct posted_touch *posted = malloc(sizeof(*posted));
	*posted = (struct posted_touch){window, what, id, x, y};
	if (!loop_main_post(atl_app_loop(window->app), on_touch, posted))
		free(posted);
}

struct posted_tap {
	struct ui_window *window;
	char *label;
};

struct clip {
	float left, top, right, bottom;
};

// x, y: the parent's content origin in the window. clip: what the ancestors' bounds leave of the
// window; Java's dispatch hit-tests every ancestor, so a middle outside it reaches another view.
// *clipped: a match had its middle outside
static bool find_text(const struct ui_view *view, const char *label, float x, float y, struct clip clip,
                      float *found_x, float *found_y, bool *clipped)
{
	if (view->visibility != UI_VIEW_VISIBLE)
		return false;
	float left = x + view->left, top = y + view->top;
	float right = left + (view->right - view->left), bottom = top + (view->bottom - view->top);
	clip = (struct clip){fmaxf(clip.left, left), fmaxf(clip.top, top), fminf(clip.right, right), fminf(clip.bottom, bottom)};
	if (view->kind == NODE_TEXT && view->text && !strcmp(view->text, label)) {
		float mid_x = (left + right) / 2.f, mid_y = (top + bottom) / 2.f;
		if (mid_x >= clip.left && mid_x < clip.right && mid_y >= clip.top && mid_y < clip.bottom) {
			*found_x = mid_x;
			*found_y = mid_y;
			return true;
		}
		*clipped = true;
		return false;
	}
	for (size_t i = view->n_children; i-- > 0;) {
		if (find_text(view->children[i], label, left - view->scroll_x, top - view->scroll_y, clip, found_x, found_y, clipped))
			return true;
	}
	return false;
}

static void on_tap(void *data)
{
	struct posted_tap *tap = data;
	struct ui_window *window = tap->window;
	float x, y;
	bool found = false, clipped = false;
	const struct clip all = {-INFINITY, -INFINITY, INFINITY, INFINITY};
	for (size_t i = window->n_roots; i-- > 0 && !found;) {
		if (!window->roots[i].view) // a plain alert: answer, not tap
			continue;
		const struct atl_window_frame *frame = windows_frame(window->roots[i].window);
		found = find_text(window->roots[i].view, tap->label, frame->left, frame->top, all, &x, &y, &clipped);
	}
	if (!found && window->shown)
		found = find_text(window->shown, tap->label, 0, 0, all, &x, &y, &clipped);
	if (found) {
		printf("tap: %s %.0f,%.0f\n", tap->label, x, y);
		fflush(stdout);
		for (enum headless_touch what = HEADLESS_TOUCH_DOWN; what <= HEADLESS_TOUCH_UP; what += HEADLESS_TOUCH_UP - HEADLESS_TOUCH_DOWN) {
			struct posted_touch *posted = malloc(sizeof(*posted));
			*posted = (struct posted_touch){window, what, 0, x, y};
			on_touch(posted);
		}
	} else {
		printf(clipped ? "tap: off screen %s\n" : "tap: no %s\n", tap->label);
		fflush(stdout);
	}
	free(tap->label);
	free(tap);
}

void headless_tap(struct ui_window *window, const char *label)
{
	struct posted_tap *posted = malloc(sizeof(*posted));
	*posted = (struct posted_tap){window, strdup(label)};
	if (!loop_main_post(atl_app_loop(window->app), on_tap, posted)) {
		free(posted->label);
		free(posted);
	}
}

#ifdef ATL_TEST_HOOKS
#define DUMP_WAIT_MS 1000

struct posted_dump {
	struct ui_window *window;
	int64_t deadline;
	sem_t printed;
};

// The dump waits for the Java messages already due: the loop runs a -c line between two of them
// (ATL-189), so a dump right after a click's log line would show the press its posted unset clears.
static void on_dump(void *data)
{
	struct posted_dump *posted = data;
	if (atl_upcall_looper_message_due()) {
		if (atl_uptime_ms() >= posted->deadline)
			printf("dump: busy: a Java message stayed due for %d ms\n", DUMP_WAIT_MS);
		else if (loop_main_post(atl_app_loop(posted->window->app), on_dump, posted))
			return; // the next batch of posts comes after Java's dispatch
	}
	ui_window_dump(posted->window, stdout);
	sem_post(&posted->printed);
}
#endif

void headless_dump(struct ui_window *window)
{
#ifdef ATL_TEST_HOOKS
	// the reader waits: a line read after the dump would overtake one that waits for Java
	struct posted_dump posted = {window, atl_uptime_ms() + DUMP_WAIT_MS};
	sem_init(&posted.printed, 0, 0);
	if (loop_main_post(atl_app_loop(window->app), on_dump, &posted))
		while (sem_wait(&posted.printed) && errno == EINTR)
			;
	sem_destroy(&posted.printed);
#endif
}

struct posted_key {
	struct ui_window *window;
	struct atl_key key;
};

static void on_key(void *data)
{
	struct posted_key *posted = data;
	struct atl_key *key = &posted->key;
	key->time = atl_uptime_ms();
	if (key->action == ATL_KEY_DOWN)
		key_down_time = key->time;
	key->down_time = key_down_time;
	records_key(posted->window, key);
	free(posted);
}

void headless_key(struct ui_window *window, enum headless_key what, int code, int meta, int unicode)
{
	struct posted_key *posted = malloc(sizeof(*posted));
	*posted = (struct posted_key){window, {.action = what == HEADLESS_KEY_DOWN ? ATL_KEY_DOWN : ATL_KEY_UP, .canceled = what == HEADLESS_KEY_CANCEL, .code = code, .meta = meta, .unicode = unicode}};
	if (!loop_main_post(atl_app_loop(window->app), on_key, posted))
		free(posted);
}

void ui_scroll_disallow_intercept(struct ui_view *view, bool disallow)
{
	if (view == scroll)
		disallowed = disallow;
}

void headless_input_view_freed(struct ui_view *view)
{
	if (scroll == view)
		scroll = NULL;
}
