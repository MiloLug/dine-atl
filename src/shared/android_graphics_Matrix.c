/* SPDX-License-Identifier: MIT */
#include <math.h>
#include <stdlib.h>
#include <string.h>

#include <graphene.h>

#include "src/api-impl-jni/defines.h"
#include "jni_calls.h"
#include "src/api-impl-jni/generated_headers/android_graphics_Matrix.h"

#include "matrix.h"

#define M(name) JNICALL Java_android_graphics_Matrix_##name

// Matrix.getValues' order
enum { SCALE_X, SKEW_X, TRANS_X, SKEW_Y, SCALE_Y, TRANS_Y, PERSP_0, PERSP_1, PERSP_2, N_VALUES };

// graphene's row and column of each
static const struct { unsigned row, column; } cells[N_VALUES] = {{0, 0}, {1, 0}, {3, 0}, {0, 1}, {1, 1}, {3, 1}, {0, 3}, {1, 3}, {3, 3}};

static void load(const graphene_matrix_t *matrix, float v[N_VALUES])
{
	for (int i = 0; i < N_VALUES; i++)
		v[i] = graphene_matrix_get_value(matrix, cells[i].row, cells[i].column) + 0.f; // -0 reads as 0
}

static void store(graphene_matrix_t *matrix, const float v[N_VALUES])
{
	float f[16] = {[10] = 1};
	for (int i = 0; i < N_VALUES; i++)
		f[cells[i].row * 4 + cells[i].column] = v[i];
	graphene_matrix_init_from_float(matrix, f);
}

static bool has_perspective(const float v[N_VALUES])
{
	return v[PERSP_0] != 0 || v[PERSP_1] != 0 || v[PERSP_2] != 1;
}

// first applies before second; r may be either
static void concat(graphene_matrix_t *r, const graphene_matrix_t *first, const graphene_matrix_t *second)
{
	graphene_matrix_t product;
	graphene_matrix_multiply(first, second, &product);
	float v[N_VALUES];
	load(&product, v);
	// as SkMatrix: a bottom row of 0, 0, w is an affine matrix times w
	if (v[PERSP_0] == 0 && v[PERSP_1] == 0 && v[PERSP_2] != 0 && v[PERSP_2] != 1) {
		for (int i = 0; i < PERSP_0; i++)
			v[i] /= v[PERSP_2];
		v[PERSP_2] = 1;
		store(&product, v);
	}
	*r = product;
}

static void init_translate(graphene_matrix_t *matrix, float dx, float dy)
{
	store(matrix, (float[]){1, 0, dx, 0, 1, dy, 0, 0, 1});
}

// a pivot of 0 leaves the translation 0 for an infinite scale or skew too
static void init_scale(graphene_matrix_t *matrix, float sx, float sy, float px, float py)
{
	store(matrix, (float[]){sx, 0, px == 0 ? 0 : px - sx * px, 0, sy, py == 0 ? 0 : py - sy * py, 0, 0, 1});
}

static void init_skew(graphene_matrix_t *matrix, float kx, float ky, float px, float py)
{
	store(matrix, (float[]){1, kx, py == 0 ? 0 : -kx * py, ky, 1, px == 0 ? 0 : -ky * px, 0, 0, 1});
}

JNIEXPORT jlong M(nCreate)(JNIEnv *env, jclass class, jlong src)
{
	graphene_matrix_t *matrix = graphene_matrix_alloc();
	if (src)
		*matrix = *(const graphene_matrix_t *)_PTR(src);
	else
		graphene_matrix_init_identity(matrix);
	return _INTPTR(matrix);
}

JNIEXPORT void M(nDestroy)(JNIEnv *env, jclass class, jlong matrix)
{
	if (matrix)
		graphene_matrix_free(_PTR(matrix));
}

JNIEXPORT void M(nReset)(JNIEnv *env, jclass class, jlong matrix)
{
	graphene_matrix_init_identity(_PTR(matrix));
}

JNIEXPORT void M(nSet)(JNIEnv *env, jclass class, jlong matrix, jlong src)
{
	graphene_matrix_t copy = *(const graphene_matrix_t *)_PTR(src);
	*(graphene_matrix_t *)_PTR(matrix) = copy;
}

