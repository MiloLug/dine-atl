/* SPDX-License-Identifier: MIT */
/* The location service on a fake backend of two providers: each runs at the smallest interval of
 * the requests on it, a replacement keeping it running; passive and fused requests; AOSP's first fix,
 * minimum time with its jitter and minimum distance; a joiner's first fix; a single request's
 * provider stopped once its fix is taken; the newest fix, one signal until a take; the change flag;
 * incomplete fixes; a failed post; app end and free releasing each request once; a backend that
 * sends a fix inside its start; withheld requests (AOSP's app op). */

#include <stdio.h>
#include <unistd.h>

#include "src/shared/location_service.h"
#include "src/shared/upcall.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

enum { GPS, NETWORK };
static const struct device_location_provider list[] = {{.name = "gps"}, {.name = "network"}};
static int64_t running[] = {-1, -1}; // the interval each provider runs at, -1: stopped
static int starts, stops;
static bool fix_in_start;

static void send(int index, double latitude, int64_t ms);

int device_location_providers(const struct device_location_provider **providers)
{
	*providers = list;
	return 2;
}

void device_location_start(int index, int64_t interval_ms)
{
	running[index] = interval_ms;
	starts++;
	if (fix_in_start)
		send(index, 0, 1);
}

void device_location_stop(int index)
{
	running[index] = -1;
	stops++;
}

struct owner {
	int signals, releases;
};

static void signal_owner(void *owner)
{
	((struct owner *)owner)->signals++;
}

static void release_owner(void *owner)
{
	((struct owner *)owner)->releases++;
}

static struct device_location_fix at(double latitude, int64_t ms)
{
	return (struct device_location_fix){
		.latitude = latitude,
		.accuracy = 5,
		.has = DEVICE_FIX_ACCURACY,
		.time_ms = 1700000000000 + ms,
		.elapsed_ns = (1000 + ms) * 1000000,
	};
}

static void send(int index, double latitude, int64_t ms)
{
	struct device_location_fix fix = at(latitude, ms);
	atl_upcall_location_fix(index, &fix);
}

static int app_a, app_b, app_c;
#define APP_A ((struct atl_app *)&app_a)
#define APP_B ((struct atl_app *)&app_b)
#define APP_C ((struct atl_app *)&app_c)

static struct location_request *request_withheld(struct atl_app *app, uint32_t providers, int64_t interval_ms,
                                                 float distance_m, bool single, bool withheld, struct owner *owner)
{
	return location_service_request(app, providers, interval_ms, distance_m, single, withheld, signal_owner,
	                                release_owner, owner);
}

static struct location_request *request(struct atl_app *app, uint32_t providers, int64_t interval_ms,
                                        float distance_m, bool single, struct owner *owner)
{
	return request_withheld(app, providers, interval_ms, distance_m, single, false, owner);
}

static int taken_index;
static struct device_location_fix taken;

static int take(struct location_request *request)
{
	taken_index = -1;
	return location_service_take(request, &taken_index, &taken);
}

static void streams(void)
{
	struct owner a = {0}, b = {0}, c = {0};
	struct location_request *slow = request(APP_A, 1u << GPS, 5000, 0, false, &a);
	check(running[GPS] == 5000 && running[NETWORK] == -1, "a request runs its provider at its interval");
	struct location_request *fast = request(APP_B, 1u << GPS, 1000, 0, false, &b);
	check(running[GPS] == 1000, "the smallest interval of every app's requests");
	struct owner later = {0};
	struct location_request *slower = request(APP_B, 1u << GPS, 10000, 0, false, &later);
	check(running[GPS] == 1000, "a slower request made later changes nothing");
	location_service_free(slower);
	location_service_free(fast);
	check(running[GPS] == 5000 && b.releases == 1, "a free gives the provider back to the others' interval");
	int before = stops;
	struct location_request *replacement = request(APP_A, 1u << GPS, 2000, 0, false, &c);
	location_service_free(slow);
	check(running[GPS] == 2000 && stops == before, "a replacement made before the free keeps the provider running");
	location_service_free(replacement);
	check(running[GPS] == -1 && stops == before + 1 && a.releases == 1 && c.releases == 1,
	      "the last free stops it; each request released once");
	check(request(APP_A, 1u << 2, 0, 0, false, &a) == NULL, "a bit outside the list: no request");
}

