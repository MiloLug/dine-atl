/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "src/slots/loop.h"

#include "picked_files.h"
#include "shell_hooks.h"
#include "upcall.h"
#include "watchdog.h"

struct grant {
	uint64_t id;
	struct atl_app *app;
	char *path;
	int modes;
	uint64_t token;
};

struct request {
	uint64_t id;
	struct atl_app *app;
	int modes;
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct grant *grants; // under lock, as the rest
static int n_grants, cap_grants;
static struct request *requests;
static int n_requests, cap_requests;
// from the clock at the first grant: a URI an app kept from an earlier run names no grant of this one
static uint64_t last_id;
// never shrinks; a pointer here names its ended app only because no atl_app is ever freed
static struct atl_app **ended_apps;
static int n_ended_apps;

static bool ended(struct atl_app *app)
{
	for (int i = 0; i < n_ended_apps; i++) {
		if (ended_apps[i] == app)
			return true;
	}
	return false;
}

static void release(uint64_t token)
{
	if (token)
		atl_shell_release(token);
}

uint64_t picked_files_grant(struct atl_app *app, const char *path, int modes, uint64_t token)
{
	char *copy = strdup(path);
	if (!copy)
		abort();
	pthread_mutex_lock(&lock);
	uint64_t id = 0;
	if (app && modes && !ended(app)) {
		if (n_grants == cap_grants) {
			cap_grants = cap_grants ? 2 * cap_grants : 8;
			grants = realloc(grants, cap_grants * sizeof(*grants));
			if (!grants)
				abort();
		}
		if (!last_id) {
			struct timespec now;
			clock_gettime(CLOCK_REALTIME, &now);
			last_id = (uint64_t)now.tv_sec * 1000000 + now.tv_nsec / 1000;
		}
		id = ++last_id;
		grants[n_grants++] = (struct grant){id, app, copy, modes, token};
	}
	pthread_mutex_unlock(&lock);
	if (!id) {
		free(copy);
		release(token);
	}
	return id;
}

bool picked_files_find(struct atl_app *app, uint64_t id, char **path, int *modes)
{
	bool own = false;
	pthread_mutex_lock(&lock);
	for (int i = 0; app && i < n_grants; i++) {
		if (grants[i].id == id && grants[i].app == app) {
			*path = strdup(grants[i].path);
			if (!*path)
				abort();
			*modes = grants[i].modes;
			own = true;
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	return own;
}

bool picked_files_ask(struct atl_app *app, uint64_t request, int modes)
{
	pthread_mutex_lock(&lock);
	bool asked = app && !ended(app);
	if (asked) {
		if (n_requests == cap_requests) {
			cap_requests = cap_requests ? 2 * cap_requests : 4;
			requests = realloc(requests, cap_requests * sizeof(*requests));
			if (!requests)
				abort();
		}
		requests[n_requests++] = (struct request){request, app, modes};
	}
	pthread_mutex_unlock(&lock);
	return asked;
}

struct answer {
	struct atl_app *app;
	uint64_t request;
	int modes;
	int n;
	struct shell_picked files[]; // paths malloc'd
};

static void answer_free(struct answer *answer, bool release_tokens)
{
	for (int i = 0; i < answer->n; i++) {
		if (release_tokens)
			release(answer->files[i].token);
		free((char *)answer->files[i].path);
	}
	free(answer);
}

// on the app's main thread
static void deliver(void *data)
{
	struct answer *answer = data;
	pthread_mutex_lock(&lock);
	bool gone = ended(answer->app);
	pthread_mutex_unlock(&lock);
	if (gone) {
		answer_free(answer, true);
		return;
	}
	uint64_t *ids = calloc(answer->n + 1, sizeof(*ids));
	char **paths = calloc(answer->n + 1, sizeof(*paths));
	if (!ids || !paths)
		abort();
	int n = 0;
	for (int i = 0; i < answer->n; i++) {
		uint64_t id = picked_files_grant(answer->app, answer->files[i].path, answer->modes, answer->files[i].token);
		if (id) {
			ids[n] = id;
			paths[n++] = (char *)answer->files[i].path;
		}
	}
	picked_files_deliver(answer->app, answer->request, ids, paths, n);
	free(ids);
	free(paths);
	answer_free(answer, false);
}

void atl_upcall_shell_picked(uint64_t request, const struct shell_picked *files, int n)
{
	struct request asked = {0};
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_requests; i++) {
		if (requests[i].id == request) {
			asked = requests[i];
			requests[i] = requests[--n_requests];
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	if (!asked.app) { // answered before, or its app ended
		for (int i = 0; i < n; i++)
			release(files[i].token);
		return;
	}
	struct answer *answer = malloc(sizeof(*answer) + n * sizeof(*answer->files));
	if (!answer)
		abort();
	*answer = (struct answer){asked.app, request, asked.modes, n};
	for (int i = 0; i < n; i++) {
		answer->files[i] = (struct shell_picked){strdup(files[i].path), files[i].token};
		if (!answer->files[i].path)
			abort();
	}
	if (!atl_input_post(asked.app, deliver, answer))
		answer_free(answer, true);
}

void picked_files_app_end(struct atl_app *app)
{
	int n_tokens = 0;
	uint64_t *tokens = NULL;
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_grants;) {
		if (grants[i].app == app) {
			if (grants[i].token) {
				uint64_t *grown = realloc(tokens, (n_tokens + 1) * sizeof(*grown));
				if (!grown)
					abort();
				tokens = grown;
				tokens[n_tokens++] = grants[i].token;
			}
			free(grants[i].path);
			grants[i] = grants[--n_grants];
		} else {
			i++;
		}
	}
	for (int i = 0; i < n_requests;) {
		if (requests[i].app == app)
			requests[i] = requests[--n_requests];
		else
			i++;
	}
	if (!ended(app)) {
		struct atl_app **grown = realloc(ended_apps, (n_ended_apps + 1) * sizeof(*grown));
		if (!grown)
			abort();
		ended_apps = grown;
		ended_apps[n_ended_apps++] = app;
	}
	pthread_mutex_unlock(&lock);
	for (int i = 0; i < n_tokens; i++)
		release(tokens[i]);
	free(tokens);
}
