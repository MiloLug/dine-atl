// SPDX-License-Identifier: MIT
#include <gtk/gtk.h>

#include <math.h>

#include "src/api-impl-jni/widgets/WrapperWidget.h"
#include "src/shared/input.h"
#include "src/slots/ui.h"

#include "gtk_ui.h"

extern int snapshot_in_progress; // WrapperWidget.c

struct ui_view *toolkit_node_new(GtkWidget *inner, struct atl_ref *view_ref, const struct ui_view_traits *traits)
{
	GtkWidget *wrapper = g_object_ref(wrapper_widget_new());
	wrapper_widget_set_child(WRAPPER_WIDGET(wrapper), inner);
	wrapper_widget_setup(WRAPPER_WIDGET(wrapper), view_ref, traits);
	view_attach_motion_controllers(WRAPPER_WIDGET(wrapper), traits);
	return (struct ui_view *)inner;
}

/* A label cut after max_lines of its whole text, where GtkLabel's own limit is per paragraph, and
 * at least min_lines high. */
G_DECLARE_FINAL_TYPE(LineBox, line_box, ATL, LINE_BOX, GtkWidget)

struct _LineBox {
	GtkWidget parent_instance;
	GtkWidget *label;
	int min_lines, max_lines; // 0 and -1: none
};

G_DEFINE_FINAL_TYPE(LineBox, line_box, GTK_TYPE_WIDGET)

// the bottom of line number n, or of the last one
static int lines_height(PangoLayout *layout, int n)
{
	PangoLayoutIter *iter = pango_layout_get_iter(layout);
	while (--n > 0 && pango_layout_iter_next_line(iter))
		;
	int bottom;
	pango_layout_iter_get_line_yrange(iter, NULL, &bottom);
	pango_layout_iter_free(iter);
	return PANGO_PIXELS_CEIL(bottom);
}

// the label's text as it would lay it out at width
static PangoLayout *layout_at(GtkLabel *label, const char *text, int width)
{
	PangoLayout *layout = gtk_widget_create_pango_layout(GTK_WIDGET(label), text);
	pango_layout_set_attributes(layout, gtk_label_get_attributes(label));
	if (gtk_label_get_wrap(label) && width >= 0) {
		pango_layout_set_wrap(layout, gtk_label_get_wrap_mode(label));
		pango_layout_set_width(layout, width * PANGO_SCALE);
	}
	return layout;
}

static int line_height(LineBox *box)
{
	PangoLayout *layout = gtk_widget_create_pango_layout(box->label, " ");
	PangoAttrList *plain = g_object_get_data(G_OBJECT(box->label), "atl-plain-attributes");
	pango_layout_set_attributes(layout, plain);
	int height = lines_height(layout, 1);
	g_object_unref(layout);
	return height;
}

static GtkSizeRequestMode line_box_get_request_mode(GtkWidget *widget)
{
	return GTK_SIZE_REQUEST_HEIGHT_FOR_WIDTH;
}

static void line_box_measure(GtkWidget *widget, GtkOrientation orientation, int for_size, int *minimum, int *natural, int *minimum_baseline, int *natural_baseline)
{
	LineBox *box = ATL_LINE_BOX(widget);
	if (orientation == GTK_ORIENTATION_HORIZONTAL) {
		gtk_widget_measure(box->label, orientation, -1, minimum, natural, NULL, NULL);
		return;
	}
	gtk_widget_measure(box->label, orientation, for_size, NULL, natural, NULL, NULL);
	if (box->max_lines == 0) {
		*natural = 0;
	} else if (box->max_lines > 0) {
		PangoLayout *layout = layout_at(GTK_LABEL(box->label), gtk_label_get_text(GTK_LABEL(box->label)), for_size);
		*natural = MIN(*natural, lines_height(layout, box->max_lines));
		g_object_unref(layout);
	}
	if (box->min_lines > 0)
		*natural = MAX(*natural, box->min_lines * line_height(box));
	*minimum = *natural;
}

