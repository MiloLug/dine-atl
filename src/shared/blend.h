/* SPDX-License-Identifier: MIT */
#ifndef SHARED_BLEND_H
#define SHARED_BLEND_H

#include <math.h>
#include <stdbool.h>
#include <stdint.h>
#include <string.h>

#include "src/slots/gfx.h"

#include "pixels.h"

/* Skia's blend modes and color filters on premultiplied colors, for the backends that composite
 * themselves. A word is a premultiplied ARGB int in the layout of pixels.h; straight ARGB is Color's. */

struct blend_color {
	float a, r, g, b; // premultiplied, 0 to 1
};

/* A straight ARGB color. */
static inline struct blend_color blend_unpack(uint32_t argb)
{
	float a = (argb >> 24) / 255.f, scale = a / 255.f;
	return (struct blend_color){a, ((argb >> 16) & 0xff) * scale, ((argb >> 8) & 0xff) * scale, (argb & 0xff) * scale};
}

static inline struct blend_color blend_from_word(uint32_t word)
{
	return (struct blend_color){(word >> 24) / 255.f, ((word >> 16) & 0xff) / 255.f, ((word >> 8) & 0xff) / 255.f, (word & 0xff) / 255.f};
}

/* Rounded; each channel clamped to 0 and the alpha. */
static inline uint32_t blend_to_word(struct blend_color c)
{
	float a = fminf(fmaxf(c.a, 0), 1);
	float r = fminf(fmaxf(c.r, 0), a), g = fminf(fmaxf(c.g, 0), a), b = fminf(fmaxf(c.b, 0), a);
	return (uint32_t)(a * 255 + .5f) << 24 | (uint32_t)(r * 255 + .5f) << 16 | (uint32_t)(g * 255 + .5f) << 8 | (uint32_t)(b * 255 + .5f);
}

/* One channel of a mode from OVERLAY to MULTIPLY; the result is premultiplied by the united alpha. */
static inline float blend_separable(enum gfx_blend mode, float s, float d, float sa, float da)
{
	float outside = s * (1 - da) + d * (1 - sa); // where only one of the two is
	switch (mode) {
	case GFX_BLEND_OVERLAY:
		return outside + (2 * d <= da ? 2 * s * d : sa * da - 2 * (da - d) * (sa - s));
	case GFX_BLEND_DARKEN:
		return s + d - fmaxf(s * da, d * sa);
	case GFX_BLEND_LIGHTEN:
		return s + d - fminf(s * da, d * sa);
	case GFX_BLEND_COLOR_DODGE:
		if (d <= 0)
			return s * (1 - da);
		if (s >= sa)
			return s + d * (1 - sa);
		return outside + sa * fminf(da, d * sa / (sa - s));
	case GFX_BLEND_COLOR_BURN:
		if (d >= da)
			return d + s * (1 - da);
		if (s <= 0)
			return d * (1 - sa);
		return outside + sa * (da - fminf(da, (da - d) * sa / s));
	case GFX_BLEND_HARD_LIGHT:
		return outside + (2 * s <= sa ? 2 * s * d : sa * da - 2 * (da - d) * (sa - s));
	case GFX_BLEND_SOFT_LIGHT: {
		float m = da > 0 ? d / da : 0;
		if (2 * s <= sa)
			return outside + d * (sa + (2 * s - sa) * (1 - m));
		float curve = 4 * d <= da ? ((16 * m - 12) * m + 3) * m : sqrtf(m) - m;
		return outside + d * sa + da * (2 * s - sa) * curve;
	}
	case GFX_BLEND_DIFFERENCE:
		return s + d - 2 * fminf(s * da, d * sa);
	case GFX_BLEND_EXCLUSION:
		return s + d - 2 * s * d;
	case GFX_BLEND_MULTIPLY:
		return outside + s * d;
	default:
		return d;
	}
}

static inline float blend_luminosity(struct blend_color c)
{
	return .3f * c.r + .59f * c.g + .11f * c.b;
}

static inline float blend_saturation(struct blend_color c)
{
	return fmaxf(c.r, fmaxf(c.g, c.b)) - fminf(c.r, fminf(c.g, c.b));
}

static inline struct blend_color blend_set_saturation(struct blend_color c, float saturation)
{
	float low = fminf(c.r, fminf(c.g, c.b)), old = blend_saturation(c);
	float scale = old > 0 ? saturation / old : 0;
	return (struct blend_color){c.a, (c.r - low) * scale, (c.g - low) * scale, (c.b - low) * scale};
}

