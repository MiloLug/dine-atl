/* SPDX-License-Identifier: MIT */
#ifndef SHARED_TEXT_H
#define SHARED_TEXT_H

#include <stdbool.h>
#include <stdint.h>

struct gfx_paint;

/* Paint.FontMetricsInt: the gfx slot's metrics rounded as Skia does */
struct atl_font_metrics_int {
	int top, ascent, descent, bottom, leading;
};
void atl_font_metrics_int(const struct gfx_paint *paint, struct atl_font_metrics_int *metrics);

// draws nothing, so what has its caret is the next character's width: separators, joiners, marks of direction, the soft hyphen
static inline bool text_has_no_width(uint16_t c)
{
	return c == '\n' || c == '\r' || c == 0xAD || c == 0x61C || (c >= 0x200B && c <= 0x200F) || (c >= 0x2028 && c <= 0x202E) || (c >= 0x2060 && c <= 0x2069) || c == 0xFEFF;
}

#endif