static void passive_and_fused(void)
{
	struct owner p = {0}, g = {0}, n = {0}, f = {0};
	int before = starts;
	struct location_request *passive = request(APP_A, LOCATION_SERVICE_PASSIVE, 0, 0, false, &p);
	check(starts == before && running[GPS] == -1 && running[NETWORK] == -1, "a passive request runs nothing");
	struct location_request *gps = request(APP_B, 1u << GPS, 0, 0, false, &g);
	struct location_request *network = request(APP_B, 1u << NETWORK, 0, 0, false, &n);
	struct location_request *fused = request(APP_A, 1u << GPS | 1u << NETWORK, 0, 0, false, &f);
	send(GPS, 1, 100);
	send(NETWORK, 1, 100); // the host's one fix under each running provider
	check(take(passive) == LOCATION_TAKE_FIX && taken_index == GPS && take(passive) == 0 && p.signals == 1,
	      "passive: the host's fix once, under the first provider that sent it");
	check(take(fused) == LOCATION_TAKE_FIX && taken_index == GPS && take(fused) == 0 && f.signals == 1,
	      "fused: the same");
	check(take(gps) == LOCATION_TAKE_FIX && taken_index == GPS && take(network) == LOCATION_TAKE_FIX
	              && taken_index == NETWORK,
	      "each provider's own requests get it");
	send(NETWORK, 2, 200);
	check(take(passive) == LOCATION_TAKE_FIX && taken_index == NETWORK && taken.latitude == 2,
	      "passive: another provider's next fix");
	location_service_free(gps);
	location_service_free(network);
	check(running[GPS] == 0 && running[NETWORK] == 0, "a fused request runs both its providers");
	location_service_free(fused);
	location_service_free(passive);
	check(running[GPS] == -1 && running[NETWORK] == -1, "and stops them at its free");
}

static void filters(void)
{
	struct owner t = {0}, d = {0}, j = {0};
	struct location_request *timed = request(APP_A, 1u << GPS, 1000, 0, false, &t);
	send(GPS, 0, 10000);
	check(take(timed) == LOCATION_TAKE_FIX, "the first fix always");
	send(GPS, 0, 10899);
	check(take(timed) == 0, "a fix before the interval less AOSP's 100 ms jitter: dropped");
	send(GPS, 0, 10900);
	check(take(timed) == LOCATION_TAKE_FIX && taken.elapsed_ns == at(0, 10900).elapsed_ns,
	      "at the interval less the jitter: delivered");
	int before = starts;
	struct location_request *joiner = request(APP_B, 1u << GPS, 1000, 0, false, &j);
	check(starts == before, "a joiner at the same interval changes nothing on the host");
	send(GPS, 0, 11900);
	check(take(joiner) == LOCATION_TAKE_FIX && take(timed) == LOCATION_TAKE_FIX,
	      "the host's next fix: the joiner's first and the other's next");
	location_service_free(joiner);
	location_service_free(timed);

	// 1 degree of latitude at the equator: AOSP's Location.distanceBetween gives 110574.390625f
	struct location_request *far = request(APP_A, 1u << GPS, 0, 110574.390625f, false, &d);
	send(GPS, 0, 20000);
	check(take(far) == LOCATION_TAKE_FIX, "a distance request's first fix");
	send(GPS, 1, 21000);
	check(take(far) == 0, "a fix at exactly the minimum distance: dropped");
	send(GPS, 1.001, 22000);
	check(take(far) == LOCATION_TAKE_FIX && taken.latitude == 1.001, "past it: delivered");
	location_service_free(far);
}

static void single_and_pending(void)
{
	struct owner s = {0}, r = {0};
	struct location_request *single = request(APP_A, 1u << NETWORK, 0, 0, true, &s);
	check(running[NETWORK] == 0, "a single request runs its provider");
	send(NETWORK, 1, 30000);
	send(NETWORK, 2, 31000);
	check(s.signals == 1 && running[NETWORK] == 0, "a single request takes one fix; the provider runs until its take");
	check(take(single) == LOCATION_TAKE_FIX && taken.latitude == 1, "its one fix");
	check(running[NETWORK] == -1, "the take stops its provider (AOSP disposes the record)");
	atl_upcall_location_changed();
	check(take(single) == 0 && s.signals == 1, "a spent request gets nothing more");
	location_service_free(single);
	check(running[NETWORK] == -1 && s.releases == 1, "its free changes nothing on the host");

	struct location_request *newest = request(APP_A, 1u << GPS, 0, 0, false, &r);
	send(GPS, 1, 40000);
	send(GPS, 2, 41000);
	check(r.signals == 1, "one signal until a take");
	check(take(newest) == LOCATION_TAKE_FIX && taken.latitude == 2, "the newest fix wins");
	send(GPS, 3, 42000);
	check(r.signals == 2, "the next fix signals again");
	struct device_location_fix incomplete = at(4, 43000);
	incomplete.has = 0;
	atl_upcall_location_fix(GPS, &incomplete);
	incomplete = at(4, 43000);
	incomplete.time_ms = 0;
	atl_upcall_location_fix(GPS, &incomplete);
	incomplete = at(4, 43000);
	incomplete.elapsed_ns = 0;
	atl_upcall_location_fix(GPS, &incomplete);
	check(take(newest) == LOCATION_TAKE_FIX && taken.latitude == 3,
	      "fixes without accuracy, time or elapsed time are dropped (AOSP's isComplete)");
	atl_upcall_location_changed();
	check(take(newest) == LOCATION_TAKE_CHANGED && r.signals == 3, "a change flags the request");
	send(GPS, 5, 44000);
	location_service_post_failed(newest);
	send(GPS, 6, 45000);
	atl_upcall_location_changed();
	check(take(newest) == 0 && r.signals == 4, "a failed post: the request keeps nothing more");
	location_service_free(newest);
}

