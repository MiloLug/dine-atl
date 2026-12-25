/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from
 * core/java/android/content/res/Configuration.java at android-security-10.0.0_r75,
 * Apache License 2.0; see licensing/AOSP.md.
 */
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_content_Context.h"
#include "src/api-impl-jni/generated_headers/android_content_res_Configuration.h"
#include "src/slots/host.h"
#include "src/slots/ui.h"
#include "jni_calls.h"

#include "app.h"
#include "display.h"
#include "upcall.h"

#define CONFIG(name) android_content_res_Configuration_##name

/* Copyright (C) 2008 The Android Open Source Project: reduceScreenLayout's limits */
static jint screen_layout(jint layout, int long_dp, int short_dp)
{
	jint size = CONFIG(SCREENLAYOUT_SIZE_NORMAL);
	if (long_dp < 470)
		size = CONFIG(SCREENLAYOUT_SIZE_SMALL);
	else if (long_dp >= 960 && short_dp >= 720)
		size = CONFIG(SCREENLAYOUT_SIZE_XLARGE);
	else if (long_dp >= 640 && short_dp >= 480)
		size = CONFIG(SCREENLAYOUT_SIZE_LARGE);
	bool is_long = long_dp >= 470 && long_dp * 3 / 5 >= short_dp - 1;

	layout &= ~(CONFIG(SCREENLAYOUT_SIZE_MASK) | CONFIG(SCREENLAYOUT_LONG_MASK));
	return layout | size | (is_long ? CONFIG(SCREENLAYOUT_LONG_YES) : CONFIG(SCREENLAYOUT_LONG_NO));
}

static void apply(JNIEnv *env, jobject config, const struct ui_display *display)
{
	if (display->width != UI_DISPLAY_UNKNOWN && display->height != UI_DISPLAY_UNKNOWN) {
		int density = atl_screen_get()->density_dpi;
		int width = display->width * 160 / density;
		int height = display->height * 160 / density;
		jc_set_Configuration_screenWidthDp(env, config, width);
		jc_set_Configuration_screenHeightDp(env, config, height);
		jint layout = jc_get_Configuration_screenLayout(env, config);
		jc_set_Configuration_screenLayout(env, config, screen_layout(layout, width > height ? width : height, width > height ? height : width));
	}
	jint night = display->night != UI_DISPLAY_UNKNOWN ? display->night : jc_get_Configuration_uiMode(env, config);
	jc_set_Configuration_uiMode(env, config, CONFIG(UI_MODE_TYPE_NORMAL) | (night & CONFIG(UI_MODE_NIGHT_MASK)));
	if (display->keys != UI_DISPLAY_UNKNOWN) {
		bool hard = display->keys == UI_DISPLAY_KEYS_HARD;
		jc_set_Configuration_keyboard(env, config, hard ? CONFIG(KEYBOARD_QWERTY) : CONFIG(KEYBOARD_NOKEYS));
		jc_set_Configuration_keyboardHidden(env, config, CONFIG(KEYBOARDHIDDEN_NO));
		jc_set_Configuration_hardKeyboardHidden(env, config, hard ? CONFIG(HARDKEYBOARDHIDDEN_NO) : CONFIG(HARDKEYBOARDHIDDEN_YES));
	}
}

void atl_display_apply(JNIEnv *env, jobject config, const struct ui_display *display)
{
	if (config) {
		apply(env, config, display);
		return;
	}
	jobject shared = jc_get_Context_sys_config(env);
	apply(env, shared, display);
	(*env)->DeleteLocalRef(env, shared);
}

JNIEXPORT void JNICALL Java_android_content_Context_native_1updateConfig(JNIEnv *env, jclass class, jobject config)
{
	struct ui_display display = {
		.width = UI_DISPLAY_UNKNOWN,
		.height = UI_DISPLAY_UNKNOWN,
		.night = UI_DISPLAY_UNKNOWN,
		.keys = UI_DISPLAY_UNKNOWN,
	};
	ui_display_get(&display);
	atl_display_apply(env, config, &display);
}

JNIEXPORT jboolean JNICALL Java_android_content_Context_nativeStartsExternalServices(JNIEnv *env, jclass class)
{
	return host_starts_external_services();
}

JNIEXPORT void JNICALL Java_android_content_Context_nativeStartExternalService(JNIEnv *env, jclass class, jobject context, jobject intent)
{
	struct atl_app *app = atl_app_of(env, context);
	if (app)
		host_start_external_service(app, (struct atl_ref *)intent);
}