JNIEXPORT void M(nGetValues)(JNIEnv *env, jclass class, jlong matrix, jfloatArray values)
{
	float v[N_VALUES];
	load(_PTR(matrix), v);
	(*env)->SetFloatArrayRegion(env, values, 0, N_VALUES, v);
}

JNIEXPORT void M(nSetValues)(JNIEnv *env, jclass class, jlong matrix, jfloatArray values)
{
	float v[N_VALUES];
	(*env)->GetFloatArrayRegion(env, values, 0, N_VALUES, v);
	store(_PTR(matrix), v);
}

// NaN equals nothing, itself included, as SkMatrix's
JNIEXPORT jboolean M(nEquals)(JNIEnv *env, jclass class, jlong a, jlong b)
{
	float va[N_VALUES], vb[N_VALUES];
	load(_PTR(a), va);
	load(_PTR(b), vb);
	for (int i = 0; i < N_VALUES; i++)
		if (va[i] != vb[i])
			return false;
	return true;
}

JNIEXPORT jboolean M(nIsIdentity)(JNIEnv *env, jclass class, jlong matrix)
{
	static const float identity[N_VALUES] = {1, 0, 0, 0, 1, 0, 0, 0, 1};
	float v[N_VALUES];
	load(_PTR(matrix), v);
	for (int i = 0; i < N_VALUES; i++)
		if (v[i] != identity[i])
			return false;
	return true;
}

JNIEXPORT jboolean M(nIsAffine)(JNIEnv *env, jclass class, jlong matrix)
{
	float v[N_VALUES];
	load(_PTR(matrix), v);
	return !has_perspective(v);
}

static bool rect_stays_rect(const float v[N_VALUES])
{
	if (has_perspective(v))
		return false;
	bool upright = v[SCALE_X] != 0 && v[SCALE_Y] != 0 && v[SKEW_X] == 0 && v[SKEW_Y] == 0;
	bool turned = v[SCALE_X] == 0 && v[SCALE_Y] == 0 && v[SKEW_X] != 0 && v[SKEW_Y] != 0;
	return upright || turned;
}

JNIEXPORT jboolean M(nRectStaysRect)(JNIEnv *env, jclass class, jlong matrix)
{
	float v[N_VALUES];
	load(_PTR(matrix), v);
	return rect_stays_rect(v);
}

JNIEXPORT void M(nSetTranslate)(JNIEnv *env, jclass class, jlong matrix, jfloat dx, jfloat dy)
{
	init_translate(_PTR(matrix), dx, dy);
}

JNIEXPORT void M(nSetScale)(JNIEnv *env, jclass class, jlong matrix, jfloat sx, jfloat sy, jfloat px, jfloat py)
{
	init_scale(_PTR(matrix), sx, sy, px, py);
}

JNIEXPORT void M(nSetRotate)(JNIEnv *env, jclass class, jlong matrix, jfloat degrees, jfloat px, jfloat py)
{
	matrix_init_rotate(_PTR(matrix), degrees, px, py);
}

JNIEXPORT void M(nSetSinCos)(JNIEnv *env, jclass class, jlong matrix, jfloat sin_v, jfloat cos_v, jfloat px, jfloat py)
{
	store(_PTR(matrix), (float[]){cos_v, -sin_v, sin_v * py + (1 - cos_v) * px, sin_v, cos_v, -sin_v * px + (1 - cos_v) * py, 0, 0, 1});
}

JNIEXPORT void M(nSetSkew)(JNIEnv *env, jclass class, jlong matrix, jfloat kx, jfloat ky, jfloat px, jfloat py)
{
	init_skew(_PTR(matrix), kx, ky, px, py);
}

JNIEXPORT void M(nSetConcat)(JNIEnv *env, jclass class, jlong matrix, jlong a, jlong b)
{
	concat(_PTR(matrix), _PTR(b), _PTR(a));
}

