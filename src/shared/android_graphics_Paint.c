/* SPDX-License-Identifier: MIT */
#include <math.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "jni_calls.h"
#include "src/api-impl-jni/generated_headers/android_graphics_Paint.h"

#include "paint.h"
#include "text.h"

#define P(name) JNICALL Java_android_graphics_Paint_##name

struct gfx_color_filter atl_color_filter(JNIEnv *env, jint mode, jint color, jfloatArray matrix)
{
	struct gfx_color_filter filter = {.mode = matrix ? -1 : mode, .color = color, .has_matrix = matrix != NULL};
	if (matrix)
		(*env)->GetFloatArrayRegion(env, matrix, 0, ARRAY_SIZE(filter.m), filter.m);
	return filter;
}

JNIEXPORT jlong P(nativeCreate)(JNIEnv *env, jclass class)
{
	return _INTPTR(gfx_paint_new());
}

JNIEXPORT jlong P(nativeClone)(JNIEnv *env, jclass class, jlong paint)
{
	return _INTPTR(gfx_paint_clone(_PTR(paint)));
}

JNIEXPORT void P(nativeFree)(JNIEnv *env, jclass class, jlong paint)
{
	if (paint)
		gfx_paint_free(_PTR(paint));
}

JNIEXPORT void P(nativeSetShader)(JNIEnv *env, jclass class, jlong paint, jlong shader)
{
	gfx_paint_set_shader(_PTR(paint), _PTR(shader));
}

JNIEXPORT void P(nativeSetColorFilter)(JNIEnv *env, jclass class, jlong paint, jint mode, jint color, jfloatArray matrix)
{
	struct gfx_color_filter filter = atl_color_filter(env, mode, color, matrix);
	gfx_paint_set_color_filter(_PTR(paint), &filter);
}

JNIEXPORT void P(nativeSetBlend)(JNIEnv *env, jclass class, jlong paint, jint mode)
{
	gfx_paint_set_blend(_PTR(paint), mode);
}

JNIEXPORT void P(nativeSetFilterBitmap)(JNIEnv *env, jclass class, jlong paint, jboolean filter)
{
	gfx_paint_set_filter_bitmap(_PTR(paint), filter);
}

JNIEXPORT jint P(nativeGetColor)(JNIEnv *env, jclass class, jlong paint)
{
	return gfx_paint_get_color(_PTR(paint));
}

JNIEXPORT void P(nativeSetColor)(JNIEnv *env, jclass class, jlong paint, jint color)
{
	gfx_paint_set_color(_PTR(paint), color);
}

JNIEXPORT void P(nativeSetAlpha)(JNIEnv *env, jclass class, jlong paint, jint alpha)
{
	gfx_paint_set_alpha(_PTR(paint), alpha);
}

JNIEXPORT jint P(nativeGetStyle)(JNIEnv *env, jclass class, jlong paint)
{
	return gfx_paint_get_style(_PTR(paint));
}

JNIEXPORT void P(nativeSetStyle)(JNIEnv *env, jclass class, jlong paint, jint style)
{
	gfx_paint_set_style(_PTR(paint), style);
}

JNIEXPORT jfloat P(nativeGetStrokeWidth)(JNIEnv *env, jclass class, jlong paint)
{
	return gfx_paint_get_stroke_width(_PTR(paint));
}

JNIEXPORT void P(nativeSetStrokeWidth)(JNIEnv *env, jclass class, jlong paint, jfloat width)
{
	gfx_paint_set_stroke_width(_PTR(paint), width);
}

JNIEXPORT jint P(nativeGetStrokeCap)(JNIEnv *env, jclass class, jlong paint)
{
	return gfx_paint_get_stroke_cap(_PTR(paint));
}

JNIEXPORT void P(nativeSetStrokeCap)(JNIEnv *env, jclass class, jlong paint, jint cap)
{
	gfx_paint_set_stroke_cap(_PTR(paint), cap);
}

JNIEXPORT jint P(nativeGetStrokeJoin)(JNIEnv *env, jclass class, jlong paint)
{
	return gfx_paint_get_stroke_join(_PTR(paint));
}

JNIEXPORT void P(nativeSetStrokeJoin)(JNIEnv *env, jclass class, jlong paint, jint join)
{
	gfx_paint_set_stroke_join(_PTR(paint), join);
}

JNIEXPORT void P(nativeSetTypeface)(JNIEnv *env, jclass class, jlong paint, jint family, jint style)
{
	gfx_paint_set_typeface(_PTR(paint), family, style);
}

JNIEXPORT void P(nativeSetTextAlign)(JNIEnv *env, jclass class, jlong paint, jint align)
{
	gfx_paint_set_text_align(_PTR(paint), align);
}

JNIEXPORT jfloat P(nativeGetTextSize)(JNIEnv *env, jclass class, jlong paint)
{
	return gfx_paint_get_text_size(_PTR(paint));
}

JNIEXPORT void P(nativeSetTextSize)(JNIEnv *env, jclass class, jlong paint, jfloat size)
{
	gfx_paint_set_text_size(_PTR(paint), size);
}

JNIEXPORT jfloat P(nativeGetFontMetrics)(JNIEnv *env, jclass class, jlong paint, jobject metrics)
{
	struct gfx_font_metrics m;
	gfx_text_font_metrics(_PTR(paint), &m);
	if (metrics) {
		jc_set_Paint_FontMetrics_top(env, metrics, m.top);
		jc_set_Paint_FontMetrics_ascent(env, metrics, m.ascent);
		jc_set_Paint_FontMetrics_descent(env, metrics, m.descent);
		jc_set_Paint_FontMetrics_bottom(env, metrics, m.bottom);
		jc_set_Paint_FontMetrics_leading(env, metrics, m.leading);
	}
	return m.descent - m.ascent + m.leading;
}

