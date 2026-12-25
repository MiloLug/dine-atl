/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_widget_Spinner.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "WrapperWidget.h"
#include "src/backends/ui/gtk/gtk_ui.h"

/* A GtkDropDown over a list of empty strings, one per item. Both of its factories show views that
 * the Spinner's Java side makes, fills and keeps alive. */

/* the open list on the app's popup background */

G_DECLARE_FINAL_TYPE(PopupBackground, popup_background, POPUP, BACKGROUND, GtkWidget)

struct _PopupBackground {
	GtkWidget parent_instance;
	GtkWidget *list;
	GdkPaintable *paintable;
};

G_DEFINE_FINAL_TYPE(PopupBackground, popup_background, GTK_TYPE_WIDGET)

static void popup_background_snapshot(GtkWidget *widget, GtkSnapshot *snapshot)
{
	PopupBackground *self = POPUP_BACKGROUND(widget);
	if (self->paintable)
		gdk_paintable_snapshot(self->paintable, snapshot, gtk_widget_get_width(widget), gtk_widget_get_height(widget));
	gtk_widget_snapshot_child(widget, self->list, snapshot);
}

static void popup_background_dispose(GObject *object)
{
	PopupBackground *self = POPUP_BACKGROUND(object);
	g_clear_object(&self->paintable);
	g_clear_pointer(&self->list, gtk_widget_unparent);
	G_OBJECT_CLASS(popup_background_parent_class)->dispose(object);
}

static void popup_background_class_init(PopupBackgroundClass *class)
{
	G_OBJECT_CLASS(class)->dispose = popup_background_dispose;
	GTK_WIDGET_CLASS(class)->snapshot = popup_background_snapshot;
	gtk_widget_class_set_layout_manager_type(GTK_WIDGET_CLASS(class), GTK_TYPE_BIN_LAYOUT);
}

static void popup_background_init(PopupBackground *self) {}

static GtkWidget *popup_background_new(GtkWidget *list)
{
	PopupBackground *self = g_object_new(popup_background_get_type(), NULL);
	gtk_widget_add_css_class(GTK_WIDGET(self), "ATL-popup");
	self->list = list;
	gtk_widget_set_parent(list, GTK_WIDGET(self));
	return GTK_WIDGET(self);
}

/* rows; each callback skips a Spinner or a row that Java has collected */

static jobject row_of(GtkListItem *item, JNIEnv *env)
{
	GtkWidget *wrapper = gtk_list_item_get_child(item);
	return wrapper ? wrapper_widget_view_of(WRAPPER_WIDGET(wrapper)->child, env) : NULL;
}

static void setup_row(GtkWidget *drop_down, GtkListItem *item, bool in_list)
{
	JNIEnv *env = get_jni_env();
	jobject this = wrapper_widget_view_of(drop_down, env);
	if (!this)
		return;
	jobject row = jc_Spinner_atlNewRow(env, this, in_list);
	exit_on_exception(env);
	gtk_list_item_set_child(item, gtk_widget_get_parent(GTK_WIDGET(_PTR(jc_get_View_widget(env, row)))));
	(*env)->DeleteLocalRef(env, row);
	(*env)->DeleteLocalRef(env, this);
}

static void on_setup_shown(GtkSignalListItemFactory *factory, GtkListItem *item, GtkWidget *drop_down)
{
	setup_row(drop_down, item, false);
}

static void on_setup_listed(GtkSignalListItemFactory *factory, GtkListItem *item, GtkWidget *drop_down)
{
	setup_row(drop_down, item, true);
}

static void on_bind(GtkSignalListItemFactory *factory, GtkListItem *item, GtkWidget *drop_down)
{
	JNIEnv *env = get_jni_env();
	jobject this = wrapper_widget_view_of(drop_down, env);
	jobject row = row_of(item, env);
	if (this && row) {
		bool enabled = jc_Spinner_atlBindRow(env, this, row, gtk_list_item_get_position(item));
		exit_on_exception(env);
		gtk_list_item_set_activatable(item, enabled);
		gtk_list_item_set_selectable(item, enabled);
		// the insensitivity of a list this row was hidden with stays on it until its own changes
		GtkWidget *wrapper = gtk_list_item_get_child(item);
		if (gtk_widget_get_sensitive(wrapper) && !gtk_widget_is_sensitive(wrapper)) {
			gtk_widget_set_sensitive(wrapper, FALSE);
			gtk_widget_set_sensitive(wrapper, TRUE);
		}
	}
	(*env)->DeleteLocalRef(env, row);
	(*env)->DeleteLocalRef(env, this);
}

