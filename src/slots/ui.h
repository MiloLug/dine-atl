#ifndef SLOTS_UI_H
#define SLOTS_UI_H

#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>

/* ui slot: an app's window with its activity stack, and view nodes. Called on the app's Android
 * main thread. */

struct ui_window; // the app's surface holding the activities' root views, or a Dialog's window
struct ui_view;   // a view node; View.widget holds it
struct atl_ref;   // a weak reference to a Java object, for upcalls
struct gfx_drawable;
struct gfx_canvas;

struct ui_display {
	int width, height; // px
	int night;         // Configuration.UI_MODE_NIGHT_* value
	int keys;          // UI_DISPLAY_KEYS_*
};
#define UI_DISPLAY_UNKNOWN (-1) // for any ui_display field: the platform doesn't say
#define UI_DISPLAY_KEYS_SOFT 1 // a soft keyboard, no keys
#define UI_DISPLAY_KEYS_HARD 2 // an exposed hard QWERTY keyboard; no soft one shows

void ui_display_get(struct ui_display *display);

/* Which View methods the view's class overrides; shared code decides once per view. */
struct ui_view_traits {
	bool draws;          // onDraw, draw or dispatchDraw
	bool scrolls;        // computeScroll
	bool generic_motion; // onGenericMotionEvent or dispatchGenericMotionEvent
	bool hovers;         // dispatchHoverEvent
};

/* ViewGroup.LayoutParams and its margin and gravity subclasses, flattened. */
struct ui_layout_params {
	int width, height; // px, or MATCH_PARENT (-1) / WRAP_CONTENT (-2)
	int gravity;       // android.view.Gravity flags, -1 when unset
	float weight;
	int margin_left, margin_top, margin_right, margin_bottom;
};

struct atl_app;
/* For hosts other than gtk, whose host creates its GtkApplicationWindow itself: app's window.
 * surface: the platform view the app's views go in (uikit: a UIView, retained), or NULL. */
struct ui_window *ui_window_new(struct atl_app *app, void *surface);
void ui_window_set_title(struct ui_window *window, const char *title);
void ui_window_clear_background(struct ui_window *window);
/* WindowManager.LayoutParams of a window over the activities: width and height px or
 * MATCH_PARENT (-1) and WRAP_CONTENT (-2), x and y px from the gravity's edges. */
struct ui_window_layout {
	int type, flags, gravity;
	int x, y, width, height;
	int min_width;    // px, for WRAP_CONTENT: a floating window's least width from its theme (AOSP's DecorView)
	float dim_amount; // with UI_WINDOW_DIM_BEHIND: the dark over what's below, 0 to 1
};
#define UI_WINDOW_DIM_BEHIND      0x00000002 // LayoutParams.FLAG_*
#define UI_WINDOW_NOT_FOCUSABLE   0x00000008
#define UI_WINDOW_NOT_TOUCHABLE   0x00000010
#define UI_WINDOW_NOT_TOUCH_MODAL 0x00000020
#define UI_WINDOW_WATCH_OUTSIDE_TOUCH 0x00040000
struct atl_subwindow;
/* A window over the activities as the backend shows it; windows_place (shared/windows.h) places it. */
struct ui_root {
	struct atl_subwindow *window;
	struct ui_view *view;     // its root: the decor view; NULL: an alert the backend shows by itself
	struct ui_window *chrome; // an AlertDialog's alert (ui_dialog_new): around view, or alone when view is NULL; else NULL
	struct ui_window_layout layout;
};
/* The windows shown over the shown activity, bottom first; replaces the last list. */
void ui_window_set_roots(struct ui_window *window, const struct ui_root *roots, size_t n);
void ui_window_add_activity(struct ui_window *window, struct ui_view *root);
void ui_window_show_activity(struct ui_window *window, struct ui_view *root);
void ui_window_remove_activity(struct ui_window *window, struct ui_view *root);
void ui_window_set_back_enabled(struct ui_window *window, bool enabled);
void ui_window_close(struct ui_window *window);
/* The app of a window or a Dialog's window. Any thread. */
struct atl_app *ui_window_app(struct ui_window *window);
/* The platform view of an app's window, for what another slot shows over it: gtk its GtkWindow, uikit
 * the surface UIView (ui_window_new's); NULL for a Dialog's window and where there is none. */