// moves the channels to that luminosity, then towards it until they fit 0 to c.a
static inline struct blend_color blend_set_luminosity(struct blend_color c, float luminosity)
{
	float shift = luminosity - blend_luminosity(c);
	float ch[3] = {c.r + shift, c.g + shift, c.b + shift};
	float low = fminf(ch[0], fminf(ch[1], ch[2])), high = fmaxf(ch[0], fmaxf(ch[1], ch[2]));
	for (int i = 0; i < 3; i++) {
		if (low < 0 && luminosity > low)
			ch[i] = luminosity + (ch[i] - luminosity) * luminosity / (luminosity - low);
		if (high > c.a && high > luminosity)
			ch[i] = luminosity + (ch[i] - luminosity) * (c.a - luminosity) / (high - luminosity);
		ch[i] = fmaxf(ch[i], 0);
	}
	return (struct blend_color){c.a, ch[0], ch[1], ch[2]};
}

/* s times fs plus d times fd, not clamped. */
static inline struct blend_color blend_mix(struct blend_color s, float fs, struct blend_color d, float fd)
{
	return (struct blend_color){s.a * fs + d.a * fd, s.r * fs + d.r * fd, s.g * fs + d.g * fd, s.b * fs + d.b * fd};
}

/* HUE, SATURATION, COLOR and LUMINOSITY. */
static inline struct blend_color blend_non_separable(enum gfx_blend mode, struct blend_color s, struct blend_color d)
{
	// both over the shared alpha
	struct blend_color s_in = blend_mix(s, d.a, d, 0), d_in = blend_mix(s, 0, d, s.a), in;
	switch (mode) {
	case GFX_BLEND_HUE:
		in = blend_set_luminosity(blend_set_saturation(s_in, blend_saturation(d_in)), blend_luminosity(d_in));
		break;
	case GFX_BLEND_SATURATION:
		in = blend_set_luminosity(blend_set_saturation(d_in, blend_saturation(s_in)), blend_luminosity(d_in));
		break;
	case GFX_BLEND_COLOR:
		in = blend_set_luminosity(s_in, blend_luminosity(d_in));
		break;
	case GFX_BLEND_LUMINOSITY:
		in = blend_set_luminosity(d_in, blend_luminosity(s_in));
		break;
	default:
		return d;
	}
	struct blend_color outside = blend_mix(s, 1 - d.a, d, 1 - s.a);
	return blend_mix(in, 1, outside, 1);
}

/* s over d, without coverage; d for a value that is no mode. */
static inline struct blend_color blend(enum gfx_blend mode, struct blend_color s, struct blend_color d)
{
	switch (mode) {
	case GFX_BLEND_CLEAR:
		return (struct blend_color){0};
	case GFX_BLEND_SRC:
		return s;
	case GFX_BLEND_DST:
		return d;
	case GFX_BLEND_SRC_OVER:
		return blend_mix(s, 1, d, 1 - s.a);
	case GFX_BLEND_DST_OVER:
		return blend_mix(s, 1 - d.a, d, 1);
	case GFX_BLEND_SRC_IN:
		return blend_mix(s, d.a, d, 0);
	case GFX_BLEND_DST_IN:
		return blend_mix(s, 0, d, s.a);
	case GFX_BLEND_SRC_OUT:
		return blend_mix(s, 1 - d.a, d, 0);
	case GFX_BLEND_DST_OUT:
		return blend_mix(s, 0, d, 1 - s.a);
	case GFX_BLEND_SRC_ATOP:
		return blend_mix(s, d.a, d, 1 - s.a);
	case GFX_BLEND_DST_ATOP:
		return blend_mix(s, 1 - d.a, d, s.a);
	case GFX_BLEND_XOR:
		return blend_mix(s, 1 - d.a, d, 1 - s.a);
	case GFX_BLEND_PLUS:
		return (struct blend_color){fminf(s.a + d.a, 1), fminf(s.r + d.r, 1), fminf(s.g + d.g, 1), fminf(s.b + d.b, 1)};
	case GFX_BLEND_MODULATE:
		return (struct blend_color){s.a * d.a, s.r * d.r, s.g * d.g, s.b * d.b};
	case GFX_BLEND_SCREEN:
		return (struct blend_color){s.a + d.a - s.a * d.a, s.r + d.r - s.r * d.r, s.g + d.g - s.g * d.g, s.b + d.b - s.b * d.b};
	case GFX_BLEND_HUE:
	case GFX_BLEND_SATURATION:
	case GFX_BLEND_COLOR:
	case GFX_BLEND_LUMINOSITY:
		return blend_non_separable(mode, s, d);
	default:
		if (mode < GFX_BLEND_OVERLAY || mode > GFX_BLEND_MULTIPLY)
			return d;
		return (struct blend_color){s.a + d.a - s.a * d.a, blend_separable(mode, s.r, d.r, s.a, d.a),
		                            blend_separable(mode, s.g, d.g, s.a, d.a), blend_separable(mode, s.b, d.b, s.a, d.a)};
	}
}

