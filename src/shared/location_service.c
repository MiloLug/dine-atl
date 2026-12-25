/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from frameworks/base
 * services/core/java/com/android/server/LocationManagerService.java and
 * location/java/android/location/Location.java at android-security-10.0.0_r75, Apache License 2.0;
 * see licensing/AOSP.md.
 */
#include <math.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#include "device_hooks.h"
#include "location_service.h"
#include "upcall.h"

struct location_request {
	struct location_request *next;
	struct atl_app *app;
	uint32_t providers;
	int64_t interval_ms;
	float distance_m;
	bool single;
	void (*signal)(void *owner);
	void (*release)(void *owner);
	void *owner;
	bool ended;    // its app ended: runs nothing, gets nothing
	bool released; // release ran
	bool stalled;  // a post failed: keeps nothing
	bool spent;    // a single request after its fix: runs nothing, gets nothing more
	bool withheld; // runs nothing, gets no fix; its filter still advances last
	bool pending;  // signalled since the last take
	bool has_fix, changed;
	int fix_index;
	struct device_location_fix fix;
	bool has_last;
	struct device_location_fix last; // the last fix it accepted, AOSP's mLastFixBroadcast
};

// orders the backend's start and stop as their intervals were computed; taken before lock
static pthread_mutex_t hardware_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct location_request *requests;
static int64_t *running; // the interval each provider runs at, -1: stopped; by index
static int n_running;
// never shrinks; a pointer here names its ended app only because no atl_app is ever freed
static struct atl_app **ended_apps;
static int n_ended_apps;

struct change {
	int index;
	int64_t interval_ms; // -1: stop
};

static bool on(const struct location_request *request, int index)
{
	return !request->ended && !request->spent && index < 32 && request->providers & 1u << index;
}

static bool runs(const struct location_request *request, int index)
{
	return !request->withheld && on(request, index);
}

// under lock: the provider's new interval, if it changes
static bool update_stream(int index, struct change *change)
{
	/* Copyright (C) 2007 The Android Open Source Project: applyRequirementsLocked's interval */
	int64_t interval = -1;
	for (struct location_request *request = requests; request; request = request->next) {
		if (runs(request, index) && (interval < 0 || request->interval_ms < interval))
			interval = request->interval_ms;
	}
	if (index >= n_running) {
		int64_t *grown = realloc(running, (index + 1) * sizeof(*running));
		if (!grown)
			abort();
		for (int i = n_running; i <= index; i++)
			grown[i] = -1;
		running = grown;
		n_running = index + 1;
	}
	if (running[index] == interval)
		return false;
	running[index] = interval;
	*change = (struct change){index, interval};
	return true;
}

// under lock: the changes of the providers of mask
static int update_streams(uint32_t mask, struct change changes[32])
{
	int n = 0;
	for (int index = 0; index < 32; index++) {
		if (mask & 1u << index)
			n += update_stream(index, &changes[n]);
	}
	return n;
}

// under hardware_lock, not lock
static void apply(const struct change *changes, int n)
{
	for (int i = 0; i < n; i++) {
		if (changes[i].interval_ms < 0)
			atl_device_location_stop(changes[i].index);
		else
			atl_device_location_start(changes[i].index, changes[i].interval_ms);
	}
}

struct location_request *location_service_request(struct atl_app *app, uint32_t providers,
                                                  int64_t interval_ms, float distance_m, bool single,
                                                  bool withheld, void (*signal)(void *owner),
                                                  void (*release)(void *owner), void *owner)
{
	// the list before lock: the hooks' lock is never taken inside the service's
	const struct device_location_provider *list;
	int n_providers = atl_device_location_providers(&list);
	if (n_providers < 32 && providers >> n_providers)
		return NULL;
	struct location_request *request = calloc(1, sizeof(*request));
	if (!request)
		abort();
	*request = (struct location_request){
		.app = app,
		.providers = providers,
		.interval_ms = interval_ms,
		.distance_m = distance_m,
		.single = single,
		.withheld = withheld,
		.signal = signal,
		.release = release,
		.owner = owner,
	};
	pthread_mutex_lock(&hardware_lock);
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_ended_apps; i++)
		request->ended |= app && ended_apps[i] == app;
	request->next = requests;
	requests = request;
	struct change changes[32];
	int n = update_streams(providers, changes);
	pthread_mutex_unlock(&lock);
	apply(changes, n);
	pthread_mutex_unlock(&hardware_lock);
	return request;
}

/* Copyright (C) 2007 The Android Open Source Project: Location.computeDistanceAndBearing's distance
 * (NGS's inverse formula, section 4), in m */