static void app_end(void)
{
	struct owner a = {0}, b = {0}, c = {0}, late = {0};
	struct location_request *gps = request(APP_A, 1u << GPS, 1000, 0, false, &a);
	struct location_request *network = request(APP_A, 1u << NETWORK, 1000, 0, false, &b);
	struct location_request *other = request(APP_B, 1u << GPS, 5000, 0, false, &c);
	send(GPS, 1, 50000);
	location_service_app_end(APP_A);
	check(a.releases == 1 && b.releases == 1 && c.releases == 0, "the app's end releases its requests");
	check(running[GPS] == 5000 && running[NETWORK] == -1, "and gives their providers back");
	send(GPS, 2, 60000);
	atl_upcall_location_changed();
	check(take(gps) == 0 && a.signals == 1, "an ended request keeps and gets nothing");
	check(take(other) == (LOCATION_TAKE_FIX | LOCATION_TAKE_CHANGED) && taken.latitude == 2,
	      "the other app's request runs on");
	location_service_free(gps);
	location_service_free(network);
	check(a.releases == 1 && b.releases == 1, "a free after the end releases nothing more");
	struct location_request *after = request(APP_A, 1u << GPS, 10, 0, false, &late);
	check(running[GPS] == 5000, "a request of an ended app runs nothing");
	send(GPS, 3, 70000);
	check(late.signals == 0, "and gets nothing");
	location_service_free(after);
	check(late.releases == 1, "its free releases it");
	location_service_free(other);
	check(running[GPS] == -1, "every provider stopped");
}

static void backend_sends_in_start(void)
{
	struct owner o = {0};
	fix_in_start = true;
	struct location_request *eager = request(APP_B, 1u << GPS, 0, 0, false, &o);
	fix_in_start = false;
	check(o.signals == 1, "a fix the backend sends inside its start reaches the request (no lock held)");
	location_service_free(eager);
}

static void withheld(void) // after app_end: APP_A has ended
{
	struct owner w = {0}, o = {0}, s = {0};
	int before = starts;
	struct location_request *held = request_withheld(APP_C, 1u << GPS, 1000, 0, true, true, &w);
	check(starts == before && running[GPS] == -1, "a request made withheld runs no provider");
	struct location_request *other = request(APP_B, 1u << GPS, 5000, 0, false, &o);
	send(GPS, 1, 100000);
	check(w.signals == 0 && take(held) == 0, "a withheld request gets no fix");
	location_service_withhold(held, false);
	check(running[GPS] == 1000, "allowed again, it runs its provider");
	send(GPS, 2, 100500);
	check(take(held) == 0, "the fix it was withheld counts as its last: the next one within its interval is dropped");
	send(GPS, 3, 101000);
	check(take(held) == LOCATION_TAKE_FIX && taken.latitude == 3, "a single request kept its one fix while withheld");
	check(running[GPS] == 5000, "and its take disposes it");
	location_service_withhold(held, true); // spent: a no-op on the streams
	location_service_free(held);

	struct location_request *running_one = request(APP_C, 1u << NETWORK, 0, 0, false, &s);
	check(running[NETWORK] == 0, "a request runs its provider");
	location_service_withhold(running_one, true);
	check(running[NETWORK] == -1, "withheld, it stops the provider only it ran");
	atl_upcall_location_changed();
	check(take(running_one) == LOCATION_TAKE_CHANGED, "a withheld request still gets changes");
	location_service_free(running_one);

	struct owner u = {0};
	struct location_request *single = request(APP_C, 1u << NETWORK, 0, 0, true, &u);
	send(NETWORK, 4, 110000);
	location_service_withhold(single, true);
	check(take(single) == 0, "withholding drops a fix not yet taken");
	location_service_withhold(single, false);
	check(running[NETWORK] == 0, "which the single request didn't spend: it runs its provider again");
	send(NETWORK, 5, 111000);
	check(take(single) == LOCATION_TAKE_FIX && taken.latitude == 5, "and gets its fix");
	location_service_free(single);
	location_service_free(other);
	check(running[GPS] == -1 && running[NETWORK] == -1, "every provider stopped");
}

int main(void)
{
	alarm(30);
	streams();
	passive_and_fused();
	filters();
	single_and_pending();
	app_end();
	backend_sends_in_start();
	withheld();
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
