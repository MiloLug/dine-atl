/* SPDX-License-Identifier: MIT */
#include "src/backends/ui/gtk/gtk_ui.h"
#include "src/shared/nav.h"

#include "back_button.h"

static GtkWidget *button; // weak

static void clicked(GtkButton *clicked_button, gpointer data)
{
	atl_nav_back(host_app);
}

GtkWidget *back_button_new(void)
{
	button = gtk_button_new_from_icon_name("go-previous");
	g_object_add_weak_pointer(G_OBJECT(button), (gpointer *)&button);
	gtk_widget_set_sensitive(button, FALSE);
	gtk_widget_set_focusable(button, FALSE); // keys belong to the app's views
	gtk_widget_set_focus_on_click(button, FALSE);
	g_signal_connect(button, "clicked", G_CALLBACK(clicked), NULL);
	return button;
}

void back_button_set_sensitive(bool sensitive)
{
	if (button)
		gtk_widget_set_sensitive(button, sensitive);
}