static float distance_between(double lat1, double lon1, double lat2, double lon2)
{
	int MAXITERS = 20;
	// Convert lat/long to radians
	lat1 *= M_PI / 180.0;
	lat2 *= M_PI / 180.0;
	lon1 *= M_PI / 180.0;
	lon2 *= M_PI / 180.0;

	double a = 6378137.0;    // WGS84 major axis
	double b = 6356752.3142; // WGS84 semi-major axis
	double f = (a - b) / a;
	double aSqMinusBSqOverBSq = (a * a - b * b) / (b * b);

	double L = lon2 - lon1;
	double A = 0.0;
	double U1 = atan((1.0 - f) * tan(lat1));
	double U2 = atan((1.0 - f) * tan(lat2));

	double cosU1 = cos(U1);
	double cosU2 = cos(U2);
	double sinU1 = sin(U1);
	double sinU2 = sin(U2);
	double cosU1cosU2 = cosU1 * cosU2;
	double sinU1sinU2 = sinU1 * sinU2;

	double sigma = 0.0;
	double deltaSigma = 0.0;
	double cosSqAlpha = 0.0;
	double cos2SM = 0.0;
	double cosSigma = 0.0;
	double sinSigma = 0.0;
	double cosLambda = 0.0;
	double sinLambda = 0.0;

	double lambda = L; // initial guess
	for (int iter = 0; iter < MAXITERS; iter++) {
		double lambdaOrig = lambda;
		cosLambda = cos(lambda);
		sinLambda = sin(lambda);
		double t1 = cosU2 * sinLambda;
		double t2 = cosU1 * sinU2 - sinU1 * cosU2 * cosLambda;
		double sinSqSigma = t1 * t1 + t2 * t2; // (14)
		sinSigma = sqrt(sinSqSigma);
		cosSigma = sinU1sinU2 + cosU1cosU2 * cosLambda; // (15)
		sigma = atan2(sinSigma, cosSigma);              // (16)
		double sinAlpha = (sinSigma == 0) ? 0.0 : cosU1cosU2 * sinLambda / sinSigma; // (17)
		cosSqAlpha = 1.0 - sinAlpha * sinAlpha;
		cos2SM = (cosSqAlpha == 0) ? 0.0 : cosSigma - 2.0 * sinU1sinU2 / cosSqAlpha; // (18)

		double uSquared = cosSqAlpha * aSqMinusBSqOverBSq; // defn
		A = 1 + (uSquared / 16384.0) * // (3)
		            (4096.0 + uSquared * (-768 + uSquared * (320.0 - 175.0 * uSquared)));
		double B = (uSquared / 1024.0) * // (4)
		           (256.0 + uSquared * (-128.0 + uSquared * (74.0 - 47.0 * uSquared)));
		double C = (f / 16.0) * cosSqAlpha * (4.0 + f * (4.0 - 3.0 * cosSqAlpha)); // (10)
		double cos2SMSq = cos2SM * cos2SM;
		deltaSigma = B * sinSigma * // (6)
		             (cos2SM + (B / 4.0) *
		                           (cosSigma * (-1.0 + 2.0 * cos2SMSq) -
		                            (B / 6.0) * cos2SM * (-3.0 + 4.0 * sinSigma * sinSigma) * (-3.0 + 4.0 * cos2SMSq)));

		lambda = L + (1.0 - C) * f * sinAlpha *
		                 (sigma + C * sinSigma * (cos2SM + C * cosSigma * (-1.0 + 2.0 * cos2SM * cos2SM))); // (11)

		double delta = (lambda - lambdaOrig) / lambda;
		if (fabs(delta) < 1.0e-12) {
			break;
		}
	}

	return (float)(b * A * (sigma - deltaSigma));
}

#define MAX_PROVIDER_SCHEDULING_JITTER_MS 100

/* Copyright (C) 2007 The Android Open Source Project: shouldBroadcastSafeLocked, after the first
 * fix; the number of updates is the single request's spent flag, and no request expires */
static bool should_broadcast(const struct device_location_fix *loc, const struct device_location_fix *lastLoc,
                             const struct location_request *record)
{
	// Check whether sufficient time has passed
	int64_t minTime = record->interval_ms;
	int64_t delta = (loc->elapsed_ns - lastLoc->elapsed_ns) / 1000000;
	if (delta < minTime - MAX_PROVIDER_SCHEDULING_JITTER_MS) {
		return false;
	}

	// Check whether sufficient distance has been traveled
	double minDistance = record->distance_m;
	if (minDistance > 0.0) {
		if (distance_between(loc->latitude, loc->longitude, lastLoc->latitude, lastLoc->longitude) <= minDistance) {
			return false;
		}
	}
	return true;
}

// under lock
static void wake(struct location_request *request)
{
	if (!request->pending) {
		request->pending = true;
		request->signal(request->owner);
	}
}

