/* SPDX-License-Identifier: MIT */
#ifndef SLOTS_UI_H
#define SLOTS_UI_H

#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>

/* ui slot: the app's window, the windows over it, alerts, menus, toasts and the nodes that show
 * Java's views. Every function runs on the app's Android main thread unless its comment says
 * otherwise. Each backend defines struct ui_window and struct ui_view. */

struct ui_window;
struct ui_view;
struct ui_observation;
struct atl_ref;
struct atl_app;
struct atl_subwindow;
struct atl_menu;
struct gfx_drawable;
struct gfx_canvas;

#define UI_DISPLAY_UNKNOWN   (-1)
#define UI_DISPLAY_KEYS_SOFT 1
#define UI_DISPLAY_KEYS_HARD 2

/* What the platform knows of the display; the caller fills every field with UI_DISPLAY_UNKNOWN
 * first. */
struct ui_display {
	int width, height; // px
	int night; // Configuration.UI_MODE_NIGHT_*
	int keys; // UI_DISPLAY_KEYS_*
};

/* Which View methods the view's class overrides. */
struct ui_view_traits {
	bool draws, scrolls, generic_motion, hovers;
};

/* Sizes are px, -1 MATCH_PARENT, -2 WRAP_CONTENT. */
struct ui_layout_params {
	int width, height;
	int margin_left, margin_top, margin_right, margin_bottom;
};

#define UI_WINDOW_DIM_BEHIND          0x00000002
#define UI_WINDOW_NOT_FOCUSABLE       0x00000008
#define UI_WINDOW_NOT_TOUCHABLE       0x00000010
#define UI_WINDOW_NOT_TOUCH_MODAL     0x00000020
#define UI_WINDOW_WATCH_OUTSIDE_TOUCH 0x00040000

/* WindowManager.LayoutParams of a window over the activities. x and y are px offsets from the
 * edges gravity picks; width and height px or -1, -2; min_width is the least width of a
 * WRAP_CONTENT window. Filled positionally: keep the order. */
struct ui_window_layout {
	int type, flags, gravity;
	int x, y, width, height;
	int min_width;
	float dim_amount; // 0 to 1
};

/* view: the window's decor, NULL for an alert the backend shows alone; chrome: an AlertDialog's
 * alert (ui_dialog_new) drawn around view, or NULL. Filled positionally: keep the order. */
struct ui_root {
	struct atl_subwindow *window;
	struct ui_view *view;
	struct ui_window *chrome;
	struct ui_window_layout layout;
};

enum ui_observe {
	UI_OBSERVE_LAYOUT,
	UI_OBSERVE_DRAW,
};

/* What the shown activity asks of the host's frame. fullscreen: the bars hide and the window keeps
 * its size; cover_top: the window reaches under the status bar and the host resizes it;
 * immersive: a hidden bar comes back only for a swipe from its edge. text: the theme's primary text
 * color, by which a backend may pick its toolkit's dark or light look. ARGB colors; background and
 * text 0: none. */
struct ui_frame {
	bool has_color;
	uint32_t color;
	bool light, fullscreen, cover_top, hide_navigation, immersive;
	uint32_t background, text;
};

// color and light count only with has_color
static inline bool ui_frame_equal(const struct ui_frame *a, const struct ui_frame *b)
{
	if (a->has_color != b->has_color || a->fullscreen != b->fullscreen || a->cover_top != b->cover_top || a->hide_navigation != b->hide_navigation
	    || a->immersive != b->immersive || a->background != b->background || a->text != b->text)
		return false;
	return !a->has_color || (a->color == b->color && a->light == b->light);
}

/* AlertDialog's constants. */
enum ui_alert_check {
	UI_ALERT_CHECK_NONE,
	UI_ALERT_CHECK_SINGLE,
	UI_ALERT_CHECK_MULTI,
};

