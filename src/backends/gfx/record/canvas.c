/* SPDX-License-Identifier: MIT */
#include <math.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>

#include <graphene.h>

#include "src/shared/matrix.h"
#include "src/shared/ninepatch.h"
#include "src/shared/path.h"
#include "src/shared/shader.h"
#include "src/slots/gfx.h"

#include "record.h"

struct gfx_canvas *gfx_canvas_new(void)
{
	struct gfx_canvas *canvas = calloc(1, sizeof(*canvas));
	canvas->refs = 1;
	graphene_matrix_init_identity(&canvas->state.matrix);
	return canvas;
}

struct gfx_canvas *gfx_canvas_new_bitmap(struct gfx_bitmap *bitmap)
{
	struct gfx_canvas *canvas = gfx_canvas_new();
	canvas->painter = painter_new(bitmap);
	return canvas;
}

struct gfx_canvas *record_canvas_ref(struct gfx_canvas *canvas)
{
	atomic_fetch_add(&canvas->refs, 1);
	return canvas;
}

void gfx_canvas_free(struct gfx_canvas *canvas)
{
	if (atomic_fetch_sub(&canvas->refs, 1) != 1)
		return;
	if (canvas->painter)
		painter_free(canvas->painter);
	for (size_t i = 0; i < canvas->n_ops; i++) {
		if (canvas->ops[i].bitmap)
			gfx_bitmap_unref(canvas->ops[i].bitmap);
		free(canvas->ops[i].text);
		path_unref(canvas->ops[i].path);
		shader_unref(canvas->ops[i].paint.shader);
		if (canvas->ops[i].cache)
			record_op_cache_free(canvas->ops[i].cache);
	}
	free(canvas->saved);
	free(canvas->ops);
	free(canvas);
}

static void push_state(struct gfx_canvas *canvas)
{
	if (canvas->n_saved == canvas->saved_size) {
		canvas->saved_size = canvas->saved_size ? canvas->saved_size * 2 : 4;
		canvas->saved = realloc(canvas->saved, canvas->saved_size * sizeof(*canvas->saved));
	}
	canvas->saved[canvas->n_saved++] = canvas->state;
	canvas->state.clipped = canvas->state.layer = false;
}

void gfx_canvas_save(struct gfx_canvas *canvas)
{
	push_state(canvas);
	if (canvas->painter)
		painter_save(canvas->painter);
}

// an op under the current matrix; its paint, path, bitmap and text are the caller's
static struct op make_op(const struct gfx_canvas *canvas, enum op_kind kind, const struct gfx_paint *paint, const float *args, size_t n_args)
{
	struct op op;
	memset(&op, 0, sizeof(op));
	op.matrix = canvas->state.matrix;
	if (paint)
		op.paint = *paint;
	op.kind = kind;
	memcpy(op.args, args, n_args * sizeof(*args));
	return op;
}

static void append(struct gfx_canvas *canvas, const struct op *op)
{
	if (canvas->n_ops == canvas->ops_size) {
		canvas->ops_size = canvas->ops_size ? canvas->ops_size * 2 : 8;
		canvas->ops = realloc(canvas->ops, canvas->ops_size * sizeof(*canvas->ops));
	}
	canvas->ops[canvas->n_ops++] = *op;
}

// a draw or a clip: drawn at once on a Canvas(Bitmap), else kept with refs of its own
static void submit(struct gfx_canvas *canvas, struct op *op)
{
	bool clip = op->kind == OP_CLIP || op->kind == OP_CLIP_PATH;
	if (canvas->painter) {
		if (clip)
			painter_clip(canvas->painter, op);
		else
			painter_draw(canvas->painter, op);
		return;
	}
	shader_ref(op->paint.shader);
	if (op->bitmap)
		gfx_bitmap_ref(op->bitmap);
	if (op->path)
		path_ref(op->path);
	if (op->text) {
		uint16_t *text = malloc((op->text_len ? op->text_len : 1) * sizeof(*text));
		memcpy(text, op->text, op->text_len * sizeof(*text));
		op->text = text;
	}
	if (clip) {
		op->first_clip = !canvas->state.clipped;
		canvas->state.clipped = true;
	}
	append(canvas, op);
}