void atl_upcall_location_fix(int index, const struct device_location_fix *fix)
{
	/* Copyright (C) 2007 The Android Open Source Project: handleLocationChangedLocked's drop of an
	 * incomplete location (Location.isComplete) */
	if (!(fix->has & DEVICE_FIX_ACCURACY) || !fix->time_ms || !fix->elapsed_ns)
		return;
	pthread_mutex_lock(&lock);
	for (struct location_request *request = requests; request; request = request->next) {
		if (request->ended || request->stalled || request->spent)
			continue;
		if (request->providers != LOCATION_SERVICE_PASSIVE && !on(request, index))
			continue;
		// the hosts send one fix as every running provider's: a fused or passive request takes it once
		if (request->has_last && request->last.elapsed_ns == fix->elapsed_ns)
			continue;
		if (request->has_last && !should_broadcast(fix, &request->last, request))
			continue;
		request->last = *fix;
		request->has_last = true;
		/* Copyright (C) 2007 The Android Open Source Project: handleLocationChangedLocked sets
		 * mLastFixBroadcast before its app-op check, and a denied op counts no update */
		if (request->withheld)
			continue;
		request->fix = *fix;
		request->fix_index = index;
		request->has_fix = true;
		request->spent = request->single;
		wake(request);
	}
	pthread_mutex_unlock(&lock);
}

void atl_upcall_location_changed(void)
{
	pthread_mutex_lock(&lock);
	for (struct location_request *request = requests; request; request = request->next) {
		if (request->ended || request->stalled || request->spent)
			continue;
		request->changed = true;
		wake(request);
	}
	pthread_mutex_unlock(&lock);
}

int location_service_take(struct location_request *request, int *index, struct device_location_fix *fix)
{
	pthread_mutex_lock(&hardware_lock);
	pthread_mutex_lock(&lock);
	request->pending = false;
	int got = 0;
	if (request->has_fix) {
		*index = request->fix_index;
		*fix = request->fix;
		request->has_fix = false;
		got |= LOCATION_TAKE_FIX;
	}
	if (request->changed) {
		request->changed = false;
		got |= LOCATION_TAKE_CHANGED;
	}
	// AOSP disposes a record once its updates are used up and applies the requirements at once
	struct change changes[32];
	int n = request->spent ? update_streams(request->providers, changes) : 0;
	pthread_mutex_unlock(&lock);
	apply(changes, n);
	pthread_mutex_unlock(&hardware_lock);
	return got;
}

void location_service_withhold(struct location_request *request, bool withheld)
{
	pthread_mutex_lock(&hardware_lock);
	pthread_mutex_lock(&lock);
	int n = 0;
	struct change changes[32];
	if (!request->ended && request->withheld != withheld) {
		request->withheld = withheld;
		if (withheld && request->has_fix) {
			request->has_fix = false;
			request->spent = false;
		}
		n = update_streams(request->providers, changes);
	}
	pthread_mutex_unlock(&lock);
	apply(changes, n);
	pthread_mutex_unlock(&hardware_lock);
}

void location_service_post_failed(struct location_request *request)
{
	pthread_mutex_lock(&lock);
	request->stalled = true;
	request->has_fix = false;
	request->changed = false;
	pthread_mutex_unlock(&lock);
}

void location_service_free(struct location_request *request)
{
	pthread_mutex_lock(&hardware_lock);
	pthread_mutex_lock(&lock);
	for (struct location_request **link = &requests; *link; link = &(*link)->next) {
		if (*link == request) {
			*link = request->next;
			break;
		}
	}
	struct change changes[32];
	int n = update_streams(request->providers, changes);
	bool release = !request->released;
	request->released = true;
	pthread_mutex_unlock(&lock);
	apply(changes, n);
	pthread_mutex_unlock(&hardware_lock);
	if (release)
		request->release(request->owner);
	free(request);
}

void location_service_app_end(struct atl_app *app)
{
	pthread_mutex_lock(&hardware_lock);
	pthread_mutex_lock(&lock);
	struct atl_app **grown = realloc(ended_apps, (n_ended_apps + 1) * sizeof(*grown));
	if (!grown)
		abort();
	ended_apps = grown;
	ended_apps[n_ended_apps++] = app;
	int n_owners = 0;
	for (struct location_request *request = requests; request; request = request->next)
		n_owners += request->app == app;
	// a request's free may follow the unlock at once, so its release is copied out before
	struct owner {
		void (*release)(void *owner);
		void *owner;
	} *owners = calloc(n_owners ?: 1, sizeof(*owners));
	if (!owners)
		abort();
	n_owners = 0;
	uint32_t mask = 0;
	for (struct location_request **link = &requests; *link;) {
		struct location_request *request = *link;
		if (request->app != app) {
			link = &request->next;
			continue;
		}
		*link = request->next; // its free finds it off the list
		mask |= request->providers;
		request->ended = true;
		request->has_fix = false;
		request->changed = false;
		if (!request->released) {
			request->released = true;
			owners[n_owners++] = (struct owner){request->release, request->owner};
		}
	}
	struct change changes[32];
	int n = update_streams(mask, changes);
	pthread_mutex_unlock(&lock);
	apply(changes, n);
	pthread_mutex_unlock(&hardware_lock);
	for (int i = 0; i < n_owners; i++)
		owners[i].release(owners[i].owner);
	free(owners);
}
