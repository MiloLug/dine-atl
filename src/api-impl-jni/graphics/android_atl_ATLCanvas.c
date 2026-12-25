/* SPDX-License-Identifier: MIT */
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLCanvas.h"
#include "src/backends/gfx/gsk/canvas.h"

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1drawRenderNode(JNIEnv *env, jobject this, jlong canvas, jlong node)
{
	GtkSnapshot *snapshot = _PTR(canvas);
	struct gsk_painter *painter = gsk_painter_of(snapshot);
	if (painter)
		gsk_painter_draw_node(painter, _PTR(node));
	else
		gtk_snapshot_append_node(snapshot, _PTR(node));
}