static void append_end(struct gfx_canvas *canvas, enum op_kind kind)
{
	struct op end = make_op(canvas, kind, NULL, (float[]){0}, 1);
	append(canvas, &end);
}

void gfx_canvas_restore(struct gfx_canvas *canvas)
{
	if (!canvas->n_saved)
		return;
	if (canvas->painter) {
		painter_restore(canvas->painter);
	} else {
		if (canvas->state.clipped)
			append_end(canvas, OP_UNCLIP);
		if (canvas->state.layer)
			append_end(canvas, OP_UNLAYER);
	}
	canvas->state = canvas->saved[--canvas->n_saved];
}

void gfx_canvas_save_layer(struct gfx_canvas *canvas, const struct gfx_rect *bounds, uint8_t alpha, enum gfx_blend blend)
{
	push_state(canvas);
	const struct gfx_rect none = {0};
	const struct gfx_rect *b = bounds ? bounds : &none;
	struct op layer = make_op(canvas, OP_LAYER, NULL, (float[]){b->left, b->top, b->right, b->bottom, bounds != NULL, alpha, blend}, 7);
	if (canvas->painter) {
		painter_save_layer(canvas->painter, &layer);
	} else {
		append(canvas, &layer);
		canvas->state.layer = true;
	}
}

void gfx_canvas_clip_rect(struct gfx_canvas *canvas, float left, float top, float right, float bottom, enum gfx_clip_op op)
{
	struct op clip = make_op(canvas, OP_CLIP, NULL, (float[]){left, top, right, bottom, op}, 5);
	submit(canvas, &clip);
}

// row-vector form: `m` applies first, then the current matrix
static void pre_concat(struct gfx_canvas *canvas, const graphene_matrix_t *m)
{
	graphene_matrix_multiply(m, &canvas->state.matrix, &canvas->state.matrix);
}

void gfx_canvas_translate(struct gfx_canvas *canvas, float dx, float dy)
{
	graphene_matrix_t m;
	pre_concat(canvas, graphene_matrix_init_translate(&m, &GRAPHENE_POINT3D_INIT(dx, dy, 0)));
}

void gfx_canvas_rotate(struct gfx_canvas *canvas, float degrees)
{
	graphene_matrix_t m;
	pre_concat(canvas, matrix_init_rotate(&m, degrees, 0, 0));
}

void gfx_canvas_scale(struct gfx_canvas *canvas, float sx, float sy)
{
	graphene_matrix_t m;
	pre_concat(canvas, graphene_matrix_init_scale(&m, sx, sy, 1));
}

void gfx_canvas_concat(struct gfx_canvas *canvas, const graphene_matrix_t *matrix)
{
	pre_concat(canvas, matrix);
}

void gfx_canvas_draw_rect(struct gfx_canvas *canvas, float left, float top, float right, float bottom, const struct gfx_paint *paint)
{
	struct op op = make_op(canvas, OP_RECT, paint, (float[]){left, top, right, bottom}, 4);
	submit(canvas, &op);
}

void gfx_canvas_draw_round_rect(struct gfx_canvas *canvas, float left, float top, float right, float bottom, float rx, float ry, const struct gfx_paint *paint)
{
	struct op op = make_op(canvas, OP_ROUND_RECT, paint, (float[]){left, top, right, bottom, rx, ry}, 6);
	submit(canvas, &op);
}

void gfx_canvas_draw_line(struct gfx_canvas *canvas, float x0, float y0, float x1, float y1, const struct gfx_paint *paint)
{
	struct op op = make_op(canvas, OP_LINE, paint, (float[]){x0, y0, x1, y1}, 4);
	submit(canvas, &op);
}

