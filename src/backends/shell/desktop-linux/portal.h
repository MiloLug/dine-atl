/* SPDX-License-Identifier: MIT */
#ifndef SHELL_DESKTOP_LINUX_PORTAL_H
#define SHELL_DESKTOP_LINUX_PORTAL_H

#include <libportal/portal.h>

/* The backend's one XdpPortal; on the glib main thread. */
XdpPortal *shell_portal(void);

#endif
