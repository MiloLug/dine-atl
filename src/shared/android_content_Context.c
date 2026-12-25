#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_content_Context.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"
#include "src/slots/host.h"
#include "src/slots/ui.h"

#include "app.h"
#include "display.h"
#include "upcall.h"

void atl_display_apply(JNIEnv *env, jobject config, const struct ui_display *display)
{
	if (!config)
		config = jc_get_Context_sys_config(env);

	if (display->width != UI_DISPLAY_UNKNOWN && display->height != UI_DISPLAY_UNKNOWN) {
		int density_dpi = atl_screen_get()->density_dpi;
		int width_dp = display->width * 160 / density_dpi;
		int height_dp = display->height * 160 / density_dpi;
		jc_set_Configuration_screenWidthDp(env, config, width_dp);
		jc_set_Configuration_screenHeightDp(env, config, height_dp);
		// the locale's direction is kept there too
		int direction = jc_get_Configuration_screenLayout(env, config) & /*SCREENLAYOUT_LAYOUTDIR_MASK*/ 0xc0;
		int size = width_dp >= 800 && height_dp >= 800 ? /*SCREENLAYOUT_SIZE_LARGE*/ 0x03 : /*SCREENLAYOUT_SIZE_NORMAL*/ 0x02;
		jc_set_Configuration_screenLayout(env, config, direction | size);
	}
	// a partial update leaves night UNKNOWN: keep the night bits there
	int ui_mode = jc_get_Configuration_uiMode(env, config);
	if (display->night != UI_DISPLAY_UNKNOWN)
		ui_mode = (ui_mode & ~/*UI_MODE_NIGHT_MASK*/ 0x30) | display->night;
	jc_set_Configuration_uiMode(env, config, (ui_mode & ~/*UI_MODE_TYPE_MASK*/ 0x0f) | /*UI_MODE_TYPE_NORMAL*/ 0x01);
	// keyboardHidden: whether any keyboard, the soft one included, is available
	if (display->keys != UI_DISPLAY_UNKNOWN) {
		bool hard = display->keys == UI_DISPLAY_KEYS_HARD;
		jc_set_Configuration_keyboard(env, config, hard ? /*KEYBOARD_QWERTY*/ 2 : /*KEYBOARD_NOKEYS*/ 1);
		jc_set_Configuration_keyboardHidden(env, config, /*KEYBOARDHIDDEN_NO*/ 1);
		jc_set_Configuration_hardKeyboardHidden(env, config, hard ? /*HARDKEYBOARDHIDDEN_NO*/ 1 : /*HARDKEYBOARDHIDDEN_YES*/ 2);
	}
}

JNIEXPORT void JNICALL Java_android_content_Context_native_1updateConfig(JNIEnv *env, jclass this, jobject config)
{
	struct ui_display display = {.width = UI_DISPLAY_UNKNOWN, .height = UI_DISPLAY_UNKNOWN, .night = UI_DISPLAY_UNKNOWN, .keys = UI_DISPLAY_UNKNOWN};
	ui_display_get(&display);
	atl_display_apply(env, config, &display);
}

JNIEXPORT jboolean JNICALL Java_android_content_Context_nativeStartsExternalServices(JNIEnv *env, jclass this)
{
	return host_starts_external_services();
}

JNIEXPORT void JNICALL Java_android_content_Context_nativeStartExternalService(JNIEnv *env, jclass this, jobject context, jobject intent)
{
	host_start_external_service(atl_app_of(env, context), (struct atl_ref *)intent);
}
