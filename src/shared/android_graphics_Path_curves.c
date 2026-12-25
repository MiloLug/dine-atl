/* Portions Copyright (C) 2006 The Android Open Source Project, from core/jni/android/graphics/Path.cpp
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
#include <math.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_graphics_Path.h"

#include "path.h"

struct point {
	float x, y;
};

struct polyline {
	float *values; // Path.approximate's: length so far, x, y
	size_t n, size;
};

static struct point last_point(const struct polyline *line)
{
	const float *last = &line->values[(line->n - 1) * 3];
	return (struct point){last[1], last[2]};
}

static float last_length(const struct polyline *line)
{
	return line->n ? line->values[(line->n - 1) * 3] : 0;
}

static void append(struct polyline *line, float length, struct point p)
{
	if (line->n == line->size) {
		line->size = line->size ? line->size * 2 : 32;
		line->values = realloc(line->values, line->size * 3 * sizeof(*line->values));
	}
	float *v = &line->values[line->n++ * 3];
	v[0] = length, v[1] = p.x, v[2] = p.y;
}

/* Copyright (C) 2006 The Android Open Source Project */
static void add_line(struct polyline *line, struct point to)
{
	if (!line->n)
		append(line, 0, (struct point){0, 0});
	struct point from = last_point(line);
	if (from.x == to.x && from.y == to.y)
		return;
	append(line, last_length(line) + hypotf(to.x - from.x, to.y - from.y), to);
}

/* Copyright (C) 2006 The Android Open Source Project */
static struct point curve_at(const struct point *p, int degree, float t)
{
	float u = 1 - t;
	if (degree == 2) {
		return (struct point){
			u * ((u * p[0].x) + (t * p[1].x)) + t * ((u * p[1].x) + (t * p[2].x)),
			u * ((u * p[0].y) + (t * p[1].y)) + t * ((u * p[1].y) + (t * p[2].y)),
		};
	}
	float a = u * u * u, b = 3 * u * u * t, c = 3 * u * t * t, d = t * t * t;
	return (struct point){a * p[0].x + b * p[1].x + c * p[2].x + d * p[3].x, a * p[0].y + b * p[1].y + c * p[2].y + d * p[3].y};
}

struct curve {
	const struct point *points;
	int degree;
	float error_squared;
	bool double_check; // a cubic's inflection can put the middle on the chord
};

/* Copyright (C) 2006 The Android Open Source Project */
static bool must_split(const struct curve *curve, float t0, struct point p0, float t1, struct point p1, float *mid_t, struct point *mid)
{
	*mid_t = (t0 + t1) / 2;
	*mid = curve_at(curve->points, curve->degree, *mid_t);
	float x_error = mid->x - (p0.x + p1.x) / 2, y_error = mid->y - (p0.y + p1.y) / 2;
	return x_error * x_error + y_error * y_error > curve->error_squared && *mid_t > t0 && *mid_t < t1;
}

static void add_span(struct polyline *line, struct curve *curve, float t0, struct point p0, float t1, struct point p1)
{
	float mid_t, quarter_t;
	struct point mid, quarter;
	bool split = must_split(curve, t0, p0, t1, p1, &mid_t, &mid);
	if (!split && curve->double_check) {
		split = must_split(curve, t0, p0, mid_t, mid, &quarter_t, &quarter);
		if (split)
			curve->double_check = false;
	}
	if (split) {
		add_span(line, curve, t0, p0, mid_t, mid);
		add_span(line, curve, mid_t, mid, t1, p1);
	} else {
		add_line(line, p1);
	}
}

static void add_curve(struct polyline *line, const struct point *points, int degree, float error)
{
	struct curve curve = {points, degree, error * error, degree == 3};
	add_line(line, points[0]);
	add_span(line, &curve, 0, points[0], 1, points[degree]);
}

/* Fractions of the length, x and y of each point of the path flattened to within error. */
JNIEXPORT jfloatArray JNICALL Java_android_graphics_Path_native_1approximate(JNIEnv *env, jclass class, jlong path_ptr, jfloat error)
{
	const struct gfx_path *path = _PTR(path_ptr);
	struct polyline line = {0};
	const struct point *next = (const struct point *)path->points;
	struct point start = {0, 0};
	for (size_t i = 0; i < path->n_verbs; i++) {
		switch (path->verbs[i]) {
		case PATH_MOVE:
			start = next[0];
			// SkPath::Iter gives no move that nothing follows
			if (i + 1 < path->n_verbs && path->verbs[i + 1] != PATH_MOVE)
				append(&line, last_length(&line), next[0]);
			break;
		case PATH_LINE: add_line(&line, next[0]); break;
		case PATH_QUAD: add_curve(&line, next - 1, 2, error); break;
		case PATH_CUBIC: add_curve(&line, next - 1, 3, error); break;
		case PATH_CLOSE: add_line(&line, start); break;
		}
		next += path_verb_points(path->verbs[i]);
	}
	if (!line.n)
		append(&line, 0, path->n_verbs == 1 ? start : (struct point){0, 0});
	float length = last_length(&line);
	if (length == 0) { // a lone point still has a start and an end to animate between
		length = 1;
		append(&line, 1, last_point(&line));
	}
	for (size_t i = 0; i < line.n; i++)
		line.values[i * 3] /= length;
	jfloatArray array = (*env)->NewFloatArray(env, line.n * 3);
	if (array)
		(*env)->SetFloatArrayRegion(env, array, 0, line.n * 3, line.values);
	free(line.values);
	return array;
}

struct turns {
	struct point first, last; // edges
	bool started, left, right;
	double sum;
};

static void turn(struct turns *turns, struct point from, struct point to)
{
	double angle = atan2((double)from.x * to.y - (double)from.y * to.x, (double)from.x * to.x + (double)from.y * to.y);
	if (fabs(angle) < 1e-3) // a flattened curve's rounding
		return;
	turns->left |= angle < 0;
	turns->right |= angle > 0;
	turns->sum += angle;
}

static void add_edge(void *data, float x0, float y0, float x1, float y1)
{
	struct turns *turns = data;
	struct point edge = {x1 - x0, y1 - y0};
	if (edge.x == 0 && edge.y == 0)
		return;
	if (turns->started)
		turn(turns, turns->last, edge);
	else
		turns->first = edge;
	turns->started = true;
	turns->last = edge;
}

/* One contour that turns one way, once around. */
JNIEXPORT jboolean JNICALL Java_android_graphics_Path_native_1is_1convex(JNIEnv *env, jclass class, jlong path_ptr)
{
	const struct gfx_path *path = _PTR(path_ptr);
	int contours = 0;
	for (size_t i = 0; i + 1 < path->n_verbs; i++)
		contours += path->verbs[i] == PATH_MOVE && path->verbs[i + 1] != PATH_MOVE;
	if (contours > 1)
		return false;
	struct turns turns = {0};
	path_flatten(path, add_edge, &turns);
	if (turns.started)
		turn(&turns, turns.last, turns.first);
	return !(turns.left && turns.right) && fabs(turns.sum) < 2 * M_PI + 0.1;
}