static void on_unbind(GtkSignalListItemFactory *factory, GtkListItem *item, GtkWidget *drop_down)
{
	JNIEnv *env = get_jni_env();
	jobject this = wrapper_widget_view_of(drop_down, env);
	jobject row = row_of(item, env);
	if (this && row) {
		jc_Spinner_atlUnbindRow(env, this, row);
		exit_on_exception(env);
	}
	(*env)->DeleteLocalRef(env, row);
	(*env)->DeleteLocalRef(env, this);
}

static void on_teardown(GtkSignalListItemFactory *factory, GtkListItem *item, GtkWidget *drop_down)
{
	JNIEnv *env = get_jni_env();
	jobject this = wrapper_widget_view_of(drop_down, env);
	jobject row = row_of(item, env);
	gtk_list_item_set_child(item, NULL);
	if (this && row) {
		jc_Spinner_atlFreeRow(env, this, row);
		exit_on_exception(env);
	}
	(*env)->DeleteLocalRef(env, row);
	(*env)->DeleteLocalRef(env, this);
}

static GtkListItemFactory *row_factory(GtkWidget *drop_down, GCallback on_setup)
{
	GtkListItemFactory *factory = gtk_signal_list_item_factory_new();
	// _object: the factory may outlive the control
	g_signal_connect_object(factory, "setup", on_setup, drop_down, 0);
	g_signal_connect_object(factory, "bind", G_CALLBACK(on_bind), drop_down, 0);
	g_signal_connect_object(factory, "unbind", G_CALLBACK(on_unbind), drop_down, 0);
	g_signal_connect_object(factory, "teardown", G_CALLBACK(on_teardown), drop_down, 0);
	return factory;
}

/* the control */

static void on_selected(GtkDropDown *drop_down, GParamSpec *pspec, gpointer data)
{
	guint position = gtk_drop_down_get_selected(drop_down);
	if (position == GTK_INVALID_LIST_POSITION)
		return;
	JNIEnv *env = get_jni_env();
	jobject this = wrapper_widget_view_of(GTK_WIDGET(drop_down), env);
	if (!this)
		return;
	jc_Spinner_atlSelected(env, this, position);
	exit_on_exception(env);
	(*env)->DeleteLocalRef(env, this);
}

static GtkWidget *part(GtkWidget *drop_down, GType type)
{
	GtkWidget *child = gtk_widget_get_first_child(drop_down);
	while (child && !g_type_is_a(G_OBJECT_TYPE(child), type))
		child = gtk_widget_get_next_sibling(child);
	return child;
}

static PopupBackground *popup_background_of(GtkWidget *drop_down)
{
	return POPUP_BACKGROUND(gtk_popover_get_child(GTK_POPOVER(part(drop_down, GTK_TYPE_POPOVER))));
}

JNIEXPORT jlong JNICALL Java_android_widget_Spinner_native_1constructor(JNIEnv *env, jobject this, jobject context, jobject attrs)
{
	GtkWidget *wrapper = g_object_ref(wrapper_widget_new());
	GtkWidget *drop_down = gtk_drop_down_new(NULL, NULL);
	gtk_widget_set_name(drop_down, "Spinner");
	gtk_widget_add_css_class(drop_down, "ATL-spinner");
	wrapper_widget_set_child(WRAPPER_WIDGET(wrapper), drop_down);
	wrapper_widget_set_jobject(WRAPPER_WIDGET(wrapper), env, this);
	input_take_native(drop_down);

	GtkListItemFactory *shown = row_factory(drop_down, G_CALLBACK(on_setup_shown));
	GtkListItemFactory *listed = row_factory(drop_down, G_CALLBACK(on_setup_listed));
	gtk_drop_down_set_factory(GTK_DROP_DOWN(drop_down), shown);
	gtk_drop_down_set_list_factory(GTK_DROP_DOWN(drop_down), listed);
	g_object_unref(shown);
	g_object_unref(listed);

	GtkPopover *popover = GTK_POPOVER(part(drop_down, GTK_TYPE_POPOVER));
	GtkWidget *list = g_object_ref(gtk_popover_get_child(popover));
	gtk_popover_set_child(popover, NULL);
	gtk_popover_set_child(popover, popup_background_new(list));
	g_object_unref(list);
	g_signal_connect(drop_down, "notify::selected", G_CALLBACK(on_selected), NULL);
	return _INTPTR(drop_down);
}