JNIEXPORT void M(nPreTranslate)(JNIEnv *env, jclass class, jlong matrix, jfloat dx, jfloat dy)
{
	graphene_matrix_t op;
	init_translate(&op, dx, dy);
	concat(_PTR(matrix), &op, _PTR(matrix));
}

JNIEXPORT void M(nPreScale)(JNIEnv *env, jclass class, jlong matrix, jfloat sx, jfloat sy, jfloat px, jfloat py)
{
	graphene_matrix_t op;
	init_scale(&op, sx, sy, px, py);
	concat(_PTR(matrix), &op, _PTR(matrix));
}

JNIEXPORT void M(nPreRotate)(JNIEnv *env, jclass class, jlong matrix, jfloat degrees, jfloat px, jfloat py)
{
	graphene_matrix_t op;
	matrix_init_rotate(&op, degrees, px, py);
	concat(_PTR(matrix), &op, _PTR(matrix));
}

JNIEXPORT void M(nPreSkew)(JNIEnv *env, jclass class, jlong matrix, jfloat kx, jfloat ky, jfloat px, jfloat py)
{
	graphene_matrix_t op;
	init_skew(&op, kx, ky, px, py);
	concat(_PTR(matrix), &op, _PTR(matrix));
}

JNIEXPORT void M(nPostTranslate)(JNIEnv *env, jclass class, jlong matrix, jfloat dx, jfloat dy)
{
	graphene_matrix_t op;
	init_translate(&op, dx, dy);
	concat(_PTR(matrix), _PTR(matrix), &op);
}

JNIEXPORT void M(nPostScale)(JNIEnv *env, jclass class, jlong matrix, jfloat sx, jfloat sy, jfloat px, jfloat py)
{
	graphene_matrix_t op;
	init_scale(&op, sx, sy, px, py);
	concat(_PTR(matrix), _PTR(matrix), &op);
}

JNIEXPORT void M(nPostRotate)(JNIEnv *env, jclass class, jlong matrix, jfloat degrees, jfloat px, jfloat py)
{
	graphene_matrix_t op;
	matrix_init_rotate(&op, degrees, px, py);
	concat(_PTR(matrix), _PTR(matrix), &op);
}

JNIEXPORT void M(nPostSkew)(JNIEnv *env, jclass class, jlong matrix, jfloat kx, jfloat ky, jfloat px, jfloat py)
{
	graphene_matrix_t op;
	init_skew(&op, kx, ky, px, py);
	concat(_PTR(matrix), _PTR(matrix), &op);
}

JNIEXPORT jboolean M(nSetRectToRect)(JNIEnv *env, jclass class, jlong matrix, jfloat src_left, jfloat src_top, jfloat src_right, jfloat src_bottom,
                                     jfloat dst_left, jfloat dst_top, jfloat dst_right, jfloat dst_bottom, jint fit)
{
	enum { FILL, START, CENTER, END }; // Matrix.ScaleToFit
	float src_width = src_right - src_left, src_height = src_bottom - src_top;
	float dst_width = dst_right - dst_left, dst_height = dst_bottom - dst_top;
	if (!(src_width > 0 && src_height > 0)) {
		graphene_matrix_init_identity(_PTR(matrix));
		return false;
	}
	if (!(dst_width > 0 && dst_height > 0)) {
		store(_PTR(matrix), (float[N_VALUES]){[PERSP_2] = 1});
		return true;
	}
	float sx = dst_width / src_width, sy = dst_height / src_height;
	if (fit != FILL)
		sx = sy = fminf(sx, sy);
	float share = fit == CENTER ? 0.5f : fit == END ? 1 : 0;
	float dx = dst_left - src_left * sx + (dst_width - src_width * sx) * share;
	float dy = dst_top - src_top * sy + (dst_height - src_height * sy) * share;
	store(_PTR(matrix), (float[]){sx, 0, dx, 0, sy, dy, 0, 0, 1});
	return true;
}