// the label gets the height of its whole text: what is below the box is cut
static void line_box_size_allocate(GtkWidget *widget, int width, int height, int baseline)
{
	GtkWidget *label = ATL_LINE_BOX(widget)->label;
	int min_width, natural;
	gtk_widget_measure(label, GTK_ORIENTATION_HORIZONTAL, -1, &min_width, NULL, NULL, NULL);
	width = MAX(width, min_width);
	gtk_widget_measure(label, GTK_ORIENTATION_VERTICAL, width, NULL, &natural, NULL, NULL);
	gtk_widget_size_allocate(label, &(GtkAllocation){0, 0, width, MAX(height, natural)}, -1);
}

/* The cut ends at the last whole line shown: a box higher than its lines, as one with an exact
 * height, has no part of the next one either. */
static void line_box_snapshot(GtkWidget *widget, GtkSnapshot *snapshot)
{
	LineBox *box = ATL_LINE_BOX(widget);
	int width = gtk_widget_get_width(widget), height = gtk_widget_get_height(widget);
	if (box->max_lines > 0) {
		PangoLayout *layout = gtk_label_get_layout(GTK_LABEL(box->label));
		if (pango_layout_get_line_count(layout) > box->max_lines)
			height = MIN(height, lines_height(layout, box->max_lines));
	}
	gtk_snapshot_push_clip(snapshot, &GRAPHENE_RECT_INIT(0, 0, width, box->max_lines == 0 ? 0 : height));
	gtk_widget_snapshot_child(widget, box->label, snapshot);
	gtk_snapshot_pop(snapshot);
}

static void line_box_dispose(GObject *object)
{
	g_clear_pointer(&ATL_LINE_BOX(object)->label, gtk_widget_unparent);
	G_OBJECT_CLASS(line_box_parent_class)->dispose(object);
}

static void line_box_class_init(LineBoxClass *class)
{
	G_OBJECT_CLASS(class)->dispose = line_box_dispose;
	GTK_WIDGET_CLASS(class)->get_request_mode = line_box_get_request_mode;
	GTK_WIDGET_CLASS(class)->measure = line_box_measure;
	GTK_WIDGET_CLASS(class)->size_allocate = line_box_size_allocate;
	GTK_WIDGET_CLASS(class)->snapshot = line_box_snapshot;
}

static void line_box_init(LineBox *box)
{
	box->max_lines = -1;
}

/* What Java set on a text node; apply shows it. */
struct text {
	GtkLabel *label;
	LineBox *lines;
	GtkWidget *box, *column; // left, column, right in the box; top, lines, bottom in the column
	GtkWidget *pictures[4];  // left, top, right, bottom
	char *content;
	PangoAttrList *runs;
	bool colored, selectable;
	uint32_t color;
	float size; // px, 0: GTK's
	int min_lines, max_lines;
	enum ui_ellipsize ellipsize;
	guint waiting; // apply's tick callback after a snapshot
};

static struct text *text_of(void *handle)
{
	return g_object_get_data(G_OBJECT(handle), "atl-text");
}

GtkLabel *text_get_label(GtkWidget *handle)
{
	struct text *text = text_of(handle);
	return text ? text->label : NULL;
}

static void insert(PangoAttrList *list, PangoAttribute *attribute, guint start, guint end)
{
	attribute->start_index = start;
	attribute->end_index = end;
	pango_attr_list_insert(list, attribute);
}

static guint16 channel(uint32_t argb, int shift)
{
	return ((argb >> shift) & 0xff) * 0x101;
}

static void insert_color(PangoAttrList *list, uint32_t argb, bool background, guint start, guint end)
{
	guint16 r = channel(argb, 16), g = channel(argb, 8), b = channel(argb, 0);
	// Pango takes an alpha of 0 for an unset one
	guint16 alpha = MAX(channel(argb, 24), 1);
	insert(list, background ? pango_attr_background_new(r, g, b) : pango_attr_foreground_new(r, g, b), start, end);
	insert(list, background ? pango_attr_background_alpha_new(alpha) : pango_attr_foreground_alpha_new(alpha), start, end);
}