// m over straight channels {r, g, b, a} of 0 to 255
static inline struct blend_color blend_apply_matrix(const float m[20], const float in[4])
{
	float out[4];
	for (int i = 0; i < 4; i++) {
		float value = m[i * 5] * in[0] + m[i * 5 + 1] * in[1] + m[i * 5 + 2] * in[2] + m[i * 5 + 3] * in[3] + m[i * 5 + 4];
		out[i] = floorf(fminf(fmaxf(value, 0), 255) + .5f);
	}
	float a = out[3] / 255, scale = a / 255;
	return (struct blend_color){a, out[0] * scale, out[1] * scale, out[2] * scale};
}

/* The filter's color is the source, c the destination. */
static inline struct blend_color blend_filter(const struct gfx_color_filter *filter, struct blend_color c)
{
	if (filter->has_matrix) {
		float scale = c.a > 0 ? 255 / c.a : 0;
		return blend_apply_matrix(filter->m, (float[4]){c.r * scale, c.g * scale, c.b * scale, c.a * 255});
	}
	return filter->mode == -1 ? c : blend((enum gfx_blend)filter->mode, blend_unpack(filter->color), c);
}

/* A straight ARGB color; a matrix gets its channels as they are. */
static inline struct blend_color blend_filter_word(const struct gfx_color_filter *filter, uint32_t argb)
{
	if (filter->has_matrix)
		return blend_apply_matrix(filter->m, (float[4]){(argb >> 16) & 0xff, (argb >> 8) & 0xff, argb & 0xff, argb >> 24});
	return blend_filter(filter, blend_unpack(argb));
}

/* A word at alpha (0 to 1), then filtered: Skia's order. */
static inline uint32_t blend_filter_pixel(const struct gfx_color_filter *filter, uint32_t word, float alpha)
{
	struct blend_color c = blend_from_word(word);
	return blend_to_word(blend_filter(filter, blend_mix(c, alpha, c, 0)));
}

/* The filter as a color matrix, laid out as gfx_color_filter's; false when none gives its exact result. */
static inline bool blend_filter_matrix(const struct gfx_color_filter *filter, float m[20])
{
	if (filter->has_matrix) {
		memcpy(m, filter->m, sizeof(filter->m));
		return true;
	}
	float sa = (filter->color >> 24) / 255.f;
	float channels[3] = {(filter->color >> 16) & 0xff, (filter->color >> 8) & 0xff, filter->color & 0xff};
	float keep = 0, add = 0; // a color channel is keep times itself plus add times the filter's
	float keep_alpha = 0, add_alpha = 0;
	switch (filter->mode) {
	case GFX_BLEND_CLEAR:
		break;
	case GFX_BLEND_SRC:
		add = 1, add_alpha = 255 * sa;
		break;
	case GFX_BLEND_SRC_IN:
		add = 1, keep_alpha = sa;
		break;
	case GFX_BLEND_SRC_OUT:
		add = 1, keep_alpha = -sa, add_alpha = 255 * sa;
		break;
	case GFX_BLEND_DST_IN:
		keep = 1, keep_alpha = sa;
		break;
	case GFX_BLEND_DST_OUT:
		keep = 1, keep_alpha = 1 - sa;
		break;
	case GFX_BLEND_SRC_ATOP:
		keep = 1 - sa, add = sa, keep_alpha = 1;
		break;
	case GFX_BLEND_MODULATE:
		keep_alpha = sa;
		break;
	default:
		return false;
	}
	memset(m, 0, 20 * sizeof(*m));
	for (int i = 0; i < 3; i++) {
		m[i * 5 + i] = filter->mode == GFX_BLEND_MODULATE ? channels[i] / 255 : keep;
		m[i * 5 + 4] = add * channels[i];
	}
	m[18] = keep_alpha;
	m[19] = add_alpha;
	return true;
}

#endif
