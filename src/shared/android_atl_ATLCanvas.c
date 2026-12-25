/* SPDX-License-Identifier: MIT */
#include <math.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLCanvas.h"
#include "src/slots/gfx.h"

static enum gfx_clip_op clip_op(jboolean difference)
{
	return difference ? GFX_CLIP_DIFFERENCE : GFX_CLIP_INTERSECT;
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1save(JNIEnv *env, jobject this, jlong canvas)
{
	if (canvas)
		gfx_canvas_save(_PTR(canvas));
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1saveLayer(JNIEnv *env, jobject this, jlong canvas, jboolean has_bounds, jfloat left, jfloat top, jfloat right, jfloat bottom, jint alpha, jint blend_mode)
{
	if (canvas)
		gfx_canvas_save_layer(_PTR(canvas), has_bounds ? &(struct gfx_rect){left, top, right, bottom} : NULL, alpha, blend_mode);
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1restore(JNIEnv *env, jobject this, jlong canvas)
{
	if (canvas)
		gfx_canvas_restore(_PTR(canvas));
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1translate(JNIEnv *env, jobject this, jlong canvas, jfloat dx, jfloat dy)
{
	if (canvas)
		gfx_canvas_translate(_PTR(canvas), dx, dy);
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1scale(JNIEnv *env, jobject this, jlong canvas, jfloat sx, jfloat sy)
{
	if (canvas)
		gfx_canvas_scale(_PTR(canvas), sx, sy);
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1rotate(JNIEnv *env, jobject this, jlong canvas, jfloat degrees)
{
	if (canvas)
		gfx_canvas_rotate(_PTR(canvas), degrees);
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1concat(JNIEnv *env, jobject this, jlong canvas, jlong matrix)
{
	if (canvas)
		gfx_canvas_concat(_PTR(canvas), _PTR(matrix));
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1clipRect(JNIEnv *env, jobject this, jlong canvas, jfloat left, jfloat top, jfloat right, jfloat bottom, jboolean difference)
{
	if (canvas)
		gfx_canvas_clip_rect(_PTR(canvas), left, top, right, bottom, clip_op(difference));
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1clipPath(JNIEnv *env, jobject this, jlong canvas, jlong path, jboolean even_odd, jboolean difference)
{
	if (canvas)
		gfx_canvas_clip_path(_PTR(canvas), _PTR(path), even_odd, clip_op(difference));
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1drawRect(JNIEnv *env, jobject this, jlong canvas, jfloat left, jfloat top, jfloat right, jfloat bottom, jlong paint)
{
	if (canvas)
		gfx_canvas_draw_rect(_PTR(canvas), left, top, right, bottom, _PTR(paint));
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1drawRoundRect(JNIEnv *env, jobject this, jlong canvas, jfloat left, jfloat top, jfloat right, jfloat bottom, jfloat rx, jfloat ry, jlong paint)
{
	if (canvas)
		gfx_canvas_draw_round_rect(_PTR(canvas), left, top, right, bottom, rx, ry, _PTR(paint));
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1drawArc(JNIEnv *env, jobject this, jlong canvas, jfloat left, jfloat top, jfloat right, jfloat bottom, jfloat start, jfloat sweep, jboolean use_center, jlong paint)
{
	if (canvas)
		gfx_canvas_draw_arc(_PTR(canvas), left, top, right, bottom, start, sweep, use_center, _PTR(paint));
}

static void draw_line(struct gfx_canvas *canvas, const jfloat ends[4], const struct gfx_paint *paint)
{
	if (!isnan(ends[0]) && !isnan(ends[1]) && !isnan(ends[2]) && !isnan(ends[3]))
		gfx_canvas_draw_line(canvas, ends[0], ends[1], ends[2], ends[3], paint);
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1drawLine(JNIEnv *env, jobject this, jlong canvas, jfloat x0, jfloat y0, jfloat x1, jfloat y1, jlong paint)
{
	if (canvas)
		draw_line(_PTR(canvas), (jfloat[]){x0, y0, x1, y1}, _PTR(paint));
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1drawLines(JNIEnv *env, jobject this, jlong canvas, jfloatArray pts, jint offset, jint count, jlong paint)
{
	if (!canvas)
		return;
	for (jint i = 0; i + 4 <= count; i += 4) {
		jfloat ends[4];
		(*env)->GetFloatArrayRegion(env, pts, offset + i, 4, ends);
		draw_line(_PTR(canvas), ends, _PTR(paint));
	}
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1drawPath(JNIEnv *env, jobject this, jlong canvas, jlong path, jboolean even_odd, jlong paint)
{
	if (canvas)
		gfx_canvas_draw_path(_PTR(canvas), _PTR(path), even_odd, _PTR(paint));
}

static bool has_area(const struct gfx_rect *rect)
{
	float width = rect->right - rect->left, height = rect->bottom - rect->top;
	return isfinite(rect->left) && isfinite(rect->top) && isfinite(width) && isfinite(height) && width > 0 && height > 0;
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1drawBitmap(JNIEnv *env, jobject this, jlong canvas, jlong bitmap, jfloat left, jfloat top, jfloat right, jfloat bottom, jboolean has_src, jint src_left, jint src_top, jint src_right, jint src_bottom, jlong paint)
{
	if (!canvas || !bitmap)
		return;
	struct gfx_rect src = {src_left, src_top, src_right, src_bottom}, dst = {left, top, right, bottom};
	if (has_area(&dst) && (!has_src || has_area(&src)))
		gfx_canvas_draw_bitmap(_PTR(canvas), _PTR(bitmap), has_src ? &src : NULL, &dst, _PTR(paint));
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1drawText(JNIEnv *env, jobject this, jlong canvas, jstring text, jfloat x, jfloat y, jlong paint)
{
	if (!canvas)
		return;
	const jchar *chars = (*env)->GetStringChars(env, text, NULL);
	if (!chars)
		return;
	gfx_canvas_draw_text(_PTR(canvas), chars, (*env)->GetStringLength(env, text), x, y, _PTR(paint));
	(*env)->ReleaseStringChars(env, text, chars);
}

JNIEXPORT void JNICALL Java_android_atl_ATLCanvas_native_1drawDrawable(JNIEnv *env, jobject this, jlong canvas, jlong drawable, jint width, jint height)
{
	if (canvas && drawable && width > 0 && height > 0)
		gfx_canvas_draw_drawable(_PTR(canvas), _PTR(drawable), width, height);
}
