/* SPDX-License-Identifier: MIT */
#include <fontconfig/fontconfig.h>
#include <pthread.h>
#include <string.h>
#include <unistd.h>

#include "src/backends/ui/gtk/gtk_ui.h"
#include "src/shared/app.h"

#include "libc_bio_path_overrides.h"

#define SYSTEM_FONTS "/system/fonts/"
#define SHARED_STORAGE "/storage/emulated/0/"

static FcFontSet *host_fonts; // read only once listed

static void list_fonts(void)
{
	FcConfig *config = FcInitLoadConfigAndFonts(); // of its own: GTK's threads use the default one
	FcPattern *any = FcPatternCreate();
	FcObjectSet *file = FcObjectSetBuild(FC_FILE, NULL);
	host_fonts = FcFontList(config, any, file);
	FcObjectSetDestroy(file);
	FcPatternDestroy(any);
	FcConfigDestroy(config);
}

static const char *host_font(const char *name)
{
	static pthread_once_t once = PTHREAD_ONCE_INIT;
	pthread_once(&once, list_fonts);
	for (int i = 0; host_fonts && i < host_fonts->nfont; i++) {
		FcChar8 *file;
		if (FcPatternGetString(host_fonts->fonts[i], FC_FILE, 0, &file) != FcResultMatch)
			continue;
		const char *slash = strrchr((const char *)file, '/');
		if (slash && !strcmp(slash + 1, name))
			return (const char *)file;
	}
	return NULL;
}

bool libc_bio_path_override(char **path)
{
	if (!strcmp(*path, "/system/etc/fonts.xml")) {
		static char system_list[] = "/etc/fonts.xml", installed[] = INSTALL_DATADIR "/atl/system/etc/fonts.xml", build_dir[] = "../res/fonts.xml";
		*path = !access(system_list, R_OK) ? system_list : !access(installed, R_OK) ? installed : build_dir;
		return false;
	}
	if (!strncmp(*path, SYSTEM_FONTS, strlen(SYSTEM_FONTS))) {
		const char *font = host_font(*path + strlen(SYSTEM_FONTS));
		if (font)
			*path = (char *)font;
		return false;
	}
	if (!strncmp(*path, SHARED_STORAGE, strlen(SHARED_STORAGE)) && host_app && host_app->data_dir) {
		*path = g_build_filename(host_app->data_dir, *path + strlen(SHARED_STORAGE), NULL);
		return true;
	}
	return false;
}
