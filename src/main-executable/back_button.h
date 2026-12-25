/* SPDX-License-Identifier: MIT */
#ifndef MAIN_BACK_BUTTON_H
#define MAIN_BACK_BUTTON_H

#include <gtk/gtk.h>
#include <stdbool.h>

/* The header bar's Back button, insensitive; one per process. */
GtkWidget *back_button_new(void);
/* Whether Back can be pressed; nothing while there is no button. */
void back_button_set_sensitive(bool sensitive);

#endif
