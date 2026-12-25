/* SPDX-License-Identifier: MIT */
#include <stdio.h>
#include <string.h>

#include "src/backends/ui/gtk/gtk_ui.h"
#include "src/slots/ui.h"

static int failures;

// text: NULL for the theme's own
static void check(const char *what, struct ui_frame frame, const char *text)
{
	char *css = title_bar_css(&frame);
	const char *found = strstr(css, " color: ");
	char *wanted = text ? g_strdup_printf(" color: %s;", text) : NULL;
	if (wanted ? !found || !g_str_has_prefix(found, wanted) : found != NULL) {
		printf("%s: want %s text, got %s\n", what, text ? text : "the theme's", css);
		failures++;
	}
	g_free(wanted);
	g_free(css);
}

int main(void)
{
	check("opaque, light flag", (struct ui_frame){.color = 0xff000000, .light = true, .background = 0xff000000}, "black");
	check("opaque, no light flag", (struct ui_frame){.color = 0xffffffff, .background = 0xffffffff}, "white");
	check("transparent over white", (struct ui_frame){.color = 0, .background = 0xffffffff}, "black");
	check("transparent over black", (struct ui_frame){.color = 0, .light = true, .background = 0xff000000}, "white");
	check("a light scrim over white", (struct ui_frame){.color = 0x40000000, .background = 0xffffffff}, "black");
	check("a dark scrim over white", (struct ui_frame){.color = 0xc0000000, .background = 0xffffffff}, "white");
	check("translucent blue over black", (struct ui_frame){.color = 0x800000ff, .background = 0xff000000}, "white");
	check("transparent over nothing", (struct ui_frame){.color = 0, .light = true}, NULL);
	check("over a translucent background", (struct ui_frame){.color = 0x80ffffff, .background = 0x80ffffff}, NULL);
	return failures != 0;
}
