/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_widget_PopupMenu.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"
#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "app.h"
#include "menu.h"
#include "upcall.h"

struct atl_menu {
	struct atl_app *app;
	jobject popup;  // the Java PopupMenu, held while the menu is up
	void *backend;  // ui_menu_show's
	bool answered;  // Java got its result: an item, or the dismissal
	struct atl_menu *next; // of app->menus
};

struct posted_answer {
	struct atl_menu *menu;
	int index;
};

static void tell_java(JNIEnv *env, struct atl_menu *menu, int index)
{
	menu->answered = true;
	jc_PopupMenu_atlMenuResult(env, menu->popup, index);
}

// the backend's one answer: after a Java dismissal it only frees
static void answer_posted(void *data)
{
	struct posted_answer *answer = data;
	struct atl_menu *menu = answer->menu;
	JNIEnv *env = get_jni_env();
	if (!menu->answered) {
		tell_java(env, menu, answer->index);
		exit_on_exception(env);
	}
	struct atl_menu **link = &menu->app->menus;
	while (*link != menu)
		link = &(*link)->next;
	*link = menu->next;
	ui_menu_free(menu->backend);
	_UNREF(menu->popup);
	free(menu);
	free(answer);
}

void menu_app_over(JNIEnv *env, struct atl_app *app)
{
	for (struct atl_menu *menu = app->menus; menu; menu = menu->next) {
		_UNREF(menu->popup);
		menu->popup = NULL;
	}
}

void atl_menu_answer(struct atl_menu *menu, int index)
{
	struct posted_answer *answer = malloc(sizeof(*answer));
	*answer = (struct posted_answer){menu, index};
	if (!atl_input_post(menu->app, answer_posted, answer))
		free(answer); // the app ended
}

// titles, parents and flags (1 enabled, 2 checkable, 4 checked, 8 has a submenu) per item, depth first
JNIEXPORT jlong JNICALL Java_android_widget_PopupMenu_nativeShow(JNIEnv *env, jobject this, jlong anchor, jobjectArray titles, jintArray parents, jintArray flags)
{
	struct atl_app *app = atl_app_current();
	if (!app) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalStateException), "the calling thread belongs to no app");
		return 0;
	}
	int n = (*env)->GetArrayLength(env, titles);
	jint *parent = (*env)->GetIntArrayElements(env, parents, NULL);
	if (!parent)
		return 0;
	jint *flag = (*env)->GetIntArrayElements(env, flags, NULL);
	if (!flag) {
		(*env)->ReleaseIntArrayElements(env, parents, parent, JNI_ABORT);
		return 0;
	}
	struct ui_menu_item *items = calloc(n ? n : 1, sizeof(*items));
	for (int i = 0; i < n && !(*env)->ExceptionCheck(env); i++) {
		jstring title = (*env)->GetObjectArrayElement(env, titles, i);
		items[i] = (struct ui_menu_item){
			.title = jstring_to_utf8(env, title),
			.parent = parent[i],
			.enabled = flag[i] & 1,
			.checkable = flag[i] & 2,
			.checked = flag[i] & 4,
			.has_submenu = flag[i] & 8,
		};
		(*env)->DeleteLocalRef(env, title);
	}
	(*env)->ReleaseIntArrayElements(env, parents, parent, JNI_ABORT);
	(*env)->ReleaseIntArrayElements(env, flags, flag, JNI_ABORT);
	struct atl_menu *menu = NULL;
	if (!(*env)->ExceptionCheck(env)) {
		menu = calloc(1, sizeof(*menu));
		menu->app = app;
		menu->popup = _REF(this);
		menu->next = menu->app->menus;
		menu->app->menus = menu;
		menu->backend = ui_menu_show(atl_thread_app_window(), _PTR(anchor), items, n, menu);
	}
	for (int i = 0; i < n; i++)
		free((char *)items[i].title);
	free(items);
	return _INTPTR(menu);
}

// Java hears of its dismissal here, and what its listener throws is dismiss()'s; the backend's answer then only frees
JNIEXPORT void JNICALL Java_android_widget_PopupMenu_nativeClose(JNIEnv *env, jobject this, jlong ptr)
{
	struct atl_menu *menu = _PTR(ptr);
	if (menu->answered)
		return;
	ui_menu_close(menu->backend);
	tell_java(env, menu, UI_MENU_DISMISSED);
}
