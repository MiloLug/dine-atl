// SPDX-License-Identifier: MIT
#include <math.h>

#include "src/slots/ui.h"

#include "gtk_ui.h"

static double linear(uint8_t channel)
{
	double c = channel / 255.0;
	return c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4);
}

// where WCAG's contrast with black equals that with white
#define MIDDLE_LUMINANCE 0.179

bool color_is_bright(uint32_t color, uint32_t behind)
{
	const double weights[] = {0.0722, 0.7152, 0.2126}; // blue first
	double alpha = (color >> 24) / 255.0, luminance = 0;
	for (int i = 0; i < 3; i++) {
		uint8_t over = color >> (8 * i), under = behind >> (8 * i);
		luminance += weights[i] * linear(lround(over * alpha + under * (1 - alpha)));
	}
	return luminance > MIDDLE_LUMINANCE;
}

char *title_bar_css(const struct ui_frame *frame)
{
	// what shows through is the window's background, else the theme's bar
	uint32_t color = frame->color, behind = frame->background;
	GString *css = g_string_new(".ATL-title-bar {");
	g_string_append_printf(css, " background-image: image(#%06x%02x);", color & 0xffffff, color >> 24);
	if (behind >> 24)
		g_string_append_printf(css, " background-color: #%06x%02x;", behind & 0xffffff, behind >> 24);
	// an app sets its light flag for the bar that Android draws, not for this background under it
	if (color >> 24 == 0xff)
		g_string_append_printf(css, " color: %s;", frame->light ? "black" : "white");
	else if (behind >> 24 == 0xff)
		g_string_append_printf(css, " color: %s;", color_is_bright(color, behind) ? "black" : "white");
	g_string_append(css, " }");
	return g_string_free_and_steal(css);
}
