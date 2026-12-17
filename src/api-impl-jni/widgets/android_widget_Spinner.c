#include <gtk/gtk.h>

#include "../defines.h"
#include "../util.h"
#include "jni_calls.h"

#include "AdapterView.h"
#include "WrapperWidget.h"
#include "src/backends/ui/gtk/gtk_ui.h"

#include "../generated_headers/android_view_View.h"
#include "../generated_headers/android_widget_Spinner.h"

static void range_list_model_init(RangeListModel *list_model) {}
static void range_list_model_class_init(RangeListModelClass *class) {}

static guint range_list_model_get_n_items(GListModel *list_model)
{
	return (RANGE_LIST_MODEL(list_model))->n_items;
}

static gpointer range_list_model_get_item(GListModel *list_model, guint index)
{
	if (index >= RANGE_LIST_MODEL(list_model)->n_items)
		return NULL;
	RangeListItem *item = g_object_new(range_list_item_get_type(), NULL);
	item->model = RANGE_LIST_MODEL(list_model);
	return item;
}

static void range_list_model_model_init(GListModelInterface *iface)
{
	iface->get_n_items = range_list_model_get_n_items;
	iface->get_item_type = (GType (*)(GListModel *))range_list_item_get_type;
	iface->get_item = range_list_model_get_item;
}

G_DEFINE_TYPE_WITH_CODE(RangeListModel, range_list_model, G_TYPE_OBJECT,
                        G_IMPLEMENT_INTERFACE(G_TYPE_LIST_MODEL, range_list_model_model_init))

static void range_list_item_class_init(RangeListItemClass *cls) {}
static void range_list_item_init(RangeListItem *self) {}
G_DEFINE_TYPE(RangeListItem, range_list_item, G_TYPE_OBJECT)

static void row_view_release(gpointer view)
{
	JNIEnv *env = get_jni_env();
	jc_View_dispatchDetachedFromWindow(env, view);
	exit_on_exception(env);
	_UNREF(view);
}

static void bind_listitem_cb(GtkListItemFactory *factory, GtkListItem *list_item, jobject this)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 8); // GTK calls it from the base JNI frame

	guint index = gtk_list_item_get_position(list_item);
	WrapperWidget *wrapper = WRAPPER_WIDGET(gtk_list_item_get_child(list_item));
	RangeListModel *model = RANGE_LIST_ITEM(gtk_list_item_get_item(list_item))->model;
	int n_items = g_list_model_get_n_items(G_LIST_MODEL(model));
	if (index >= n_items) {
		printf("invalid index: %d >= %d\n", index, n_items);
		exit(0);
	}
	jobject view = jc_SpinnerAdapter_getDropDownView(env, model->adapter, index, wrapper ? wrapper->jobj : NULL, model->jobject);
	exit_on_exception(env);
	/* the wrapper's ref is weak: the row keeps the view alive while its widget is the row's child,
	 * and the view is attached as a row's root while bound */
	jobject old_view = g_object_steal_data(G_OBJECT(list_item), "atl-view");
	if (old_view && !(*env)->IsSameObject(env, old_view, view))
		row_view_release(old_view);
	else if (old_view)
		_UNREF(old_view);
	jc_View_dispatchAttachedToWindow(env, view);
	exit_on_exception(env);
	g_object_set_data_full(G_OBJECT(list_item), "atl-view", _REF(view), row_view_release);
	GtkWidget *child = gtk_widget_get_parent(GTK_WIDGET(_PTR(jc_get_View_widget(env, view))));
	jobject background_drawable = jc_get_Spinner_popupBackground(env, this);
	GdkPaintable *background_paintable = background_drawable ? GDK_PAINTABLE(_PTR(jc_get_Drawable_paintable(env, background_drawable))) : NULL;
	wrapper_widget_set_background(WRAPPER_WIDGET(child), background_paintable);
	gtk_list_item_set_child(list_item, child);
	(*env)->PopLocalFrame(env, NULL);
}

