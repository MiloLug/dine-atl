/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#include "src/slots/loop.h"
#include "src/slots/system.h"

#include "app_services.h"
#include "push_service.h"
#include "upcall.h"

struct export {
	char *pkg;
	struct atl_app *app; // NULL after its end
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct export *exports; // under lock; a package stays exported for the process's life
static int n_exports;

static struct export *find(const char *pkg)
{
	for (int i = 0; i < n_exports; i++) {
		if (!strcmp(exports[i].pkg, pkg))
			return &exports[i];
	}
	return NULL;
}

void push_service_export(struct atl_app *app, const char *pkg)
{
	pthread_mutex_lock(&lock);
	if (atl_app_services_over(app)) {
		pthread_mutex_unlock(&lock);
		return;
	}
	struct export *export = find(pkg);
	bool first = !export;
	if (first) {
		struct export *grown = realloc(exports, (n_exports + 1) * sizeof(*grown));
		char *copy = strdup(pkg);
		if (!grown || !copy)
			abort();
		exports = grown;
		export = &exports[n_exports++];
		export->pkg = copy;
	}
	export->app = app;
	pthread_mutex_unlock(&lock);
	if (first)
		system_push_export(pkg);
}

void push_service_app_end(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_exports; i++) {
		if (exports[i].app == app)
			exports[i].app = NULL;
	}
	pthread_mutex_unlock(&lock);
}

static void free_delivery(struct push_delivery *delivery)
{
	free(delivery->token);
	free(delivery->endpoint);
	free(delivery->message);
	free(delivery);
}

static void deliver(void *data)
{
	push_service_deliver(data);
	free_delivery(data);
}

// Android starts the package's process for it; here only a running app gets it
static void post(const char *pkg, const char *token, const char *endpoint, const void *message, size_t len)
{
	pthread_mutex_lock(&lock);
	struct export *export = find(pkg);
	if (export && export->app) {
		struct push_delivery *delivery = calloc(1, sizeof(*delivery));
		if (!delivery)
			abort();
		delivery->app = export->app;
		delivery->token = strdup(token);
		delivery->endpoint = endpoint ? strdup(endpoint) : NULL;
		delivery->message = message ? malloc(len ? len : 1) : NULL;
		delivery->len = len;
		if (!delivery->token || (endpoint && !delivery->endpoint) || (message && !delivery->message))
			abort();
		if (message)
			memcpy(delivery->message, message, len);
		if (!loop_main_post(atl_app_loop(export->app), deliver, delivery))
			free_delivery(delivery);
	}
	pthread_mutex_unlock(&lock);
}

void atl_upcall_push_endpoint(const char *pkg, const char *token, const char *endpoint)
{
	post(pkg, token, endpoint, NULL, 0);
}

void atl_upcall_push_message(const char *pkg, const char *token, const void *message, size_t len)
{
	post(pkg, token, NULL, message ? message : "", len);
}