void *ui_window_host_view(struct ui_window *window);
/* The window's current size, px. */
void ui_window_get_size(struct ui_window *window, int *width, int *height);
/* The window shares the screen with others (Activity.isInMultiWindowMode). */
bool ui_window_is_multi_window(struct ui_window *window);
/* The frame the window asked for with atl_upcall_frame_request has come, on the app's main thread
 * (records only; gtk has its own frame clock and never asks). */
void ui_window_frame(struct ui_window *window);

/* A ViewTreeObserver with listeners: the window calls atl_upcall_global_layout (UI_OBSERVE_LAYOUT,
 * after each layout pass) or atl_upcall_pre_draw (UI_OBSERVE_DRAW, before a frame) with the
 * observer, which the observation owns, until ui_window_unobserve. A pre-draw listener may cancel
 * the frame (records: no draw, a new try at the next frame; gtk's frame goes on). An observation
 * outlives its window: ui_window_unobserve may come after the window is freed. */
enum ui_observe {
	UI_OBSERVE_LAYOUT,
	UI_OBSERVE_DRAW,
};
struct ui_observation;
struct ui_observation *ui_window_observe(struct ui_window *window, struct atl_ref *observer, enum ui_observe what);
void ui_window_unobserve(struct ui_window *window, struct ui_observation *observation);

/* What the shown activity asks of the host's frame around the window (iOS: the status bar; gtk:
 * the header bar). */
struct ui_frame {
	bool has_color;  // false: the app leaves the frame to the host, and color and light mean nothing
	uint32_t color;  // ARGB
	bool light;      // the frame is light: dark text and icons on it
	bool fullscreen; // FLAG_FULLSCREEN: the host hides its bars; the window keeps its size
	bool cover_top;  // the window runs under the status bar to the screen's top; the host resizes it
	bool hide_navigation; // SYSTEM_UI_FLAG_HIDE_NAVIGATION: the host hides its navigation bar
	bool immersive;       // a hidden bar comes back only for a swipe from its edge
	uint32_t background;  // ARGB behind the window's root where it doesn't reach (a keyboard's corners); 0: none
};
void ui_window_set_frame(struct ui_window *window, const struct ui_frame *frame);
/* color and light count only with has_color */
static inline bool ui_frame_equal(const struct ui_frame *a, const struct ui_frame *b)
{
	return a->has_color == b->has_color && (!a->has_color || (a->color == b->color && a->light == b->light)) && a->fullscreen == b->fullscreen
	       && a->cover_top == b->cover_top && a->hide_navigation == b->hide_navigation && a->immersive == b->immersive
	       && a->background == b->background;
}
#ifdef ATL_TEST_HOOKS
/* Prints the shown activity's view tree: "viewtree: " lines, one per view with its class, frame
 * relative to the parent and text, then "viewtree: end". */
void ui_window_dump(struct ui_window *window, FILE *out);
#endif

enum ui_alert_check {
	UI_ALERT_CHECK_NONE,   // an item closes the alert
	UI_ALERT_CHECK_SINGLE, // an item takes the check; the alert stays
	UI_ALERT_CHECK_MULTI,  // an item's check toggles; the alert stays
};
enum ui_alert_progress {
	UI_ALERT_PROGRESS_NONE,
	UI_ALERT_PROGRESS_SPINNER,
	UI_ALERT_PROGRESS_BAR,
};
/* AlertDialog's content, valid only during the call; NULL or 0 when absent. */
struct ui_alert {
	const char *title;
	const char *message;
	const char *const *items;
	int n_items;
	enum ui_alert_check check;
	const bool *checked; // per item, with a check
	enum ui_alert_progress progress;
	bool indeterminate;
	int value, max;      // the bar's
	/* A panel: the alert goes around its window's root (ui_root.chrome), drawn with the windows over
	 * the activity; else the backend shows it by itself. content: the root has Android views, which
	 * keep half of the header's room beside a long message or long rows. light: the root's theme is
	 * light. */
	bool panel, content, light;
	const char *buttons[3]; // positive, negative, neutral: index -1 - DialogInterface.BUTTON_*
	bool disabled[3];
	bool cancelable;
};
/* A panel's chrome around its root, px: the panel is width wide, the root goes in at left, top and
 * is width - left - right wide; panel and root together stay within max_height. */
struct ui_chrome {
	int width, max_height;
	int left, top, right, bottom;
};
/* The result of a cancel (back, a tap outside, a Cancel action), next to buttons and items. */
#define UI_DIALOG_CANCEL INT32_MIN

/* An AlertDialog's native alert in app (its Context's); a Dialog with a content view is a window
 * over the activities (ui_window_set_roots), and a panel alert is drawn around one. Results go to
 * atl_upcall_dialog_result; the alert closes only through ui_dialog_close. */