void gfx_canvas_draw_bitmap(struct gfx_canvas *canvas, struct gfx_bitmap *bitmap, const struct gfx_rect *src, const struct gfx_rect *dst, const struct gfx_paint *paint)
{
	struct gfx_rect all = {0, 0, gfx_bitmap_get_width(bitmap), gfx_bitmap_get_height(bitmap)};
	if (!src)
		src = &all;
	struct op op = make_op(canvas, OP_BITMAP, paint, (float[]){src->left, src->top, src->right, src->bottom, dst->left, dst->top, dst->right, dst->bottom}, 8);
	op.bitmap = bitmap;
	submit(canvas, &op);
}

void gfx_canvas_draw_text(struct gfx_canvas *canvas, const uint16_t *text, size_t len, float x, float y, const struct gfx_paint *paint)
{
	struct op op = make_op(canvas, OP_TEXT, paint, (float[]){x, y}, 2);
	op.text = (uint16_t *)text;
	op.text_len = len;
	submit(canvas, &op);
}

void gfx_canvas_draw_path(struct gfx_canvas *canvas, struct gfx_path *path, bool even_odd, const struct gfx_paint *paint)
{
	struct op op = make_op(canvas, OP_PATH, paint, (float[]){even_odd}, 1);
	op.path = path;
	submit(canvas, &op);
}

void gfx_canvas_clip_path(struct gfx_canvas *canvas, struct gfx_path *path, bool even_odd, enum gfx_clip_op op)
{
	struct op clip = make_op(canvas, OP_CLIP_PATH, NULL, (float[]){even_odd, op}, 2);
	clip.path = path;
	submit(canvas, &clip);
}

void gfx_canvas_draw_arc(struct gfx_canvas *canvas, float left, float top, float right, float bottom, float start, float sweep, bool use_center, const struct gfx_paint *paint)
{
	struct op op = make_op(canvas, OP_ARC, paint, (float[]){left, top, right, bottom, start, sweep, use_center}, 7);
	submit(canvas, &op);
}

bool record_op_bounds(const struct op *op, struct gfx_rect *bounds)
{
	const float *a = op->args;
	float pad = op->kind == OP_LINE || op->paint.style != GFX_PAINT_FILL ? op->paint.stroke_width * 2 + 1 : 0; // joins and caps
	switch (op->kind) {
	case OP_RECT:
	case OP_ROUND_RECT:
	case OP_ARC:
		*bounds = (struct gfx_rect){fminf(a[0], a[2]), fminf(a[1], a[3]), fmaxf(a[0], a[2]), fmaxf(a[1], a[3])};
		break;
	case OP_LINE:
		*bounds = (struct gfx_rect){fminf(a[0], a[2]), fminf(a[1], a[3]), fmaxf(a[0], a[2]), fmaxf(a[1], a[3])};
		break;
	case OP_BITMAP:
		*bounds = (struct gfx_rect){fminf(a[4], a[6]), fminf(a[5], a[7]), fmaxf(a[4], a[6]), fmaxf(a[5], a[7])};
		break;
	case OP_PATH:
		path_bounds(op->path, bounds);
		break;
	default:
		return false;
	}
	bounds->left -= pad, bounds->top -= pad, bounds->right += pad, bounds->bottom += pad;
	return true;
}

// a Java-drawn one recorded itself in its draw(); a container draws its child
void gfx_canvas_draw_drawable(struct gfx_canvas *canvas, struct gfx_drawable *drawable, int width, int height)
{
	if (drawable->ninepatch) {
		struct ninepatch_slice *slices;
		size_t n = ninepatch_slices(drawable->ninepatch, gfx_bitmap_get_width(drawable->bitmap), gfx_bitmap_get_height(drawable->bitmap), width, height, &slices);
		for (size_t i = 0; i < n; i++) {
			struct gfx_paint paint = {.color = slices[i].color, .filter = drawable->filter, .blend = GFX_BLEND_SRC_OVER, .filter_bitmap = true};
			if (slices[i].color == NINEPATCH_NO_COLOR) {
				paint.color = 0xff000000;
				gfx_canvas_draw_bitmap(canvas, drawable->bitmap, &slices[i].src, &slices[i].dst, &paint);
			} else {
				gfx_canvas_draw_rect(canvas, slices[i].dst.left, slices[i].dst.top, slices[i].dst.right, slices[i].dst.bottom, &paint);
			}
		}
		free(slices);
	} else if (drawable->bitmap) {
		struct gfx_paint opaque = {.color = 0xff000000, .filter = drawable->filter, .blend = GFX_BLEND_SRC_OVER, .filter_bitmap = drawable->filter_bitmap};
		gfx_canvas_draw_bitmap(canvas, drawable->bitmap, NULL, &(struct gfx_rect){0, 0, width, height}, &opaque);
	} else if (!drawable->drawable_ref && drawable->selected) {
		gfx_canvas_draw_drawable(canvas, drawable->selected, width, height);
	}
}