JNIEXPORT jlong JNICALL Java_android_widget_Spinner_native_1constructor(JNIEnv *env, jobject this, jobject context, jobject attrs)
{
	WrapperWidget *wrapper = g_object_ref(WRAPPER_WIDGET(wrapper_widget_new()));
	wrapper_widget_set_jobject(wrapper, env, this);
	GtkListItemFactory *factory = gtk_signal_list_item_factory_new();
	g_signal_connect(factory, "bind", G_CALLBACK(bind_listitem_cb), wrapper->jobj);
	RangeListModel *model = g_object_new(range_list_model_get_type(), NULL);
	GtkWidget *dropdown = gtk_drop_down_new(G_LIST_MODEL(model), NULL);
	gtk_drop_down_set_factory(GTK_DROP_DOWN(dropdown), factory);
	model->list_view = dropdown;
	model->jobject = _WEAK_REF(this);
	wrapper_widget_set_child(WRAPPER_WIDGET(wrapper), dropdown);
	gtk_widget_set_name(dropdown, "Spinner");
	input_take_native(dropdown);
	return _INTPTR(dropdown);
}

JNIEXPORT void JNICALL Java_android_widget_Spinner_native_1setAdapter(JNIEnv *env, jobject this, jlong widget_ptr, jobject adapter)
{
	GtkDropDown *dropdown = GTK_DROP_DOWN(_PTR(widget_ptr));
	RangeListModel *model = RANGE_LIST_MODEL(gtk_drop_down_get_model(dropdown));

	guint n_items = adapter ? jc_Adapter_getCount(env, adapter) : 0;
	if ((*env)->ExceptionCheck(env))
		return;
	if (model->adapter)
		_UNREF(model->adapter);
	model->adapter = adapter ? _REF(adapter) : NULL;
	guint old_n_items = model->n_items;
	model->n_items = n_items;
	g_list_model_items_changed(G_LIST_MODEL(model), 0, old_n_items, model->n_items);
}

static void on_selected_changed(GtkDropDown *dropdown, GParamSpec *pspec, jobject listener)
{
	JNIEnv *env = get_jni_env();
	int index = gtk_drop_down_get_selected(dropdown);
	gpointer selected = gtk_drop_down_get_selected_item(dropdown);
	if (!selected)
		return;
	RangeListModel *model = RANGE_LIST_ITEM(selected)->model;
	jc_AdapterView_OnItemSelectedListener_onItemSelected(env, listener, model->jobject, NULL, index, 0);
	exit_on_exception(env);
}

JNIEXPORT void JNICALL Java_android_widget_Spinner_setOnItemSelectedListener(JNIEnv *env, jobject this, jobject listener)
{
	GtkDropDown *dropdown = GTK_DROP_DOWN(_PTR(jc_get_View_widget(env, this)));
	g_signal_connect(dropdown, "notify::selected", G_CALLBACK(on_selected_changed), _REF(listener));
}

JNIEXPORT void JNICALL Java_android_widget_Spinner_native_1setBackgroundDrawable(JNIEnv *env, jobject this, jlong widget_ptr, jlong paintable_ptr)
{
	GtkWidget *widget = GTK_WIDGET(_PTR(widget_ptr));
	// background must be set to the GtkToggleButton which is the first child of the GtkDropDown
	Java_android_view_View_native_1setBackgroundDrawable(env, this, _INTPTR(gtk_widget_get_first_child(widget)), paintable_ptr);
}

JNIEXPORT void JNICALL Java_android_widget_Spinner_native_1setBackgroundColor(JNIEnv *env, jobject this, jlong widget_ptr, jint color)
{
	GtkWidget *widget = GTK_WIDGET(_PTR(widget_ptr));
	// background must be set to the GtkToggleButton which is the first child of the GtkDropDown
	Java_android_view_View_native_1setBackgroundColor(env, this, _INTPTR(gtk_widget_get_first_child(widget)), color);
}