struct ui_window *ui_dialog_new(struct atl_app *app, struct atl_ref *dialog_ref);
/* Shows the alert, or a shown one's new content. */
void ui_dialog_show(struct ui_window *dialog, const struct ui_alert *alert);
/* The shown panel's chrome for a window that may take avail_width by avail_height px. Android main
 * thread, in a layout pass. */
void ui_dialog_chrome(struct ui_window *dialog, int avail_width, int avail_height, struct ui_chrome *chrome);
/* The shown alert's progress bar moved. */
void ui_dialog_set_progress(struct ui_window *dialog, int value, int max, bool indeterminate);
/* A button of the shown alert changed (which: DialogInterface.BUTTON_*; label NULL: hidden). A result
 * that leaves the dialog drawn means it stays shown: a backend whose toolkit closed it shows it again. */
void ui_dialog_set_button(struct ui_window *dialog, int which, const char *label, bool enabled);
void ui_dialog_close(struct ui_window *dialog);
/* Java dropped the Dialog; it was closed or never shown. */
void ui_dialog_free(struct ui_window *dialog);
void ui_dialog_set_cancel_on_touch_outside(struct ui_window *dialog, bool cancel);

/* A PopupMenu's items, depth first: an item of a submenu follows the item that opens it. */
struct ui_menu_item {
	const char *title;
	int parent; // the index of the item whose submenu holds it, -1 at the top
	bool enabled, checkable, checked, has_submenu;
};
/* What a PopupMenu ended with, besides an item's index */
#define UI_MENU_DISMISSED -1
struct atl_menu;
/* Shows a native menu at anchor, a view of window; it answers once through atl_menu_answer (the
 * picked item's index, or UI_MENU_DISMISSED), and touches menu no more after that answer. Returns
 * the backend's handle. Android main thread. */
void *ui_menu_show(struct ui_window *window, struct ui_view *anchor, const struct ui_menu_item *items, int n, struct atl_menu *menu);
/* Java dismissed it: the backend closes it, then answers UI_MENU_DISMISSED unless it already answered. */
void ui_menu_close(void *menu);
/* After its answer was taken. */
void ui_menu_free(void *menu);

/* A Toast's text, natively, over the app's window and the alerts above it: placed by gravity
 * (Gravity's bits) and x, y px; until ui_toast_hide or the next ui_toast_show, one at a time. Java
 * times it. Android main thread. */
void ui_toast_show(struct ui_window *window, const char *text, int gravity, int x, int y);
void ui_toast_hide(struct ui_window *window);

/* A View drawn by Java, possibly with children. */
struct ui_view *ui_view_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits);
void ui_view_add_child(struct ui_view *parent, struct ui_view *child, int index);
/* Detaches only: the view may be added again. A child the parent doesn't hold is ignored. */
void ui_view_remove_child(struct ui_view *parent, struct ui_view *child);
/* Java dropped the view. A parent that still holds it was dropped too and is freed without its
 * children being walked. */
void ui_view_free(struct ui_view *view);
/* The app of the thread that made the view, NULL for a thread of no app. Any thread. */
struct atl_app *ui_view_app(struct ui_view *view);
void ui_view_set_layout_params(struct ui_view *view, const struct ui_layout_params *params);
void ui_view_set_padding(struct ui_view *view, int left, int top, int right, int bottom);
void ui_view_set_background_color(struct ui_view *view, uint32_t argb);
/* NULL: none. The view holds a ref while the drawable is its background. */
void ui_view_set_background_drawable(struct ui_view *view, struct gfx_drawable *drawable);
/* Android's View.VISIBLE, INVISIBLE or GONE; enabled false stops the view's own input, not its
 * children's; alpha doesn't stop input */
#define UI_VIEW_VISIBLE   0
#define UI_VIEW_INVISIBLE 4
#define UI_VIEW_GONE      8
void ui_view_set_visibility(struct ui_view *view, int visibility, float alpha, bool enabled);
void ui_view_invalidate(struct ui_view *view);
/* The toolkit's parts of View.draw and ViewGroup.drawChild, into the view's canvas: gtk snapshots
 * its widgets; records draw nothing. false: Java draws that part (background, ImageView's image). */
