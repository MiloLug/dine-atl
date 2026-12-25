// SPDX-License-Identifier: MIT
#include <dlfcn.h>
#include <stdbool.h>
#include <stddef.h>

#include "native_activity.h"

#define PIXEL_FORMAT_RGBA_8888 1

int __android_log_print(int priority, const char *tag, const char *format, ...);
int32_t ANativeWindow_getWidth(ANativeWindow *window);
int32_t ANativeWindow_getHeight(ANativeWindow *window);

#define LOG(format, ...) __android_log_print(4, "nativeapp", "nativeapp: " format __VA_OPT__(,) __VA_ARGS__)

static int windows;

static void read_assets(AAssetManager *manager)
{
	AAsset *asset = AAssetManager_open(manager, "hello.txt", AASSET_MODE_STREAMING);
	char text[32] = {0};
	int total = AAsset_getLength(asset);
	int read = AAsset_read(asset, text, 8);
	LOG("asset %d read %d \"%s\" left %d", total, read, text, (int)AAsset_getRemainingLength(asset));
	AAsset_seek(asset, 3, SEEK_SET);
	read = AAsset_read(asset, text, sizeof(text) - 1);
	text[read] = 0;
	LOG("asset from 3 \"%s\" then %d", text, AAsset_read(asset, text, 1));
	AAsset_close(asset);

	asset = AAssetManager_open(manager, "sub/nested.txt", AASSET_MODE_BUFFER);
	LOG("asset buffer %.6s", (const char *)AAsset_getBuffer(asset));
	AAsset_close(asset);
	LOG("asset missing %d", AAssetManager_open(manager, "none.txt", AASSET_MODE_UNKNOWN) != NULL);

	AAssetDir *dir = AAssetManager_openDir(manager, "sub");
	for (const char *name; (name = AAssetDir_getNextFileName(dir));)
		LOG("asset dir %s", name);
	AAssetDir_close(dir);
}

static void on_start(ANativeActivity *activity) { LOG("start"); }
static void on_resume(ANativeActivity *activity) { LOG("resume"); }
static void on_pause(ANativeActivity *activity) { LOG("pause"); }
static void on_stop(ANativeActivity *activity) { LOG("stop"); }
static void on_destroy(ANativeActivity *activity) { LOG("destroy"); }

static void on_window_created(ANativeActivity *activity, ANativeWindow *window)
{
	windows++;
	LOG("window %d created sized %d", windows, ANativeWindow_getWidth(window) > 0 && ANativeWindow_getHeight(window) > 0);
}

static void on_window_redraw(ANativeActivity *activity, ANativeWindow *window)
{
	LOG("window %d redraw", windows);
	if (windows == 1)
		ANativeActivity_setWindowFormat(activity, PIXEL_FORMAT_RGBA_8888);
	else {
		void (*finish)(ANativeActivity *) = dlsym(dlopen("libandroid.so", RTLD_NOW), "ANativeActivity_finish");
		LOG("finish in libandroid %d", finish != NULL);
		(finish ?: ANativeActivity_finish)(activity);
	}
}

static void on_window_destroyed(ANativeActivity *activity, ANativeWindow *window) { LOG("window %d destroyed", windows); }
static void on_queue_created(ANativeActivity *activity, AInputQueue *queue) { LOG("queue created events %d", AInputQueue_hasEvents(queue)); }
static void on_queue_destroyed(ANativeActivity *activity, AInputQueue *queue) { LOG("queue destroyed"); }

__attribute__((visibility("default"))) void ANativeActivity_onCreate(ANativeActivity *activity, void *saved_state, size_t saved_state_size)
{
	LOG("create sdk %d saved %d files %d", activity->sdkVersion, saved_state != NULL, activity->internalDataPath[0] == '/');
	activity->callbacks->onStart = on_start;
	activity->callbacks->onResume = on_resume;
	activity->callbacks->onPause = on_pause;
	activity->callbacks->onStop = on_stop;
	activity->callbacks->onDestroy = on_destroy;
	activity->callbacks->onNativeWindowCreated = on_window_created;
	activity->callbacks->onNativeWindowRedrawNeeded = on_window_redraw;
	activity->callbacks->onNativeWindowDestroyed = on_window_destroyed;
	activity->callbacks->onInputQueueCreated = on_queue_created;
	activity->callbacks->onInputQueueDestroyed = on_queue_destroyed;
	read_assets(activity->assetManager);
}