static bool invert(const float v[N_VALUES], float inverse[N_VALUES])
{
	double sx = v[SCALE_X], kx = v[SKEW_X], tx = v[TRANS_X], ky = v[SKEW_Y], sy = v[SCALE_Y], ty = v[TRANS_Y];
	double p0 = v[PERSP_0], p1 = v[PERSP_1], p2 = v[PERSP_2];
	double c0 = sy * p2 - ty * p1, c1 = ty * p0 - ky * p2, c2 = ky * p1 - sy * p0;
	double det = sx * c0 + kx * c1 + tx * c2;
	bool only_scales = kx == 0 && ky == 0 && !has_perspective(v);
	// SkMatrix's limit for a determinant that counts as 0; a scale has none
	if (det == 0 || !isfinite(det) || (!only_scales && fabs(det) <= 1. / (4096. * 4096 * 4096)))
		return false;
	double cofactors[N_VALUES] = {
		c0, tx * p1 - kx * p2, kx * ty - tx * sy,
		c1, sx * p2 - tx * p0, tx * ky - sx * ty,
		c2, kx * p0 - sx * p1, sx * sy - kx * ky,
	};
	for (int i = 0; i < N_VALUES; i++) {
		inverse[i] = cofactors[i] / det;
		if (!isfinite(inverse[i]))
			return false;
	}
	return true;
}

JNIEXPORT jboolean M(nInvert)(JNIEnv *env, jclass class, jlong matrix, jlong inverse)
{
	float v[N_VALUES], r[N_VALUES];
	load(_PTR(matrix), v);
	if (!invert(v, r))
		return false;
	store(_PTR(inverse), r);
	return true;
}

// The matrix that takes (0, 0), (1, 0), (0, 1) and, of four points, (1, 1) to the polygon's; false: none does.
static bool unit_to_poly(const float p[8], int count, float v[N_VALUES])
{
	double x0 = p[0], y0 = p[1], x1 = p[2], y1 = p[3];
	double x3 = x0 - (y1 - y0), y3 = y0 + (x1 - x0); // two points: a turn and a scale
	double g = 0, h = 0;
	if (count == 3) {
		x3 = p[4], y3 = p[5];
	} else if (count == 4) {
		double x2 = p[4], y2 = p[5];
		x3 = p[6], y3 = p[7];
		double ax = x1 - x2, ay = y1 - y2, bx = x3 - x2, by = y3 - y2;
		double cx = x0 - x1 + x2 - x3, cy = y0 - y1 + y2 - y3;
		double det = ax * by - bx * ay;
		if (det == 0)
			return false;
		g = (cx * by - bx * cy) / det;
		h = (ax * cy - cx * ay) / det;
	}
	v[SCALE_X] = x1 - x0 + g * x1, v[SKEW_X] = x3 - x0 + h * x3, v[TRANS_X] = x0;
	v[SKEW_Y] = y1 - y0 + g * y1, v[SCALE_Y] = y3 - y0 + h * y3, v[TRANS_Y] = y0;
	v[PERSP_0] = g, v[PERSP_1] = h, v[PERSP_2] = 1;
	return true;
}

JNIEXPORT jboolean M(nSetPolyToPoly)(JNIEnv *env, jclass class, jlong matrix, jfloatArray src_array, jint src_index, jfloatArray dst_array, jint dst_index, jint count)
{
	float src[8], dst[8];
	(*env)->GetFloatArrayRegion(env, src_array, src_index, count * 2, src);
	(*env)->GetFloatArrayRegion(env, dst_array, dst_index, count * 2, dst);
	if (count == 0) {
		graphene_matrix_init_identity(_PTR(matrix));
		return true;
	}
	if (count == 1) {
		init_translate(_PTR(matrix), dst[0] - src[0], dst[1] - src[1]);
		return true;
	}
	float from_unit[N_VALUES], to_unit[N_VALUES], to_dst[N_VALUES];
	if (!unit_to_poly(src, count, from_unit) || !invert(from_unit, to_unit) || !unit_to_poly(dst, count, to_dst))
		return false;
	graphene_matrix_t first, second;
	store(&first, to_unit);
	store(&second, to_dst);
	concat(_PTR(matrix), &first, &second);
	return true;
}