#ifdef ATL_TEST_HOOKS
static const char *const style_names[] = {"fill", "stroke", "fill_and_stroke"};
static const char *const family_names[] = {"", " serif", " mono"};

// 3 decimals without trailing zeros; rounding noise around 0 prints as 0
static void print_number(FILE *out, float value)
{
	char text[32];
	snprintf(text, sizeof(text), "%.3f", value);
	if (!strcmp(text, "-0.000"))
		strcpy(text, "0");
	char *end = text + strlen(text) - 1;
	if (strchr(text, '.')) {
		while (*end == '0')
			*end-- = '\0';
		if (*end == '.')
			*end = '\0';
	}
	fputs(text, out);
}

static void print_numbers(FILE *out, const float *values, size_t n, const char *separator)
{
	for (size_t i = 0; i < n; i++) {
		if (i)
			fputs(separator, out);
		print_number(out, values[i]);
	}
}

static void print_matrix(FILE *out, const graphene_matrix_t *m);

/* shader linear x0,y0 x1,y1 | radial x,y radius | sweep x,y, then #color@position ..., tile,
 * matrix; shader bitmap WxH tile x,y, matrix; shader compose mode n (dst) (src), matrix */
static void print_shader(FILE *out, const struct gfx_shader *shader)
{
	if (shader->kind == SHADER_BITMAP) {
		fprintf(out, " shader bitmap %dx%d tile %d,%d", gfx_bitmap_get_width(shader->bitmap), gfx_bitmap_get_height(shader->bitmap), shader->tile, shader->tile_y);
		print_matrix(out, &shader->matrix);
		return;
	}
	if (shader->kind == SHADER_COMPOSE) {
		fprintf(out, " shader compose mode %d (", shader->mode);
		if (shader->dst)
			print_shader(out, shader->dst);
		fputs(" ) (", out);
		if (shader->src)
			print_shader(out, shader->src);
		fputs(" )", out);
		print_matrix(out, &shader->matrix);
		return;
	}
	static const char *const kinds[] = {"linear", "radial", "sweep"};
	fprintf(out, " shader %s ", kinds[shader->kind]);
	print_numbers(out, &shader->x0, 2, ",");
	if (shader->kind != SHADER_SWEEP)
		fputc(' ', out);
	if (shader->kind == SHADER_LINEAR)
		print_numbers(out, &shader->x1, 2, ",");
	else if (shader->kind == SHADER_RADIAL)
		print_number(out, shader->radius);
	for (size_t i = 0; i < shader->n; i++) {
		fprintf(out, " #%08x@", shader->colors[i]);
		print_number(out, shader->positions[i]);
	}
	if (shader->tile != SHADER_CLAMP)
		fprintf(out, " tile %d", shader->tile);
	print_matrix(out, &shader->matrix);
}

// filter <blend mode> #color | filter matrix [20 numbers]
static void print_filter(FILE *out, const struct gfx_color_filter *filter)
{
	if (filter->has_matrix) {
		fputs(" filter matrix [", out);
		print_numbers(out, filter->m, 20, ",");
		fputc(']', out);
	} else if (filter->mode != -1) {
		fprintf(out, " filter %d #%08x", filter->mode, filter->color);
	}
}