enum ui_alert_progress {
	UI_ALERT_PROGRESS_NONE,
	UI_ALERT_PROGRESS_SPINNER,
	UI_ALERT_PROGRESS_BAR,
};

/* Valid only during the call; absent parts are NULL or 0. buttons and disabled are indexed
 * -1 - DialogInterface.BUTTON_* (positive, negative, neutral). panel: drawn around its window's
 * root with the other windows over the activity, not presented alone; content: that root holds
 * Android views, which share the room with a long message or long rows; light: the root's theme
 * is light. */
struct ui_alert {
	const char *title;
	const char *message;
	const char *const *items;
	int n_items;
	enum ui_alert_check check;
	const bool *checked;
	enum ui_alert_progress progress;
	bool indeterminate;
	int value, max;
	bool panel, content, light;
	const char *buttons[3];
	bool disabled[3];
	bool cancelable;
};

/* A panel alert's chrome around its root, px: the panel is width wide; the root sits at left, top,
 * width - left - right wide, with right and bottom beyond it; max_height caps the whole panel. */
struct ui_chrome {
	int width, max_height;
	int left, top, right, bottom;
};

#define UI_DIALOG_CANCEL INT32_MIN // Dialog.RESULT_CANCEL

/* Depth first; parent is the index of the item that opens the submenu, or -1. */
struct ui_menu_item {
	const char *title;
	int parent;
	bool enabled, checkable, checked, has_submenu;
};

#define UI_MENU_DISMISSED (-1)

/* View's visibility values. */
#define UI_VIEW_VISIBLE   0
#define UI_VIEW_INVISIBLE 4
#define UI_VIEW_GONE      8

/* TextView's run fields. */
#define UI_RUN_COLOR      (1 << 0)
#define UI_RUN_BACKGROUND (1 << 1)
#define UI_RUN_SIZE       (1 << 2)
#define UI_RUN_STYLE      (1 << 3)
#define UI_RUN_FAMILY     (1 << 4)
#define UI_RUN_UNDERLINE  (1 << 5)
#define UI_RUN_STRIKE     (1 << 6)
#define UI_RUN_BASELINE   (1 << 7)
#define UI_RUN_SCALE_X    (1 << 8)

/* A styled range in UTF-16 units; a field counts only where set has its UI_RUN_* bit. family is a
 * gfx_font_family; size and baseline_shift are px, a negative shift is up. */
struct ui_text_run {
	int start, end;
	int set;
	uint32_t color, background;
	int style;
	int family;
	float size;
	float baseline_shift;
	float scale_x;
};

enum ui_ellipsize {
	UI_ELLIPSIZE_NONE,
	UI_ELLIPSIZE_START,
	UI_ELLIPSIZE_MIDDLE,
	UI_ELLIPSIZE_END,
};

#define UI_TEXT_BOLD   1
#define UI_TEXT_ITALIC 2

#define UI_TEXT_ALIGN_START  0
#define UI_TEXT_ALIGN_CENTER 1
#define UI_TEXT_ALIGN_END    2

/* EditText's numbers; the last of each is the highest (backends size tables by it). */
enum ui_keyboard {
	UI_KEYBOARD_TEXT,
	UI_KEYBOARD_NUMBER,
	UI_KEYBOARD_DECIMAL,
	UI_KEYBOARD_PHONE,
	UI_KEYBOARD_EMAIL,
	UI_KEYBOARD_URL,
	UI_KEYBOARD_DATETIME,
};

enum ui_return_key {
	UI_RETURN_DEFAULT,
	UI_RETURN_DONE,
	UI_RETURN_GO,
	UI_RETURN_SEARCH,
	UI_RETURN_NEXT,
	UI_RETURN_SEND,
};

enum ui_autocap {
	UI_AUTOCAP_NONE,
	UI_AUTOCAP_WORDS,
	UI_AUTOCAP_SENTENCES,
	UI_AUTOCAP_CHARACTERS,
};

