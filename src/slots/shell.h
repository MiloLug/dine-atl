#ifndef SLOTS_SHELL_H
#define SLOTS_SHELL_H

#include <stdbool.h>

/* shell slot: what the OS opens for an app. Queries take any thread; the opening calls run on the
 * app's Android main thread and don't wait for the app that opens. */

struct atl_app;

/* Whether the host opens links of the scheme (lower case, no colon). */
bool shell_opens_scheme(const char *scheme);
/* Opens uri, whose scheme the host opens, in the host's app for it; a failure is logged. */
void shell_open_uri(struct atl_app *app, const char *uri);
/* Whether the host offers a file to its apps that open it. */
bool shell_opens_files(void);
/* Offers the file at path, of the MIME type mime (NULL: unknown), to the host's apps that open it. */
void shell_open_file(struct atl_app *app, const char *path, const char *mime);

#endif
