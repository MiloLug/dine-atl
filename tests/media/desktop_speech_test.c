/* SPDX-License-Identifier: MIT */
/* The desktop's speech against a fake speech-dispatcher in this process, over SSIP on a loopback
 * port; never the machine's daemon, no sound: the open with its voices (a variant's left out), a
 * daemon that doesn't answer or has only its dummy module, an utterance's parameters and events, an
 * event that comes before the message's id, a stop whose late events aren't the next utterance's, a
 * daemon that dies while it speaks, and a close that cancels first. */

#include <arpa/inet.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

#include "src/shared/upcall.h"
#include "src/slots/media.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static int64_t now_ms(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

static void sleep_ms(int ms)
{
	struct timespec ts = {ms / 1000, (ms % 1000) * 1000000L};
	nanosleep(&ts, NULL);
}

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER; // for all below
static bool mute, dummy, early;
static atomic_int peer = -1; // the last connection
static atomic_int message = 40;
static char commands[8192];
static char events[1024];
static atomic_int left;

void atl_upcall_media_speech(void *owner, uint64_t utterance, enum media_speech_event event)
{
	static const char *const NAMES[] = {"started", "done", "failed"};
	pthread_mutex_lock(&lock);
	size_t at = strlen(events);
	snprintf(events + at, sizeof(events) - at, "%s %s %d\n", (char *)owner, NAMES[event], (int)utterance);
	pthread_mutex_unlock(&lock);
}

static void answer(int fd, const char *text)
{
	send(fd, text, strlen(text), MSG_NOSIGNAL);
}

static void event(int fd, int code, int id, const char *name)
{
	char text[128];
	snprintf(text, sizeof(text), "%d-%d\r\n%d-7\r\n%d %s\r\n", code, id, code, code, name);
	answer(fd, text);
}

// one client: a line per command, a SPEAK's text up to a "." between two CR LF
static void *serve(void *arg)
{
	int fd = (int)(intptr_t)arg;
	FILE *in = fdopen(dup(fd), "r");
	char line[4096];
	bool text = false, framed = false;
	while (fgets(line, sizeof(line), in)) {
		bool last = framed && !strcmp(line, ".\r\n");
		framed = strstr(line, "\r\n") != NULL;
		line[strcspn(line, "\r\n")] = '\0';
		pthread_mutex_lock(&lock);
		bool is_mute = mute, is_dummy = dummy, is_early = early;
		if (!is_mute) {
			size_t at = strlen(commands);
			snprintf(commands + at, sizeof(commands) - at, "%s\n", line);
		}
		pthread_mutex_unlock(&lock);
		if (is_mute)
			continue;
		if (text) {
			if (!last)
				continue;
			text = false;
			pthread_mutex_lock(&lock);
			int id = ++message;
			pthread_mutex_unlock(&lock);
			if (is_early)
				event(fd, 701, id, "BEGIN");
			char reply[64];
			snprintf(reply, sizeof(reply), "225-%d\r\n225 OK MESSAGE QUEUED\r\n", id);
			answer(fd, reply);
		} else if (!strcasecmp(line, "SPEAK")) {
			text = framed = true;
			answer(fd, "230 OK RECEIVING DATA\r\n");
		} else if (!strcmp(line, "HISTORY GET CLIENT_ID")) {
			answer(fd, "245-7\r\n245 OK CLIENT ID SENT\r\n");
		} else if (!strcmp(line, "GET OUTPUT_MODULE")) {
			answer(fd, is_dummy ? "251-dummy\r\n251 OK GET RETURNED\r\n" : "251-espeak-ng\r\n251 OK GET RETURNED\r\n");
		} else if (!strcmp(line, "LIST SYNTHESIS_VOICES")) {
			answer(fd, "249-English\ten-US\tnone\r\n249-English+Adam\ten-US\tAdam\r\n249-English two\ten-US\tnone\r\n"
			           "249-German\tde\tnone\r\n249 OK VOICE LIST SENT\r\n");
		} else {
			answer(fd, "200 OK\r\n");
		}
	}
	fclose(in);
	left++;
	return NULL;
}

static void *listen_on(void *arg)
{
	int server = (int)(intptr_t)arg;
	for (;;) {
		int fd = accept(server, NULL, NULL);
		if (fd < 0)
			return NULL;
		pthread_mutex_lock(&lock);
		peer = fd;
		pthread_mutex_unlock(&lock);
		pthread_t thread;
		pthread_create(&thread, NULL, serve, (void *)(intptr_t)fd);
		pthread_detach(thread);
	}
}

static void start_daemon(void)
{
	int server = socket(AF_INET, SOCK_STREAM, 0);
	struct sockaddr_in address = {.sin_family = AF_INET, .sin_addr.s_addr = htonl(INADDR_LOOPBACK)};
	socklen_t size = sizeof(address);
	if (bind(server, (struct sockaddr *)&address, size) || listen(server, 8) || getsockname(server, (struct sockaddr *)&address, &size)) {
		perror("loopback");
		exit(1);
	}
	char where[64];
	snprintf(where, sizeof(where), "inet_socket:127.0.0.1:%d", ntohs(address.sin_port));
	setenv("SPEECHD_ADDRESS", where, 1);
	setenv("SPEECHD_CMD", "/bin/false", 1); // no autospawn of the machine's
	pthread_t thread;
	pthread_create(&thread, NULL, listen_on, (void *)(intptr_t)server);
	pthread_detach(thread);
}