/* secure: a password field the keyboard learns nothing from; hidden: masked text; tap_focus: a tap
 * the toolkit handles focuses the field (without it the field takes no taps); tap_keyboard: that
 * tap also raises the toolkit's keyboard, else only ui_edit_set_keyboard does; editable: the
 * toolkit applies the user's own edits. hint NULL: none. */
struct ui_edit_config {
	enum ui_keyboard keyboard;
	enum ui_return_key return_key;
	enum ui_autocap autocap;
	bool secure, hidden, multiline, autocorrect, tap_focus, tap_keyboard, editable;
	const char *hint;
};

/* Button's kinds; the last is the highest. */
enum ui_button {
	UI_BUTTON_PUSH,
	UI_BUTTON_TOGGLE,
	UI_BUTTON_CHECK,
	UI_BUTTON_RADIO,
	UI_BUTTON_SWITCH,
};

/* The display and the app's window. */
void ui_display_get(struct ui_display *display);
/* surface: the platform view the app's views go in (uikit: a retained UIView), or NULL. */
struct ui_window *ui_window_new(struct atl_app *app, void *surface);
void ui_window_set_title(struct ui_window *window, const char *title);
void ui_window_clear_background(struct ui_window *window);
/* The windows over the shown activity, bottom first; replaces the previous list. */
void ui_window_set_roots(struct ui_window *window, const struct ui_root *list, size_t n);
void ui_window_add_activity(struct ui_window *window, struct ui_view *root);
void ui_window_show_activity(struct ui_window *window, struct ui_view *root);
void ui_window_remove_activity(struct ui_window *window, struct ui_view *root);
void ui_window_set_back_enabled(struct ui_window *window, bool enabled);
/* The main thread's last call for an ended app; its loop may have stopped. */
void ui_window_close(struct ui_window *window);
/* The app's main thread is left over after its end: nothing reaches the host's view through window from
 * here on. Any thread; with several apps in the process only. */
void ui_window_detach(struct ui_window *window);
/* Any thread. */
struct atl_app *ui_window_app(struct ui_window *window);
/* The platform view another slot presents over; NULL for a Dialog's window and for a closed one. uikit's is
 * retained for the caller. */
void *ui_window_host_view(struct ui_window *window);
/* The app began to end: what it shows outside its window (toasts, alerts) goes now, and nothing more of it
 * comes. Any thread, before host_app_ending; with several apps in the process only. */
void ui_app_ending(struct atl_app *app);
void ui_window_get_size(struct ui_window *window, int *width, int *height);
bool ui_window_is_multi_window(struct ui_window *window);
/* The frame asked for through atl_upcall_frame_request has come: pending layout and draw run. */
void ui_window_frame(struct ui_window *window);
/* The backend upcalls atl_upcall_global_layout once per layout pass, or atl_upcall_pre_draw ahead
 * of each frame, with observer, which the observation owns. Unobserve works after the window is
 * freed. */
struct ui_observation *ui_window_observe(struct ui_window *window, struct atl_ref *observer, enum ui_observe what);
void ui_window_unobserve(struct ui_window *window, struct ui_observation *observation);
void ui_window_set_frame(struct ui_window *window, const struct ui_frame *frame);
#ifdef ATL_TEST_HOOKS
/* The shown activity's view tree: a "viewtree: " line per view, then "viewtree: end". */
void ui_window_dump(struct ui_window *window, FILE *out);
#if ATL_ONE_PROCESS
/* Whether a layout or draw pass waits in the app's loop. On the app's main thread. */
bool ui_window_pass_waits(struct ui_window *window);
#endif
#endif

/* An AlertDialog's native alert; its results go to atl_upcall_dialog_result, and only
 * ui_dialog_close closes it. */
