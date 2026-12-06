#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "picked_files.h"

struct grant {
	uint64_t id;
	struct atl_app *app;
	char *path;
	int modes;
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct grant *grants; // under lock, as the rest
static int n_grants, cap_grants;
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

uint64_t picked_files_grant(struct atl_app *app, const char *path, int modes)
{
	char *copy = strdup(path);
	if (!copy)
		abort();
	pthread_mutex_lock(&lock);
	uint64_t id = 0;
	if (app && !ended(app)) {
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
		grants[n_grants++] = (struct grant){id, app, copy, modes};
	}
	pthread_mutex_unlock(&lock);
	if (!id)
		free(copy);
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

void picked_files_app_end(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_grants;) {
		if (grants[i].app == app) {
			free(grants[i].path);
			grants[i] = grants[--n_grants];
		} else {
			i++;
		}
	}
	if (!ended(app)) {
		struct atl_app **grown = realloc(ended_apps, (n_ended_apps + 1) * sizeof(*grown));
		if (!grown)
			abort();
		ended_apps = grown;
		ended_apps[n_ended_apps++] = app;
	}
	pthread_mutex_unlock(&lock);
}
