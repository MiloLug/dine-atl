// SPDX-License-Identifier: MIT
#include <gtk/gtk.h>

#include <stdio.h>
#include <stdlib.h>

#include "src/api-impl-jni/widgets/WrapperWidget.h"
#include "src/shared/menu.h"
#include "src/shared/test_hooks.h"
#include "src/slots/ui.h"

/* A GtkPopoverMenu over the anchor. Item i is the action "menu.<i>". */

struct menu {
	struct atl_menu *menu;
	GtkWidget *popover; // a ref
	bool answered;
	guint dismissal; // a close waits here for the activation that can follow it
	int script;      // the item a script picks, or UI_MENU_DISMISSED
	guint script_source;
};

static void answer(struct menu *shown, int index)
{
	g_clear_handle_id(&shown->dismissal, g_source_remove);
	if (shown->answered)
		return;
	shown->answered = true;
	atl_menu_answer(shown->menu, index);
}

static void on_pick(GSimpleAction *action, GVariant *parameter, gpointer data)
{
	answer(data, atoi(g_action_get_name(G_ACTION(action))));
}

static gboolean dismissed(gpointer data)
{
	struct menu *shown = data;
	shown->dismissal = 0;
	answer(shown, UI_MENU_DISMISSED);
	return G_SOURCE_REMOVE;
}

static void on_closed(GtkPopover *popover, struct menu *shown)
{
	if (!shown->answered && !shown->dismissal)
		shown->dismissal = g_idle_add(dismissed, shown);
}

static gboolean run_script(gpointer data)
{
	struct menu *shown = data;
	shown->script_source = 0;
	if (shown->script != UI_MENU_DISMISSED) {
		char *action = g_strdup_printf("menu.%d", shown->script);
		gtk_widget_activate_action(shown->popover, action, NULL);
		g_free(action);
	}
	gtk_popover_popdown(GTK_POPOVER(shown->popover));
	return G_SOURCE_REMOVE;
}

// a label's underscore marks a mnemonic
static char *escaped(const char *title)
{
	GString *label = g_string_new(title ?: "");
	g_string_replace(label, "_", "__", 0);
	return g_string_free(label, FALSE);
}

static GMenuModel *build(struct menu *shown, const struct ui_menu_item *items, int n, GActionMap *actions)
{
	GMenu **menus = g_new0(GMenu *, n + 1); // each submenu by its item, the top one last
	menus[n] = g_menu_new();
	for (int i = 0; i < n; i++) {
		GMenu *parent = menus[items[i].parent >= 0 ? items[i].parent : n];
		char *label = escaped(items[i].title);
		if (items[i].has_submenu) {
			menus[i] = g_menu_new();
			g_menu_append_submenu(parent, label, G_MENU_MODEL(menus[i]));
			g_free(label);
			continue;
		}
		char name[12];
		snprintf(name, sizeof(name), "%d", i);
		GSimpleAction *action = items[i].checkable ? g_simple_action_new_stateful(name, NULL, g_variant_new_boolean(items[i].checked)) : g_simple_action_new(name, NULL);
		g_simple_action_set_enabled(action, items[i].enabled);
		g_signal_connect(action, "activate", G_CALLBACK(on_pick), shown);
		g_action_map_add_action(actions, G_ACTION(action));
		g_object_unref(action);
		char *target = g_strdup_printf("menu.%d", i);
		g_menu_append(parent, label, target);
		g_free(target);
		g_free(label);
	}
	for (int i = 0; i < n; i++)
		g_clear_object(&menus[i]);
	GMenuModel *model = G_MENU_MODEL(menus[n]);
	g_free(menus);
	return model;
}

void *ui_menu_show(struct ui_window *window, struct ui_view *anchor, const struct ui_menu_item *items, int n, struct atl_menu *menu)
{
	struct menu *shown = g_new0(struct menu, 1);
	shown->menu = menu;
	GSimpleActionGroup *actions = g_simple_action_group_new();
	GMenuModel *model = build(shown, items, n, G_ACTION_MAP(actions));
	shown->popover = g_object_ref_sink(gtk_popover_menu_new_from_model(model));
	g_object_unref(model);
	gtk_widget_insert_action_group(shown->popover, "menu", G_ACTION_GROUP(actions));
	g_object_unref(actions);

	GtkWidget *at = gtk_widget_get_parent(GTK_WIDGET(anchor));
	graphene_rect_t bounds;
	if (!gtk_widget_get_mapped(at) || !gtk_widget_compute_bounds(at, GTK_WIDGET(window), &bounds)) {
		answer(shown, UI_MENU_DISMISSED);
		return shown;
	}
	WrapperWidget *wrapper = WRAPPER_WIDGET(at);
	gtk_widget_set_parent(shown->popover, GTK_WIDGET(window));
	gtk_popover_set_has_arrow(GTK_POPOVER(shown->popover), FALSE);
	gtk_popover_set_position(GTK_POPOVER(shown->popover), GTK_POS_BOTTOM);
	gtk_popover_set_pointing_to(GTK_POPOVER(shown->popover),
	                            &(GdkRectangle){bounds.origin.x, bounds.origin.y, wrapper->real_width ?: bounds.size.width, wrapper->real_height ?: bounds.size.height});
	g_signal_connect(shown->popover, "closed", G_CALLBACK(on_closed), shown);
	gtk_popover_popup(GTK_POPOVER(shown->popover));
#ifdef ATL_TEST_HOOKS
	printf("menu: presented %d\n", n);
	fflush(stdout);
#endif
	if (atl_menu_scripted(items, n, &shown->script))
		shown->script_source = g_idle_add(run_script, shown);
	return shown;
}

void ui_menu_close(void *handle)
{
	struct menu *shown = handle;
	answer(shown, UI_MENU_DISMISSED);
	gtk_popover_popdown(GTK_POPOVER(shown->popover));
}

void ui_menu_free(void *handle)
{
	struct menu *shown = handle;
	g_clear_handle_id(&shown->dismissal, g_source_remove);
	g_clear_handle_id(&shown->script_source, g_source_remove);
	g_signal_handlers_disconnect_by_data(shown->popover, shown);
	gtk_widget_insert_action_group(shown->popover, "menu", NULL); // its actions' handlers have shown too
	if (gtk_widget_get_parent(shown->popover))
		gtk_widget_unparent(shown->popover);
	g_object_unref(shown->popover);
	g_free(shown);
}