struct ui_window *ui_dialog_new(struct atl_app *app, struct atl_ref *dialog_ref);
/* Shows it, or updates it when shown. */
void ui_dialog_show(struct ui_window *dialog, const struct ui_alert *alert);
/* A panel's chrome for that room, in a layout pass. */
void ui_dialog_chrome(struct ui_window *dialog, int avail_width, int avail_height, struct ui_chrome *chrome);
void ui_dialog_set_progress(struct ui_window *dialog, int value, int max, bool indeterminate);
/* which: a DialogInterface.BUTTON_*; a NULL label removes the button. The dialog stays shown until
 * ui_dialog_close, also after the toolkit's own dismiss on a press. */
void ui_dialog_set_button(struct ui_window *dialog, int which, const char *label, bool enabled);
void ui_dialog_close(struct ui_window *dialog);
/* After Java dropped it. */
void ui_dialog_free(struct ui_window *dialog);
void ui_dialog_set_cancel_on_touch_outside(struct ui_window *dialog, bool cancel);

/* A native menu at anchor; exactly one atl_menu_answer follows (an item index or
 * UI_MENU_DISMISSED), after which menu is not used. Returns the handle for close and free. */
void *ui_menu_show(struct ui_window *window, struct ui_view *anchor, const struct ui_menu_item *items, int n, struct atl_menu *menu);
/* Answers dismissed unless already answered. */
void ui_menu_close(void *handle);
/* After the answer. */
void ui_menu_free(void *handle);

/* One toast at a time over the window and alerts, placed by Gravity bits and px offsets; Java
 * times it. */
void ui_toast_show(struct ui_window *window, const char *text, int gravity, int x, int y);
void ui_toast_hide(struct ui_window *window);

/* A node for a view Java draws, possibly with children. The backend keeps view_ref (a weak global
 * ref) for upcalls and copies what it needs of class_name. */
struct ui_view *ui_view_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits);
/* index >= 0; past the end appends. A scroll node holds one child. */
void ui_view_add_child(struct ui_view *parent, struct ui_view *child, int index);
/* Takes child out without freeing it; nothing when parent doesn't hold it. */
void ui_view_remove_child(struct ui_view *parent, struct ui_view *child);
/* Once Java's View is gone. A parent may still list children freed before it: freeing must not
 * touch them. */
void ui_view_free(struct ui_view *view);
/* The app whose thread made the view, NULL for none. Any thread. */
struct atl_app *ui_view_app(struct ui_view *view);
void ui_view_set_layout_params(struct ui_view *view, const struct ui_layout_params *params);
void ui_view_set_padding(struct ui_view *view, int left, int top, int right, int bottom); // px
/* A color background the toolkit draws. */
void ui_view_set_background_color(struct ui_view *view, uint32_t argb);
/* NULL clears it; the node holds a reference while it uses the drawable. */
void ui_view_set_background_drawable(struct ui_view *view, struct gfx_drawable *drawable);
/* visibility: UI_VIEW_*. A disabled node takes no input itself, its children still do; alpha 0
 * doesn't block input. */
void ui_view_set_visibility(struct ui_view *view, int visibility, float alpha, bool enabled);
void ui_view_invalidate(struct ui_view *view);
/* The toolkit's part of View.draw into the view's canvas; false: Java draws that part. */
bool ui_view_draw_background(struct ui_view *view, struct gfx_canvas *canvas);
bool ui_view_draw_content(struct ui_view *view, struct gfx_canvas *canvas);
/* The toolkit's part of dispatchDraw and drawChild. */
void ui_view_draw_children(struct ui_view *view, struct gfx_canvas *canvas);
void ui_view_draw_child(struct ui_view *view, struct ui_view *child, struct gfx_canvas *canvas);
/* A layout pass will come. */
void ui_view_request_layout(struct ui_view *view);
/* The toolkit's size for the MeasureSpecs, for a view whose class doesn't measure itself. */
void ui_view_measure(struct ui_view *view, int width_spec, int height_spec, int *width, int *height);
/* The frame from View.layout, relative to the parent, plus the translation. relayout: a
 * ui_view_new or scroll node lays out its children through atl_upcall_view_layout; false: a move. */