static PangoAttrList *plain_attributes(bool colored, uint32_t color, float size)
{
	PangoAttrList *list = pango_attr_list_new();
	// tabular digits, as a Paint measures them (gfx/gsk/text.c)
	insert(list, pango_attr_font_features_new("tnum"), PANGO_ATTR_INDEX_FROM_TEXT_BEGINNING, PANGO_ATTR_INDEX_TO_TEXT_END);
	if (colored)
		insert_color(list, color, false, PANGO_ATTR_INDEX_FROM_TEXT_BEGINNING, PANGO_ATTR_INDEX_TO_TEXT_END);
	if (size > 0)
		insert(list, pango_attr_size_new_absolute(lroundf(size * PANGO_SCALE)), PANGO_ATTR_INDEX_FROM_TEXT_BEGINNING, PANGO_ATTR_INDEX_TO_TEXT_END);
	return list;
}

static void apply(struct text *text)
{
	if (strcmp(gtk_label_get_text(text->label), text->content))
		gtk_label_set_text(text->label, text->content);
	PangoAttrList *list = plain_attributes(text->colored, text->color, text->size);
	g_object_set_data_full(G_OBJECT(text->label), "atl-plain-attributes", pango_attr_list_copy(list), (GDestroyNotify)pango_attr_list_unref);
	if (text->runs) {
		GSList *runs = pango_attr_list_get_attributes(text->runs);
		for (GSList *l = runs; l; l = l->next)
			pango_attr_list_insert(list, l->data);
		g_slist_free(runs);
	}
	if (!pango_attr_list_equal(list, gtk_label_get_attributes(text->label)))
		gtk_label_set_attributes(text->label, list);
	pango_attr_list_unref(list);

	// Pango ellipsizes each paragraph to a line of its own, so only a text of one line takes it
	bool ellipsized = text->ellipsize != UI_ELLIPSIZE_NONE && text->max_lines == 1;
	gtk_label_set_wrap(text->label, !ellipsized);
	gtk_label_set_ellipsize(text->label, !ellipsized                                ? PANGO_ELLIPSIZE_NONE
	                                     : text->ellipsize == UI_ELLIPSIZE_START  ? PANGO_ELLIPSIZE_START
	                                     : text->ellipsize == UI_ELLIPSIZE_MIDDLE ? PANGO_ELLIPSIZE_MIDDLE
	                                                                              : PANGO_ELLIPSIZE_END);
	if (text->lines->min_lines != text->min_lines || text->lines->max_lines != text->max_lines) {
		text->lines->min_lines = text->min_lines;
		text->lines->max_lines = text->max_lines;
		gtk_widget_queue_resize(GTK_WIDGET(text->lines));
	}
	if (gtk_label_get_selectable(text->label) != text->selectable) {
		gtk_label_set_selectable(text->label, text->selectable);
		if (text->selectable)
			input_take_native(GTK_WIDGET(text->label));
		else
			input_return_native(GTK_WIDGET(text->label));
	}
}

static gboolean apply_in_tick(GtkWidget *label, GdkFrameClock *clock, gpointer data)
{
	struct text *text = data;
	text->waiting = 0;
	apply(text);
	return G_SOURCE_REMOVE;
}

// an app may change a text from its onDraw, inside GTK's snapshot, where no resize may be queued
static void changed(struct text *text)
{
	if (!snapshot_in_progress)
		apply(text);
	else if (!text->waiting)
		text->waiting = gtk_widget_add_tick_callback(GTK_WIDGET(text->label), apply_in_tick, text, NULL);
}

static void text_free(gpointer data)
{
	struct text *text = data;
	g_free(text->content);
	if (text->runs)
		pango_attr_list_unref(text->runs);
	if (text->waiting)
		gtk_widget_remove_tick_callback(GTK_WIDGET(text->label), text->waiting);
	g_object_unref(text->label);
	g_free(text);
}