bool ui_view_draw_background(struct ui_view *view, struct gfx_canvas *canvas);
bool ui_view_draw_content(struct ui_view *view, struct gfx_canvas *canvas);
void ui_view_draw_children(struct ui_view *view, struct gfx_canvas *canvas);
void ui_view_draw_child(struct ui_view *view, struct ui_view *child, struct gfx_canvas *canvas);
void ui_view_request_layout(struct ui_view *view);
/* Size for the MeasureSpecs, from the toolkit (views whose Java class doesn't measure itself). */
void ui_view_measure(struct ui_view *view, int width_spec, int height_spec, int *width, int *height);
/* The frame from View.layout, relative to the parent. A ui_view_new view then lays out its
 * children through atl_upcall_view_layout. */
/* relayout: the view lays out its children again (onLayout); false: it only moves (AOSP's
 * layout-required flag and size change). */
void ui_view_layout(struct ui_view *view, int left, int top, int right, int bottom, float translation_x, float translation_y, bool relayout);
/* View.scrollTo, px. A scroll node's toolkit moves its content, animated if asked, and reports every
 * offset it reaches through atl_upcall_scrolled; elsewhere the backend shifts the children or not. */
void ui_view_scroll_to(struct ui_view *view, int x, int y, bool animated);
/* Java's focus came or went. gtk: a widget that edits text takes GTK's focus with it; a backend
 * with a soft keyboard leaves its fields' input target to ui_edit_set_keyboard. */
void ui_view_set_focused(struct ui_view *view, bool focused);

/* A TextView: the toolkit measures and draws the text. */
struct ui_view *ui_text_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits, const char *text);
/* A span's styles over [start, end) of the text in UTF-16 units, the ones set says; the rest are
 * the view's. TextView computes them from its CharacterStyles (TextPaint's changes). */
#define UI_RUN_COLOR      (1 << 0)
#define UI_RUN_BACKGROUND (1 << 1)
#define UI_RUN_SIZE       (1 << 2)
#define UI_RUN_STYLE      (1 << 3)
#define UI_RUN_FAMILY     (1 << 4)
#define UI_RUN_UNDERLINE  (1 << 5)
#define UI_RUN_STRIKE     (1 << 6)
#define UI_RUN_BASELINE   (1 << 7)
#define UI_RUN_SCALE_X    (1 << 8)
struct ui_text_run {
	int start, end;
	int set;
	uint32_t color, background; // ARGB
	int style;                  // UI_TEXT_BOLD, UI_TEXT_ITALIC
	int family;                 // enum gfx_font_family
	float size;                 // px
	float baseline_shift;       // px, negative: up (TextPaint.baselineShift)
	float scale_x;
};
/* The text and its runs at once, so no measure sees one without the other. */
void ui_text_set_styled(struct ui_view *view, const char *text, const struct ui_text_run *runs, size_t n_runs);
void ui_text_set_color(struct ui_view *view, uint32_t argb);
void ui_text_set_size(struct ui_view *view, float size); // px
/* The size ui_text_set_size set, else the toolkit's default, in the same unit. */
float ui_text_get_size(struct ui_view *view);
/* TextView's line counts, in the measured height and in what shows: min pads, max cuts the lines
 * past it off, as Android does without an ellipsize. 0: no min, -1: no max. */
void ui_text_set_lines(struct ui_view *view, int min, int max);
/* TextView.setEllipsize: where the last line that doesn't fit ends in "..." instead of being cut off.
 * Marquee is NONE (it scrolls only while focused). */
enum ui_ellipsize {
	UI_ELLIPSIZE_NONE,
	UI_ELLIPSIZE_START,
	UI_ELLIPSIZE_MIDDLE,
	UI_ELLIPSIZE_END,
};
void ui_text_set_ellipsize(struct ui_view *view, enum ui_ellipsize ellipsize);
/* Typeface.NORMAL, BOLD, ITALIC or BOLD_ITALIC; any view node: gtk's EditText widget takes it too. */
void ui_text_set_style(struct ui_view *view, int style);
#define UI_TEXT_BOLD   1
#define UI_TEXT_ITALIC 2
/* View.setTextAlignment, resolved in Java; any view node, only text nodes align. */
#define UI_TEXT_ALIGN_START  0
#define UI_TEXT_ALIGN_CENTER 1
#define UI_TEXT_ALIGN_END    2
void ui_text_set_alignment(struct ui_view *view, int alignment);
/* TextView's compound drawables, NULL: none. */
void ui_text_set_drawables(struct ui_view *view, struct gfx_drawable *left, struct gfx_drawable *top, struct gfx_drawable *right, struct gfx_drawable *bottom);
/* TextView.setTextIsSelectable: the toolkit's own selection and edit menu (Copy). Edit nodes have
 * them anyway. */
