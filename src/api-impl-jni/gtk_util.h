#ifndef _GTK_UTIL_H_
#define _GTK_UTIL_H_

#include <gtk/gtk.h>

#include "util.h"

void atl_ensure_widget_snapshotability(GtkWidget *widget);
void atl_safe_gtk_widget_set_visible(GtkWidget *widget, gboolean visible);
void atl_safe_gtk_widget_queue_allocate(GtkWidget *widget);
void atl_safe_gtk_widget_queue_resize(GtkWidget *widget);

#endif