GtkWidget *text_box_new(GtkWidget *handle, const char *class_name, const char *content)
{
	struct text *text = g_new0(struct text, 1);
	text->content = g_strdup(content ?: "");
	text->max_lines = -1;
	text->box = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, 0);
	text->column = gtk_box_new(GTK_ORIENTATION_VERTICAL, 0);
	text->lines = g_object_new(line_box_get_type(), NULL);
	text->lines->label = gtk_label_new(content);
	text->label = g_object_ref_sink(GTK_LABEL(text->lines->label));
	gtk_label_set_wrap(text->label, TRUE);
	gtk_label_set_wrap_mode(text->label, PANGO_WRAP_WORD_CHAR);
	gtk_label_set_xalign(text->label, 0);
	gtk_label_set_yalign(text->label, 0);
	gtk_widget_set_parent(text->lines->label, GTK_WIDGET(text->lines));
	gtk_widget_set_hexpand(text->column, TRUE);
	gtk_widget_set_vexpand(GTK_WIDGET(text->lines), TRUE);
	gtk_box_append(GTK_BOX(text->column), GTK_WIDGET(text->lines));
	gtk_box_append(GTK_BOX(text->box), text->column);
	GObject *owner = G_OBJECT(handle ?: text->box);
	g_object_set_data_full(owner, "atl-text", text, text_free);
	g_object_set_data_full(owner, "atl-class-name", g_strdup(class_name), g_free);
	return text->box;
}

struct ui_view *ui_text_new(struct atl_ref *view_ref, const char *class_name, const struct ui_view_traits *traits, const char *text)
{
	return toolkit_node_new(text_box_new(NULL, class_name, text), view_ref, traits);
}

void ui_text_set_styled(struct ui_view *view, const char *content, const struct ui_text_run *runs, size_t n_runs)
{
	struct text *text = text_of(view);
	if (!text)
		return;
	g_free(text->content);
	text->content = g_strdup(content ?: "");
	g_clear_pointer(&text->runs, pango_attr_list_unref);
	if (n_runs)
		text->runs = pango_attr_list_new();
	for (size_t i = 0; i < n_runs; i++) {
		const struct ui_text_run *run = &runs[i];
		guint start = atl_utf8_offset(text->content, run->start), end = atl_utf8_offset(text->content, run->end);
		if (start >= end)
			continue;
		if (run->set & UI_RUN_COLOR)
			insert_color(text->runs, run->color, false, start, end);
		if (run->set & UI_RUN_BACKGROUND)
			insert_color(text->runs, run->background, true, start, end);
		if (run->set & UI_RUN_SIZE)
			insert(text->runs, pango_attr_size_new_absolute(lroundf(run->size * PANGO_SCALE)), start, end);
		if (run->set & UI_RUN_STYLE) {
			insert(text->runs, pango_attr_weight_new(run->style & UI_TEXT_BOLD ? PANGO_WEIGHT_BOLD : PANGO_WEIGHT_NORMAL), start, end);
			insert(text->runs, pango_attr_style_new(run->style & UI_TEXT_ITALIC ? PANGO_STYLE_ITALIC : PANGO_STYLE_NORMAL), start, end);
		}
		// 0, sans, is the font GTK gives the label
		if ((run->set & UI_RUN_FAMILY) && run->family)
			insert(text->runs, pango_attr_family_new(run->family == 1 ? "serif" : "monospace"), start, end);
		if (run->set & UI_RUN_UNDERLINE)
			insert(text->runs, pango_attr_underline_new(PANGO_UNDERLINE_SINGLE), start, end);
		if (run->set & UI_RUN_STRIKE)
			insert(text->runs, pango_attr_strikethrough_new(TRUE), start, end);
		if (run->set & UI_RUN_BASELINE)
			insert(text->runs, pango_attr_rise_new(lroundf(-run->baseline_shift * PANGO_SCALE)), start, end);
	}
	changed(text);
}

void ui_text_set_color(struct ui_view *view, uint32_t color)
{
	if (GTK_IS_TEXT(view)) {
		PangoAttrList *list = plain_attributes(true, color, 0);
		gtk_text_set_attributes(GTK_TEXT(view), list);
		pango_attr_list_unref(list);
		return;
	}
	struct text *text = text_of(view);
	if (!text)
		return;
	text->colored = true;
	text->color = color;
	changed(text);
}

