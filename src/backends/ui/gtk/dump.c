/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>

#include <math.h>

#include "src/api-impl-jni/views/AndroidLayout.h"
#include "src/api-impl-jni/widgets/WrapperWidget.h"
#include "src/slots/ui.h"

#include "gtk_ui.h"

// what differs from a new view's, after the text; records' dump prints the same words (GTK can't
// tell an INVISIBLE view's insensitivity from a disabled one's: a disabled one prints only when visible)
static void dump_state(FILE *out, GtkWidget *wrapper, GtkWidget *inner)
{
	GtkWidget *control = g_object_get_data(G_OBJECT(inner), "atl-button-control");
	if (control) {
		bool checked = GTK_IS_TOGGLE_BUTTON(control) ? gtk_toggle_button_get_active(GTK_TOGGLE_BUTTON(control))
		               : GTK_IS_CHECK_BUTTON(control) ? gtk_check_button_get_active(GTK_CHECK_BUTTON(control))
		               : GTK_IS_SWITCH(control)       ? gtk_switch_get_active(GTK_SWITCH(control))
		                                              : false;
		if (checked)
			fputs(" checked", out);
		if (gtk_widget_get_state_flags(control) & GTK_STATE_FLAG_ACTIVE)
			fputs(" pressed", out);
	}
	if (GTK_IS_SCROLLED_WINDOW(inner)) {
		long x = lround(gtk_adjustment_get_value(gtk_scrolled_window_get_hadjustment(GTK_SCROLLED_WINDOW(inner))));
		long y = lround(gtk_adjustment_get_value(gtk_scrolled_window_get_vadjustment(GTK_SCROLLED_WINDOW(inner))));
		if (x || y)
			fprintf(out, " scroll %ld,%ld", x, y);
	}
	if (!gtk_widget_get_visible(wrapper))
		fputs(" gone", out);
	else if (gtk_widget_get_opacity(wrapper) == 0)
		fputs(" invisible", out);
	else if (!gtk_widget_get_sensitive(wrapper))
		fputs(" disabled", out);
	// what the label applies: a label of more than one line takes none (:=bug-tracker::ATL-153=:)
	GtkLabel *label = text_get_label(inner);
	PangoEllipsizeMode ellipsize = label ? gtk_label_get_ellipsize(label) : PANGO_ELLIPSIZE_NONE;
	if (ellipsize != PANGO_ELLIPSIZE_NONE)
		fputs(ellipsize == PANGO_ELLIPSIZE_START ? " ellipsize start" : ellipsize == PANGO_ELLIPSIZE_MIDDLE ? " ellipsize middle" : " ellipsize end", out);
}

static void dump_view(FILE *out, GtkWidget *wrapper, GtkWidget *parent, int depth)
{
	WrapperWidget *wrapper_widget = WRAPPER_WIDGET(wrapper);
	GtkWidget *inner = wrapper_widget->child;
	const char *text_class = g_object_get_data(G_OBJECT(inner), "atl-class-name");
	graphene_rect_t bounds;
	if (!gtk_widget_compute_bounds(wrapper, parent, &bounds))
		graphene_rect_init(&bounds, 0, 0, 0, 0);
	// wrappers laid out from Java get allocated 0x0 and keep their size in real_width and real_height
	long width = wrapper_widget->real_width ?: lroundf(bounds.size.width);
	long height = wrapper_widget->real_height ?: lroundf(bounds.size.height);

	fprintf(out, "viewtree: %*s%s %ld,%ld %ldx%ld", depth * 2, "", text_class ?: gtk_widget_get_name(inner),
	        lroundf(bounds.origin.x), lroundf(bounds.origin.y), width, height);
	if (text_class)
		fprintf(out, " \"%s\"", gtk_label_get_text(text_get_label(inner)));
	dump_state(out, wrapper, inner);
	fputc('\n', out);

	if (!ATL_IS_ANDROID_LAYOUT(gtk_widget_get_layout_manager(inner)))
		return;
	for (GtkWidget *child = gtk_widget_get_first_child(inner); child; child = gtk_widget_get_next_sibling(child)) {
		if (WRAPPER_IS_WIDGET(child))
			dump_view(out, child, wrapper, depth + 1);
	}
}

void ui_window_dump(struct ui_window *window, FILE *out)
{
	GtkWidget *root = gtk_stack_get_visible_child(window_stack(window));
	if (root)
		dump_view(out, root, root, 0);
	GtkWidget *overlay = gtk_widget_get_parent(GTK_WIDGET(window_stack(window)));
	for (GtkWidget *child = gtk_widget_get_first_child(overlay); child; child = gtk_widget_get_next_sibling(child)) {
		if (!g_object_get_data(G_OBJECT(child), "atl-subwindow"))
			continue;
		graphene_rect_t bounds;
		if (!gtk_widget_compute_bounds(child, overlay, &bounds))
			continue;
		fprintf(out, "viewtree: window dialog %.0f,%.0f %.0fx%.0f\n", bounds.origin.x, bounds.origin.y, bounds.size.width, bounds.size.height);
		dump_view(out, child, child, 1);
	}
	fprintf(out, "viewtree: end\n");
	fflush(out);
}
