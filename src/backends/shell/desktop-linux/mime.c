/* SPDX-License-Identifier: MIT */
#include <gio/gio.h>
#include <stdlib.h>
#include <string.h>

#include "src/slots/shell.h"

// GIO's content type looks at the file's bytes as well as its name
bool shell_mime_of(const char *path, char **mime)
{
	*mime = NULL;
	GFile *file = g_file_new_for_path(path);
	GFileInfo *info = g_file_query_info(file, G_FILE_ATTRIBUTE_STANDARD_CONTENT_TYPE, G_FILE_QUERY_INFO_NONE, NULL, NULL);
	g_object_unref(file);
	if (!info)
		return true;
	const char *type = g_file_info_get_content_type(info);
	if (type && !g_content_type_is_unknown(type)) {
		char *type_mime = g_content_type_get_mime_type(type);
		if (type_mime)
			*mime = strdup(type_mime);
		g_free(type_mime);
	}
	g_object_unref(info);
	return true;
}