void ui_text_set_size(struct ui_view *view, float size)
{
	struct text *text = text_of(view);
	if (!text)
		return;
	text->size = size;
	changed(text);
}

float ui_text_get_size(struct ui_view *view)
{
	struct text *text = text_of(view);
	if (text && text->size > 0)
		return text->size;
	PangoContext *context = gtk_widget_get_pango_context(text ? GTK_WIDGET(text->label) : GTK_WIDGET(view));
	const PangoFontDescription *font = pango_context_get_font_description(context);
	float size = pango_font_description_get_size(font) / (float)PANGO_SCALE;
	if (pango_font_description_get_size_is_absolute(font))
		return size;
	double dpi = pango_cairo_context_get_resolution(context);
	return size * (dpi > 0 ? dpi : 96) / 72;
}

void ui_text_set_lines(struct ui_view *view, int min, int max)
{
	struct text *text = text_of(view);
	if (!text)
		return;
	text->min_lines = min;
	text->max_lines = max;
	changed(text);
}

void ui_text_set_ellipsize(struct ui_view *view, enum ui_ellipsize ellipsize)
{
	struct text *text = text_of(view);
	if (!text)
		return;
	text->ellipsize = ellipsize;
	changed(text);
}

// the classes style the children of the widget they are on
void ui_text_set_style(struct ui_view *view, int style)
{
	GtkWidget *wrapper = gtk_widget_get_parent(GTK_WIDGET(view));
	const struct {
		int flag;
		const char *class;
	} classes[] = {{UI_TEXT_BOLD, "ATL-font-bold"}, {UI_TEXT_ITALIC, "ATL-font-italic"}};
	for (size_t i = 0; i < G_N_ELEMENTS(classes); i++) {
		if (style & classes[i].flag)
			gtk_widget_add_css_class(wrapper, classes[i].class);
		else
			gtk_widget_remove_css_class(wrapper, classes[i].class);
	}
}

void ui_text_set_alignment(struct ui_view *view, int alignment)
{
	float align = alignment == UI_TEXT_ALIGN_CENTER ? 0.5 : alignment == UI_TEXT_ALIGN_END ? 1 : 0;
	if (GTK_IS_TEXT(view)) {
		gtk_editable_set_alignment(GTK_EDITABLE(view), align);
		return;
	}
	GtkLabel *label = text_get_label(GTK_WIDGET(view));
	if (!label)
		return;
	gtk_label_set_xalign(label, align);
	gtk_label_set_justify(label, alignment == UI_TEXT_ALIGN_CENTER ? GTK_JUSTIFY_CENTER : alignment == UI_TEXT_ALIGN_END ? GTK_JUSTIFY_RIGHT : GTK_JUSTIFY_LEFT);
}

void ui_text_set_drawables(struct ui_view *view, struct gfx_drawable *left, struct gfx_drawable *top, struct gfx_drawable *right, struct gfx_drawable *bottom)
{
	struct text *text = text_of(view);
	if (!text)
		return;
	struct gfx_drawable *drawables[] = {left, top, right, bottom};
	for (int i = 0; i < 4; i++) {
		GtkBox *box = GTK_BOX(i % 2 ? text->column : text->box);
		if (!drawables[i]) {
			if (text->pictures[i])
				gtk_box_remove(box, text->pictures[i]);
			text->pictures[i] = NULL;
			continue;
		}
		if (!text->pictures[i]) {
			text->pictures[i] = gtk_picture_new();
			gtk_widget_set_halign(text->pictures[i], GTK_ALIGN_CENTER);
			gtk_widget_set_valign(text->pictures[i], GTK_ALIGN_CENTER);
			if (i < 2)
				gtk_box_prepend(box, text->pictures[i]);
			else
				gtk_box_append(box, text->pictures[i]);
		}
		gtk_picture_set_paintable(GTK_PICTURE(text->pictures[i]), GDK_PAINTABLE(drawables[i]));
	}
}

void ui_text_set_selectable(struct ui_view *view, bool selectable)
{
	struct text *text = text_of(view);
	if (!text)
		return;
	text->selectable = selectable;
	changed(text);
}