void ui_text_set_selectable(struct ui_view *view, bool selectable);

/* An EditText: a text node whose field the user edits. Java's Editable is the truth: the field
 * applies the user's edits at once and reports each (atl_upcall_edit_report); ui_text_set_styled
 * doesn't apply, the text comes through ui_edit_set_state. */
struct ui_view *ui_edit_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits);
enum ui_keyboard {
	UI_KEYBOARD_TEXT,
	UI_KEYBOARD_NUMBER,
	UI_KEYBOARD_DECIMAL,
	UI_KEYBOARD_PHONE,
	UI_KEYBOARD_EMAIL,
	UI_KEYBOARD_URL,
	UI_KEYBOARD_DATETIME, // digits and the separators of dates and times
};
// the return key of a single-line field; DEFAULT: a plain return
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
struct ui_edit_config {
	enum ui_keyboard keyboard;
	enum ui_return_key return_key;
	enum ui_autocap autocap;
	bool secure; // a password input: nothing learned
	bool hidden; // the text shows as dots
	bool multiline;
	bool autocorrect;
	/* What a tap the toolkit takes itself does, as Android's own rule gives it (View.onTouchEvent's
	 * focus in touch mode, Editor.onTouchUpEvent's keyboard): tap_focus: the field takes the tap's
	 * focus, else it takes no tap; tap_keyboard: the tap shows the toolkit's keyboard, else the field
	 * has focus and a caret and no keyboard, until ui_edit_set_keyboard shows one; editable: the
	 * toolkit's own edits apply, else it refuses them. */
	bool tap_focus;
	bool tap_keyboard;
	bool editable;
	const char *hint; // NULL: none
};
void ui_edit_set_config(struct ui_view *view, const struct ui_edit_config *config);
/* Java's state, positions in UTF-16 code units. The field takes it only when ack is the seq of its
 * last report and no marked text is open; else its newer report makes Java answer again. */
void ui_edit_set_state(struct ui_view *view, const char *text, int start, int end, uint32_t ack);
/* The field becomes the keyboard's input target, or stops being it; false: no keyboard shows on
 * this toolkit (gtk types into the focused widget). */
bool ui_edit_set_keyboard(struct ui_view *view, bool shown);

/* A Button or a CompoundButton: a text node with a toolkit control. Java owns pressed and checked
 * state and dispatches the control's touches; the control only shows the state. */
enum ui_button {
	UI_BUTTON_PUSH,
	UI_BUTTON_TOGGLE,
	UI_BUTTON_CHECK,
	UI_BUTTON_RADIO,
	UI_BUTTON_SWITCH,
};
struct ui_view *ui_button_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits, enum ui_button kind);
void ui_button_set_state(struct ui_view *view, bool pressed, bool checked);

/* An ImageView: the toolkit measures it from the drawable's intrinsic size, px. */
struct ui_view *ui_image_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits);
/* NULL: none. The view holds a ref while it shows the drawable. */
void ui_image_set_drawable(struct ui_view *view, struct gfx_drawable *drawable, int width, int height);
void ui_image_set_scale_type(struct ui_view *view, int scale_type); // ImageView.ScaleType.nativeInt

/* A ScrollView or HorizontalScrollView: the toolkit scrolls its one child along the axis. It takes a
 * gesture from the views under it by panning, as Android's does by intercepting: a ScrollView takes
 * none while its content fits (scroll 0 and nothing to scroll), a HorizontalScrollView takes a drag
 * past the touch slop along its axis whatever its content. */
struct ui_view *ui_scroll_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits, bool horizontal);
/* ViewGroup.requestDisallowInterceptTouchEvent reached the scroll node, from a view under it: while
 * disallow holds, its pan doesn't take the gesture in progress. The setting is the gesture's: the
 * backend drops it at the gesture's DOWN and when it ends, as the ViewGroup does. Any time on the
 * app's Android main thread, with the node alive; ignored when no gesture is on the node. A toolkit
 * that gives Java the gesture first (gtk) or whose own thread can't wait for the Android one (uikit)
 * does nothing. */
void ui_scroll_disallow_intercept(struct ui_view *view, bool disallow);

/* A ProgressBar: a bar for a fraction, or a spinner when indeterminate. */
struct ui_view *ui_progress_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits);
void ui_progress_set_fraction(struct ui_view *view, float fraction);
void ui_progress_set_indeterminate(struct ui_view *view, bool indeterminate);

#endif