void ui_view_layout(struct ui_view *view, int left, int top, int right, int bottom, float translation_x, float translation_y, bool relayout);
/* px. A scroll node scrolls (animated when asked) and reports each offset through
 * atl_upcall_scrolled; on other nodes the backend decides whether the children move. */
void ui_view_scroll_to(struct ui_view *view, int x, int y, bool animated);
/* Java's focus came or went. A backend with a soft keyboard leaves input to ui_edit_set_keyboard. */
void ui_view_set_focused(struct ui_view *view, bool focused);

/* A TextView the toolkit measures and draws. */
struct ui_view *ui_text_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits, const char *text);
/* The text and its runs together. */
void ui_text_set_styled(struct ui_view *view, const char *text, const struct ui_text_run *runs, size_t n_runs);
void ui_text_set_color(struct ui_view *view, uint32_t color);
void ui_text_set_size(struct ui_view *view, float size); // px
/* The size set, or the toolkit's default. */
float ui_text_get_size(struct ui_view *view);
/* min 0: none; max -1: none; max cuts lines. */
void ui_text_set_lines(struct ui_view *view, int min, int max);
void ui_text_set_ellipsize(struct ui_view *view, enum ui_ellipsize ellipsize);
/* Any node; UI_TEXT_BOLD, UI_TEXT_ITALIC. */
void ui_text_set_style(struct ui_view *view, int style);
/* Any node; only text nodes align. UI_TEXT_ALIGN_*. */
void ui_text_set_alignment(struct ui_view *view, int alignment);
/* NULL: none on that side. */
void ui_text_set_drawables(struct ui_view *view, struct gfx_drawable *left, struct gfx_drawable *top, struct gfx_drawable *right, struct gfx_drawable *bottom);
void ui_text_set_selectable(struct ui_view *view, bool selectable);

/* An EditText: Java's Editable is the truth, and the field reports each user edit through
 * atl_upcall_edit_report. */
struct ui_view *ui_edit_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits);
void ui_edit_set_config(struct ui_view *view, const struct ui_edit_config *config);
/* UTF-16 positions. The field ignores a state whose ack is older than its latest report, or that
 * comes while a composition is open; Java answers that report again. */
void ui_edit_set_state(struct ui_view *view, const char *text, int start, int end, uint32_t ack);
/* false: this toolkit shows no keyboard. */
bool ui_edit_set_keyboard(struct ui_view *view, bool shown);

/* A Button or CompoundButton; Java owns its state and touches. */
struct ui_view *ui_button_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits, enum ui_button kind);
void ui_button_set_state(struct ui_view *view, bool pressed, bool checked);

/* An ImageView, measured from its drawable's intrinsic size. */
struct ui_view *ui_image_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits);
/* NULL: none; the node holds a reference while it shows the drawable. */
void ui_image_set_drawable(struct ui_view *view, struct gfx_drawable *drawable, int width, int height);
void ui_image_set_scale_type(struct ui_view *view, int scale_type); // ImageView.ScaleType.nativeInt

/* A ScrollView or HorizontalScrollView with one child. Its pan steals a gesture from the views
 * under it, as Android's intercept: a vertical one not while there is nothing to scroll and it is
 * at 0; a horizontal one a drag past the touch slop along its axis. */
struct ui_view *ui_scroll_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits, bool horizontal);
/* requestDisallowInterceptTouchEvent reached the scroll node: for the current gesture only. */
void ui_scroll_disallow_intercept(struct ui_view *view, bool disallow);

/* A ProgressBar: a bar, or a spinner when indeterminate. */
struct ui_view *ui_progress_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits);
void ui_progress_set_fraction(struct ui_view *view, float fraction);
void ui_progress_set_indeterminate(struct ui_view *view, bool indeterminate);

#endif