static void select_quietly(GtkDropDown *drop_down, int position)
{
	g_signal_handlers_block_by_func(drop_down, on_selected, NULL);
	gtk_drop_down_set_selected(drop_down, position < 0 ? GTK_INVALID_LIST_POSITION : (guint)position);
	g_signal_handlers_unblock_by_func(drop_down, on_selected, NULL);
}

JNIEXPORT void JNICALL Java_android_widget_Spinner_native_1setItems(JNIEnv *env, jobject this, jlong widget, jint count, jint selected)
{
	GtkDropDown *drop_down = GTK_DROP_DOWN(_PTR(widget));
	GtkStringList *items = gtk_string_list_new(NULL);
	for (int i = 0; i < count; i++)
		gtk_string_list_append(items, "");
	g_signal_handlers_block_by_func(drop_down, on_selected, NULL);
	gtk_drop_down_set_model(drop_down, G_LIST_MODEL(items));
	g_signal_handlers_unblock_by_func(drop_down, on_selected, NULL);
	g_object_unref(items);
	select_quietly(drop_down, selected);
}

JNIEXPORT void JNICALL Java_android_widget_Spinner_native_1setSelection(JNIEnv *env, jobject this, jlong widget, jint position)
{
	select_quietly(GTK_DROP_DOWN(_PTR(widget)), position);
}

JNIEXPORT void JNICALL Java_android_widget_Spinner_native_1setPopupBackground(JNIEnv *env, jobject this, jlong widget, jlong paintable)
{
	PopupBackground *background = popup_background_of(_PTR(widget));
	if (paintable)
		g_object_ref(_PTR(paintable));
	g_clear_object(&background->paintable);
	background->paintable = _PTR(paintable);
	gtk_widget_queue_draw(GTK_WIDGET(background));
}

JNIEXPORT void JNICALL Java_android_widget_Spinner_native_1setControlColor(JNIEnv *env, jobject this, jlong widget, jint color)
{
	ui_text_set_color((struct ui_view *)part(_PTR(widget), GTK_TYPE_TOGGLE_BUTTON), color);
	ui_text_set_color((struct ui_view *)popup_background_of(_PTR(widget)), color);
}

JNIEXPORT void JNICALL Java_android_widget_Spinner_native_1open(JNIEnv *env, jobject this, jlong widget)
{
	GtkWidget *drop_down = _PTR(widget);
	if (!gtk_widget_get_mapped(drop_down))
		return;
	gtk_toggle_button_set_active(GTK_TOGGLE_BUTTON(part(drop_down, GTK_TYPE_TOGGLE_BUTTON)), TRUE);
	// Weston refuses a popup that no input asked for: GTK then takes the list for open but shows none
	GtkWidget *popover = part(drop_down, GTK_TYPE_POPOVER);
	if (!gtk_widget_get_mapped(popover))
		gtk_popover_popdown(GTK_POPOVER(popover));
}

// an app's background has its own arrow
JNIEXPORT void JNICALL Java_android_widget_Spinner_native_1setBackgroundColor(JNIEnv *env, jobject this, jlong widget, jint color)
{
	ui_view_set_background_color(_PTR(widget), color);
	gtk_drop_down_set_show_arrow(GTK_DROP_DOWN(_PTR(widget)), FALSE);
}

JNIEXPORT void JNICALL Java_android_widget_Spinner_native_1setBackgroundDrawable(JNIEnv *env, jobject this, jlong widget, jlong paintable)
{
	ui_view_set_background_drawable(_PTR(widget), _PTR(paintable));
	gtk_drop_down_set_show_arrow(GTK_DROP_DOWN(_PTR(widget)), !paintable);
}