static void map_point(const float v[N_VALUES], float x, float y, float out[2])
{
	float rx = v[SCALE_X] * x + v[SKEW_X] * y + v[TRANS_X];
	float ry = v[SKEW_Y] * x + v[SCALE_Y] * y + v[TRANS_Y];
	if (has_perspective(v)) {
		float w = v[PERSP_0] * x + v[PERSP_1] * y + v[PERSP_2];
		w = w != 0 ? 1 / w : 0; // Skia's answer for a point at infinity
		rx *= w;
		ry *= w;
	}
	out[0] = rx;
	out[1] = ry;
}

static void map_vector(const float v[N_VALUES], float x, float y, float out[2])
{
	if (has_perspective(v)) {
		float origin[2];
		map_point(v, 0, 0, origin);
		map_point(v, x, y, out);
		out[0] -= origin[0];
		out[1] -= origin[1];
	} else {
		out[0] = v[SCALE_X] * x + v[SKEW_X] * y;
		out[1] = v[SKEW_Y] * x + v[SCALE_Y] * y;
	}
}

JNIEXPORT void M(nMapPoints)(JNIEnv *env, jclass class, jlong matrix, jfloatArray dst, jint dst_index, jfloatArray src, jint src_index, jint count, jboolean is_points)
{
	float v[N_VALUES], few[64];
	load(_PTR(matrix), v);
	float *points = count * 2 <= (jint)ARRAY_SIZE(few) ? few : malloc(count * 2 * sizeof(*points));
	(*env)->GetFloatArrayRegion(env, src, src_index, count * 2, points);
	for (jint i = 0; i < count; i++) {
		float *p = &points[i * 2];
		(is_points ? map_point : map_vector)(v, p[0], p[1], p);
	}
	(*env)->SetFloatArrayRegion(env, dst, dst_index, count * 2, points);
	if (points != few)
		free(points);
}

JNIEXPORT jboolean M(nMapRect)(JNIEnv *env, jclass class, jlong matrix, jfloat left, jfloat top, jfloat right, jfloat bottom, jobject dst)
{
	float v[N_VALUES];
	load(_PTR(matrix), v);
	float corners[4][2];
	if (v[SKEW_X] == 0 && v[SKEW_Y] == 0 && !has_perspective(v)) {
		// no 0 * infinity from the skews
		corners[0][0] = corners[1][0] = left * v[SCALE_X] + v[TRANS_X];
		corners[2][0] = corners[3][0] = right * v[SCALE_X] + v[TRANS_X];
		corners[0][1] = corners[1][1] = top * v[SCALE_Y] + v[TRANS_Y];
		corners[2][1] = corners[3][1] = bottom * v[SCALE_Y] + v[TRANS_Y];
	} else {
		map_point(v, left, top, corners[0]);
		map_point(v, right, top, corners[1]);
		map_point(v, right, bottom, corners[2]);
		map_point(v, left, bottom, corners[3]);
		for (int i = 0; i < 4; i++)
			if (!isfinite(corners[i][0]) || !isfinite(corners[i][1]))
				memset(corners, 0, sizeof(corners)); // SkRect::setBounds
	}
	float r[4] = {corners[0][0], corners[0][1], corners[0][0], corners[0][1]};
	for (int i = 1; i < 4; i++) {
		r[0] = fminf(r[0], corners[i][0]);
		r[1] = fminf(r[1], corners[i][1]);
		r[2] = fmaxf(r[2], corners[i][0]);
		r[3] = fmaxf(r[3], corners[i][1]);
	}
	jc_set_RectF_left(env, dst, r[0]);
	jc_set_RectF_top(env, dst, r[1]);
	jc_set_RectF_right(env, dst, r[2]);
	jc_set_RectF_bottom(env, dst, r[3]);
	return rect_stays_rect(v);
}

JNIEXPORT jfloat M(nMapRadius)(JNIEnv *env, jclass class, jlong matrix, jfloat radius)
{
	float v[N_VALUES], x[2], y[2];
	load(_PTR(matrix), v);
	map_vector(v, radius, 0, x);
	map_vector(v, 0, radius, y);
	return sqrtf(hypotf(x[0], x[1]) * hypotf(y[0], y[1]));
}