static void print_paint(FILE *out, const struct gfx_paint *paint)
{
	fprintf(out, " #%08x %s", paint->color, style_names[paint->style]);
	if (paint->style != GFX_PAINT_FILL) {
		fputs(" width ", out);
		print_number(out, paint->stroke_width);
		fprintf(out, " cap %d join %d", paint->stroke_cap, paint->stroke_join);
	}
	print_filter(out, &paint->filter);
	if (paint->blend != GFX_BLEND_SRC_OVER)
		fprintf(out, " blend %d", paint->blend);
	if (paint->shader)
		print_shader(out, paint->shader);
}

// quoted UTF-8; quotes, backslashes and controls escaped
static void print_text(FILE *out, const uint16_t *text, size_t len)
{
	fputc('"', out);
	for (size_t i = 0; i < len; i++) {
		uint32_t c = text[i];
		if (c >= 0xD800 && c < 0xDC00 && i + 1 < len && text[i + 1] >= 0xDC00 && text[i + 1] < 0xE000)
			c = 0x10000 + ((c - 0xD800) << 10) + (text[++i] - 0xDC00);
		if (c == '"' || c == '\\')
			fprintf(out, "\\%c", (char)c);
		else if (c < 0x20)
			fprintf(out, "\\u%04x", c);
		else if (c < 0x80)
			fputc(c, out);
		else if (c < 0x800)
			fprintf(out, "%c%c", 0xC0 | c >> 6, 0x80 | (c & 0x3F));
		else if (c < 0x10000)
			fprintf(out, "%c%c%c", 0xE0 | c >> 12, 0x80 | (c >> 6 & 0x3F), 0x80 | (c & 0x3F));
		else
			fprintf(out, "%c%c%c%c", 0xF0 | c >> 18, 0x80 | (c >> 12 & 0x3F), 0x80 | (c >> 6 & 0x3F), 0x80 | (c & 0x3F));
	}
	fputc('"', out);
}

// SVG-like: M x,y L x,y Q x,y x,y C x,y x,y x,y Z
static void print_path(FILE *out, const struct gfx_path *path)
{
	static const char letters[] = {[PATH_MOVE] = 'M', [PATH_LINE] = 'L', [PATH_QUAD] = 'Q', [PATH_CUBIC] = 'C', [PATH_CLOSE] = 'Z'};
	const float *p = path->points;
	for (size_t i = 0; i < path->n_verbs; i++) {
		if (i)
			fputc(' ', out);
		fputc(letters[path->verbs[i]], out);
		for (size_t j = 0; j < path_verb_points(path->verbs[i]); j++, p += 2) {
			fputc(' ', out);
			print_numbers(out, p, 2, ",");
		}
	}
}

// Android's 3x3, in getValues' order
static void print_matrix(FILE *out, const graphene_matrix_t *m)
{
	if (graphene_matrix_is_identity(m))
		return;
	const float values[9] = {
		graphene_matrix_get_value(m, 0, 0), graphene_matrix_get_value(m, 1, 0), graphene_matrix_get_value(m, 3, 0),
		graphene_matrix_get_value(m, 0, 1), graphene_matrix_get_value(m, 1, 1), graphene_matrix_get_value(m, 3, 1),
		graphene_matrix_get_value(m, 0, 3), graphene_matrix_get_value(m, 1, 3), graphene_matrix_get_value(m, 3, 3),
	};
	fputs(" matrix [", out);
	for (int row = 0; row < 3; row++) {
		if (row)
			fputc(';', out);
		print_numbers(out, values + row * 3, 3, ",");
	}
	fputc(']', out);
}