JNIEXPORT jint P(nativeGetFontMetricsInt)(JNIEnv *env, jclass class, jlong paint, jobject metrics)
{
	struct atl_font_metrics_int m;
	atl_font_metrics_int(_PTR(paint), &m);
	if (metrics) {
		jc_set_Paint_FontMetricsInt_top(env, metrics, m.top);
		jc_set_Paint_FontMetricsInt_ascent(env, metrics, m.ascent);
		jc_set_Paint_FontMetricsInt_descent(env, metrics, m.descent);
		jc_set_Paint_FontMetricsInt_bottom(env, metrics, m.bottom);
		jc_set_Paint_FontMetricsInt_leading(env, metrics, m.leading);
	}
	return m.descent - m.ascent + m.leading;
}

/* The range's units, malloc'd; NULL with an exception pending when it isn't in the array. */
static uint16_t *text_units(JNIEnv *env, jcharArray array, jint start, jint count)
{
	uint16_t *text = malloc((count > 0 ? count : 1) * sizeof(*text));
	(*env)->GetCharArrayRegion(env, array, start, count, text);
	if ((*env)->ExceptionCheck(env)) {
		free(text);
		return NULL;
	}
	return text;
}

JNIEXPORT jfloat P(nativeMeasureText)(JNIEnv *env, jclass class, jlong paint, jcharArray array, jint start, jint count)
{
	uint16_t *text = text_units(env, array, start, count);
	if (!text)
		return 0;
	float width = gfx_text_measure(_PTR(paint), text, count);
	free(text);
	return width;
}

// draws nothing, so what has its caret is the next character's width: separators, joiners, marks of direction
static bool has_no_width(uint16_t c)
{
	return c == '\n' || c == '\r' || (c >= 0x200B && c <= 0x200F) || (c >= 0x2028 && c <= 0x202E) || (c >= 0x2060 && c <= 0x2069) || c == 0xFEFF;
}

/* Each cluster's width at its first unit and 0 at the others, malloc'd; NULL with an exception
 * pending. A caret is its unit's leading edge, the right one in right-to-left text; where both
 * directions meet, the carets don't tell the far edge and each cluster is measured by itself. */
static float *cluster_widths(JNIEnv *env, jlong paint, jcharArray array, jint start, jint count)
{
	uint16_t *text = text_units(env, array, start, count);
	if (!text)
		return NULL;
	float *x = malloc((count + 1) * sizeof(*x));
	gfx_text_carets(_PTR(paint), text, count, x);
	bool rises = count == 0 || x[0] == 0, falls = count > 0 && x[0] == x[count];
	for (jint i = 1; i < count; i++) {
		rises = rises && x[i] >= x[i - 1];
		falls = falls && x[i] <= x[i - 1];
	}
	jint last = count; // the last character with a width: left to right, its caret is before the end
	while (last > 0 && has_no_width(text[last - 1]))
		last--;
	if (rises && last > 0 && x[last - 1] >= x[count] && x[count] > 0)
		rises = false;
	if (falls)
		x[count] = 0;
	for (jint i = 0; i < count;) {
		jint next = i + 1;
		while (next < count && x[next] == x[i]) // the units inside a cluster have its start
			next++;
		float width = rises || falls ? fabsf(x[next] - x[i]) : gfx_text_measure(_PTR(paint), text + i, next - i);
		while (i + 1 < next && has_no_width(text[i]))
			x[i++] = 0;
		x[i] = width;
		for (i++; i < next; i++)
			x[i] = 0;
	}
	free(text);
	return x;
}

JNIEXPORT void P(nativeGetTextWidths)(JNIEnv *env, jclass class, jlong paint, jcharArray array, jint start, jint count, jfloatArray widths_array)
{
	float *widths = cluster_widths(env, paint, array, start, count);
	if (widths)
		(*env)->SetFloatArrayRegion(env, widths_array, 0, count, widths);
	free(widths);
}

JNIEXPORT jint P(nativeBreakText)(JNIEnv *env, jclass class, jlong paint, jcharArray array, jint start, jint count, jboolean forwards, jfloat max_width, jfloatArray measured_width)
{
	float *widths = cluster_widths(env, paint, array, start, count);
	if (!widths)
		return 0;
	float width = 0;
	jint fitting = 0;
	if (forwards) {
		while (fitting < count && width + widths[fitting] <= max_width)
			width += widths[fitting++];
	} else {
		for (jint n = 1; n <= count && width + widths[count - n] <= max_width; n++) {
			width += widths[count - n];
			if (widths[count - n] > 0 || n == count) // else the unit may be inside a cluster that doesn't fit
				fitting = n;
		}
	}
	free(widths);
	if (measured_width && (*env)->GetArrayLength(env, measured_width) > 0)
		(*env)->SetFloatArrayRegion(env, measured_width, 0, 1, &width);
	return fitting;
}

JNIEXPORT void P(nativeGetTextBounds)(JNIEnv *env, jclass class, jlong paint, jcharArray array, jint start, jint count, jobject bounds)
{
	struct gfx_rect ink = {0};
	uint16_t *text = text_units(env, array, start, count);
	if (!text)
		return;
	gfx_text_bounds(_PTR(paint), text, count, &ink);
	free(text);
	jc_set_Rect_left(env, bounds, floorf(ink.left));
	jc_set_Rect_top(env, bounds, floorf(ink.top));
	jc_set_Rect_right(env, bounds, ceilf(ink.right));
	jc_set_Rect_bottom(env, bounds, ceilf(ink.bottom));
}