static void set(bool *flag, bool value)
{
	pthread_mutex_lock(&lock);
	*flag = value;
	pthread_mutex_unlock(&lock);
}

static bool holds(const char *text, const char *part)
{
	pthread_mutex_lock(&lock);
	bool found = strstr(text, part) != NULL;
	pthread_mutex_unlock(&lock);
	return found;
}

static void clear(char *text)
{
	pthread_mutex_lock(&lock);
	text[0] = '\0';
	pthread_mutex_unlock(&lock);
}

static bool events_are(const char *want)
{
	pthread_mutex_lock(&lock);
	bool are = !strcmp(events, want);
	pthread_mutex_unlock(&lock);
	return are;
}

static void expect(const char *want, const char *what)
{
	int64_t until = now_ms() + 5000;
	while (!events_are(want) && now_ms() < until)
		sleep_ms(1);
	bool ok = events_are(want);
	check(ok, what);
	if (!ok)
		printf("  got:\n%s", events);
	clear(events);
}

static void free_voices(struct media_speech_voice *voices, int n)
{
	for (int i = 0; i < n; i++) {
		free(voices[i].id);
		free(voices[i].language);
	}
	free(voices);
}

static const struct media_speech_params PLAIN = {"English", 100, 100, 1};

static void opens(void)
{
	struct media_speech_voice *voices = NULL;
	int n = 0;
	set(&mute, true);
	int64_t before = now_ms();
	check(!media_speech_open("m", &voices, &n), "a daemon that doesn't answer: no speech");
	int64_t took = now_ms() - before;
	check(took >= SPEECH_OPEN_MS - 50 && took < SPEECH_OPEN_MS + 1000, "after the wait for it");
	before = now_ms();
	check(!media_speech_open("m", &voices, &n) && now_ms() - before < SPEECH_OPEN_MS + 1000, "nor for the next try, which waits on the same one");
	set(&mute, false);
	pthread_mutex_lock(&lock);
	shutdown(peer, SHUT_RDWR); // lets the abandoned try go
	pthread_mutex_unlock(&lock);

	set(&dummy, true);
	check(!media_speech_open("d", &voices, &n), "a daemon with only its dummy module: no speech");
	set(&dummy, false);
}

static void speaks(void)
{
	struct media_speech_voice *voices = NULL;
	int n = 0;
	struct media_speech *speech = media_speech_open("s", &voices, &n);
	check(speech != NULL, "a daemon that answers");
	if (!speech)
		return;
	check(n == 3 && !strcmp(voices[0].id, "English") && !strcmp(voices[1].id, "English two") && !strcmp(voices[2].language, "de"),
	      "its voices but the variants");
	check(voices[0].preferred && !voices[1].preferred && voices[2].preferred, "a language's first is its own choice");
	free_voices(voices, n);

	clear(commands);
	struct media_speech_params params = {"German", 173, 50, 0.5f};
	check(media_speech_say(speech, 1, "Guten\n.\r\n.\r\nTag", &params), "says");
	check(holds(commands, "SET SELF SYNTHESIS_VOICE German\n") && holds(commands, "SET SELF RATE 50\n") && holds(commands, "SET SELF PITCH -100\n") && holds(commands, "SET SELF VOLUME 0\n"),
	      "with its voice, rate, pitch and volume");
	check(holds(commands, "SET SELF PRIORITY MESSAGE\n"), "behind the others' messages");
	check(holds(commands, "Guten\n.\n..\nTag\n"), "a line of one dot stays text");
	event(peer, 701, message, "BEGIN");
	event(peer, 702, message, "END");
	expect("s started 1\ns done 1\n", "its events");

	set(&early, true);
	media_speech_say(speech, 2, "early", &PLAIN);
	expect("s started 2\n", "a start that beats the id");
	set(&early, false);
	media_speech_stop(speech);
	check(holds(commands, "CANCEL SELF\n"), "a stop cancels");
	int stopped = message;
	media_speech_say(speech, 3, "next", &PLAIN);
	event(peer, 703, stopped, "CANCELED");
	event(peer, 701, message, "BEGIN");
	expect("s started 3\n", "the stopped one's late event isn't the next one's");
	event(peer, 703, message, "CANCELED");
	expect("s failed 3\n", "another client's cancel");

	check(media_speech_alive(speech), "alive");
	media_speech_say(speech, 4, "dies", &PLAIN);
	event(peer, 701, message, "BEGIN");
	expect("s started 4\n", "speaks");
	pthread_mutex_lock(&lock);
	shutdown(peer, SHUT_RDWR);
	pthread_mutex_unlock(&lock);
	int64_t until = now_ms() + 5000;
	while (media_speech_alive(speech) && now_ms() < until)
		sleep_ms(1);
	check(!media_speech_alive(speech), "a daemon that died isn't");
	check(!media_speech_say(speech, 5, "no", &PLAIN), "and says nothing");
	media_speech_close(speech);
	clear(events);

	speech = media_speech_open("t", &voices, &n);
	check(speech != NULL, "a new one");
	if (!speech)
		return;
	free_voices(voices, n);
	media_speech_say(speech, 6, "long", &PLAIN);
	clear(commands);
	int gone = left;
	media_speech_close(speech);
	until = now_ms() + 5000;
	while (left == gone && now_ms() < until)
		sleep_ms(1);
	check(left > gone && holds(commands, "CANCEL SELF\n"), "a close cancels what it says, then leaves");
}

int main(void)
{
	alarm(60);
	start_daemon();
	opens();
	speaks();
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