void gfx_canvas_dump(const struct gfx_canvas *canvas, FILE *out)
{
	for (size_t i = 0; i < canvas->n_ops; i++) {
		const struct op *op = &canvas->ops[i];
		fputs("displaylist:   ", out);
		switch (op->kind) {
		case OP_RECT:
		case OP_ROUND_RECT:
			fputs(op->kind == OP_RECT ? "rect " : "round_rect ", out);
			print_numbers(out, op->args, 2, ",");
			fputc(' ', out);
			print_numbers(out, op->args + 2, 2, ",");
			if (op->kind == OP_ROUND_RECT) {
				fputc(' ', out);
				print_numbers(out, op->args + 4, 2, ",");
			}
			print_paint(out, &op->paint);
			break;
		case OP_LINE:
			fputs("line ", out);
			print_numbers(out, op->args, 2, ",");
			fputc(' ', out);
			print_numbers(out, op->args + 2, 2, ",");
			print_paint(out, &op->paint);
			break;
		case OP_CLIP:
			fputs("clip ", out);
			print_numbers(out, op->args, 2, ",");
			fputc(' ', out);
			print_numbers(out, op->args + 2, 2, ",");
			if (op->args[4] == GFX_CLIP_DIFFERENCE)
				fputs(" difference", out);
			break;
		case OP_UNCLIP:
			fputs("unclip", out);
			break;
		case OP_LAYER:
			fputs("layer", out);
			if (op->args[4]) {
				fputc(' ', out);
				print_numbers(out, op->args, 2, ",");
				fputc(' ', out);
				print_numbers(out, op->args + 2, 2, ",");
			}
			fprintf(out, " alpha %d", (int)op->args[5]);
			if (op->args[6] != GFX_BLEND_SRC_OVER)
				fprintf(out, " mode %d", (int)op->args[6]);
			break;
		case OP_UNLAYER:
			fputs("unlayer", out);
			break;
		case OP_BITMAP:
			fprintf(out, "bitmap %dx%d src ", gfx_bitmap_get_width(op->bitmap), gfx_bitmap_get_height(op->bitmap));
			print_numbers(out, op->args, 2, ",");
			fputc(' ', out);
			print_numbers(out, op->args + 2, 2, ",");
			fputs(" dst ", out);
			print_numbers(out, op->args + 4, 2, ",");
			fputc(' ', out);
			print_numbers(out, op->args + 6, 2, ",");
			fprintf(out, " #%08x", op->paint.color);
			print_filter(out, &op->paint.filter);
			if (op->paint.blend != GFX_BLEND_SRC_OVER)
				fprintf(out, " blend %d", op->paint.blend);
			if (!op->paint.filter_bitmap)
				fputs(" nearest", out);
			break;
		case OP_PATH:
		case OP_CLIP_PATH:
			fputs(op->kind == OP_PATH ? "path " : "clip_path ", out);
			print_path(out, op->path);
			if (op->args[0])
				fputs(" evenodd", out);
			if (op->kind == OP_PATH)
				print_paint(out, &op->paint);
			else if (op->args[1] == GFX_CLIP_DIFFERENCE)
				fputs(" difference", out);
			break;
		case OP_ARC:
			fputs("arc ", out);
			print_numbers(out, op->args, 2, ",");
			fputc(' ', out);
			print_numbers(out, op->args + 2, 2, ",");
			fputc(' ', out);
			print_numbers(out, op->args + 4, 2, " ");
			if (op->args[6])
				fputs(" center", out);
			print_paint(out, &op->paint);
			break;
		case OP_TEXT:
			fputs("text ", out);
			print_text(out, op->text, op->text_len);
			fputc(' ', out);
			print_numbers(out, op->args, 2, ",");
			print_paint(out, &op->paint);
			fputs(" size ", out);
			print_number(out, op->paint.text_size);
			fputs(family_names[op->paint.font_family], out);
			if (op->paint.font_style & GFX_FONT_BOLD)
				fputs(" bold", out);
			if (op->paint.font_style & GFX_FONT_ITALIC)
				fputs(" italic", out);
			if (op->paint.text_align)
				fprintf(out, " align %d", op->paint.text_align);
			break;
		}
		if (op->kind != OP_UNCLIP && op->kind != OP_UNLAYER)
			print_matrix(out, &op->matrix);
		fputc('\n', out);
	}
}
#endif
