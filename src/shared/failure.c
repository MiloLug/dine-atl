/* SPDX-License-Identifier: MIT */
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#include "src/api-impl-jni/util.h"

#include "failure.h"
#include "utf8.h"

#define REPORTS_KEPT 20
#define TEXT_MAX     (64 * 1024) // of a stack trace or a thread list: a longer one keeps both ends
#define SUMMARY_MAX  1000        // the line then goes out in one write, which nothing can split
#define PACKAGE_MAX  150         // in a report's name

enum language { ENGLISH, SPANISH, LANGUAGES };

static const struct {
	const char *id;
	const char *kind; // for the report and the log
	const char *title[LANGUAGES]; // %s: the app
	const char *message[LANGUAGES];
} texts[ATL_FAILURE_CODES] = {
	[ATL_FAILURE_EXCEPTION] = {
		"A01", "uncaught exception",
		{"%s has stopped", "%s se ha detenido"},
		{"The app closed because of an error.", "La aplicación se ha cerrado debido a un error."},
	},
	[ATL_FAILURE_OUT_OF_MEMORY] = {
		"A02", "out of memory",
		{"%s has stopped", "%s se ha detenido"},
		{"The app needed more memory than is available.", "La aplicación necesitaba más memoria de la disponible."},
	},
	[ATL_FAILURE_OWN_HANDLER] = {
		"A03", "the app's own crash handler ended it",
		{"%s has stopped", "%s se ha detenido"},
		{"The app closed itself after an error.", "La aplicación ha detectado un error y se ha cerrado."},
	},
	[ATL_FAILURE_JNI] = {
		"A04", "JNI misuse",
		{"%s has stopped", "%s se ha detenido"},
		{"The app closed because of an error in its native code.",
		 "La aplicación se ha cerrado debido a un error en su código nativo."},
	},
	[ATL_FAILURE_REFERENCES] = {
		"A05", "too many native references",
		{"%s has stopped", "%s se ha detenido"},
		{"The app closed because its native code used too many references.",
		 "La aplicación se ha cerrado porque su código nativo ha usado demasiadas referencias."},
	},
	[ATL_FAILURE_FINALIZER] = {
		"A06", "a finalizer over its limit",
		{"%s has stopped", "%s se ha detenido"},
		{"The app took too long to free resources it no longer uses.",
		 "La aplicación ha tardado demasiado en liberar recursos que ya no usa."},
	},
	[ATL_FAILURE_HUNG] = {
		"A07", "not responding, closed by the user",
		{"%s isn't responding", "%s no responde"},
		{"You can wait for the app or close it.", "Puedes esperar a que responda o cerrarla."},
	},
	[ATL_FAILURE_START_HUNG] = {
		"A08", "a start that never finished, closed by the user",
		{"%s isn't responding", "%s no responde"},
		{"The app hasn't finished starting. You can wait for it or close it.",
		 "La aplicación no ha terminado de abrirse. Puedes esperar o cerrarla."},
	},
	[ATL_FAILURE_NO_NATIVE_CODE] = {
		"A09", "native code that is missing or can't run here",
		{"%s has stopped", "%s se ha detenido"},
		{"The app needs native code that is missing or can't run on this device.",
		 "La aplicación necesita código nativo que falta o que no puede ejecutarse en este dispositivo."},
	},
	[ATL_FAILURE_NO_START] = {
		"A10", "couldn't be started",
		{"%s couldn't be started", "No se ha podido abrir %s"},
		{"The app's package can't be loaded.", "No se puede cargar el paquete de la aplicación."},
	},
	[ATL_FAILURE_NOT_OVER] = {
		"A11", "couldn't be started, its last run hasn't finished ending",
		{"%s couldn't be started", "No se ha podido abrir %s"},
		{"It was closed, but hasn't finished closing. Try again, or close Dine and open it again.",
		 "La aplicación se cerró, pero no ha terminado de cerrarse. Inténtalo de nuevo, o cierra Dine y vuelve a abrirlo."},
	},
	[ATL_FAILURE_VM_STUCK] = {
		"D01", "the whole VM is stuck",
		{"Dine isn't responding", "Dine no responde"},
		{"No app can continue. You can wait or quit Dine, which closes every app.",
		 "Ninguna aplicación puede continuar. Puedes esperar o salir de Dine; al salir se cierran todas las aplicaciones."},
	},
	[ATL_FAILURE_OUTSIDE_APPS] = {
		"D02", "an exception on a thread of no app",
		{"Error in Dine", "Error en Dine"},
		{"Something failed outside the apps. They may not work as they should.",
		 "Algo ha fallado fuera de las aplicaciones. Es posible que no funcionen correctamente."},
	},
	[ATL_FAILURE_NO_VM] = {
		"D03", "the VM can't be made",
		{"Dine can't run apps", "Dine no puede ejecutar aplicaciones"},
		{"Something Dine needs failed to start. Close Dine and open it again.",
		 "No se ha podido iniciar algo que Dine necesita. Cierra Dine y vuelve a abrirlo."},
	},
};

static const char *const labels[ATL_FAILURE_LABELS][LANGUAGES] = {
	[ATL_LABEL_CLOSE] = {"Close", "Cerrar"},
	[ATL_LABEL_WAIT] = {"Wait", "Esperar"},
	[ATL_LABEL_QUIT] = {"Quit Dine", "Salir de Dine"},
	[ATL_LABEL_DETAILS] = {"Details", "Detalles"},
	[ATL_LABEL_COPY] = {"Copy", "Copiar"},
	[ATL_LABEL_COPIED] = {"Copied", "Copiado"},
};

static enum language language_of(const char *name)
{
	bool spanish = name && (name[0] | 0x20) == 'e' && (name[1] | 0x20) == 's' &&
	               (!name[2] || strchr("-_.@", name[2])); // est is Estonian's three-letter code
	return spanish ? SPANISH : ENGLISH;
}

const char *atl_failure_id(enum atl_failure_code code)
{
	return texts[code].id;
}

// a cut can leave the first bytes of a character at the end
static void drop_cut_character(char *text)
{
	size_t end = strlen(text), start = end;
	while (start && (text[start - 1] & 0xC0) == 0x80)
		start--;
	if (!start)
		return;
	unsigned char lead = text[start - 1];
	size_t length = lead >= 0xF0 ? 4 : lead >= 0xE0 ? 3 : lead >= 0xC0 ? 2 : 1;
	if (end - (start - 1) < length)
		text[start - 1] = '\0';
}

void atl_failure_title(enum atl_failure_code code, const char *language, const char *app, char *title, size_t size)
{
	const char *text = texts[code].title[language_of(language)];
	const char *name = strstr(text, "%s");
	if (name)
		snprintf(title, size, "%.*s%s%s", (int)(name - text), text, app, name + 2);
	else
		snprintf(title, size, "%s", text);
	if (size)
		drop_cut_character(title);
}

const char *atl_failure_message(enum atl_failure_code code, const char *language)
{
	return texts[code].message[language_of(language)];
}

const char *atl_failure_label(enum atl_failure_label label, const char *language)
{
	return labels[label][language_of(language)];
}

/* A report is made when memory may be short: what it needs is reserved here, under the lock. */
static pthread_mutex_t report_lock = PTHREAD_MUTEX_INITIALIZER;
static struct {
	int fd;
	int error; // the first write's that failed
	size_t used;
	char bytes[4096];
} out;

static void flush(void)
{
	for (size_t done = 0; done < out.used && !out.error;) {
		ssize_t n = write(out.fd, out.bytes + done, out.used - done);
		if (n >= 0)
			done += n;
		else if (errno != EINTR)
			out.error = errno;
	}
	out.used = 0;
}

static void begin(int fd)
{
	out.fd = fd;
	out.error = 0;
	out.used = 0;
}

static void put(const char *ascii)
{
	for (; *ascii; ascii++) {
		if (out.used == sizeof(out.bytes))
			flush();
		out.bytes[out.used++] = *ascii;
	}
}

static bool breaks_line(uint32_t c)
{
	return c < 0x20 || (c >= 0x7F && c < 0xA0) || c == 0x2028 || c == 0x2029;
}

static void put_text(const char *text, size_t length, bool one_line)
{
	const unsigned char *in = (const unsigned char *)text, *end = in + length;
	while (in < end) {
		uint32_t c = utf8_next(&in);
		if (breaks_line(c) && (one_line || (c != '\n' && c != '\t')))
			c = ' ';
		if (sizeof(out.bytes) - out.used < UTF8_MAX_BYTES)
			flush();
		out.used = utf8_put(out.bytes + out.used, c) - out.bytes;
	}
}

static void put_line(const char *text)
{
	size_t length = text ? strlen(text) : 0;
	if (length)
		put_text(text, length < SUMMARY_MAX ? length : SUMMARY_MAX, true);
	else
		put("-");
}

static void put_field(const char *name, const char *value)
{
	put(name);
	put(": ");
	put_line(value);
	put("\n");
}

static void put_section(const char *title, const char *text)
{
	if (!text)
		return;
	put("\n");
	put(title);
	size_t length = strlen(text);
	if (length > TEXT_MAX) {
		const char *cut = text + TEXT_MAX / 2, *tail = text + length - TEXT_MAX / 2;
		while (cut > text && cut[-1] != '\n')
			cut--;
		if (cut == text) // one long line
			cut = text + TEXT_MAX / 2;
		const char *newline = strchr(tail, '\n');
		if (newline && newline[1])
			tail = newline + 1;
		put_text(text, cut - text, false);
		char note[64];
		snprintf(note, sizeof(note), "\n[%zu bytes left out]\n", (size_t)(tail - cut));
		put(note);
		put_text(tail, strlen(tail), false);
	} else {
		put_text(text, length, false);
	}
	put("\n");
}

static bool is_report(const char *name)
{
	size_t length = strlen(name);
	return name[0] >= '0' && name[0] <= '9' && length > 4 && !strcmp(name + length - 4, ".txt");
}

// the names sort by time
static int find_oldest(int dir, char *oldest, size_t size)
{
	int fd = openat(dir, ".", O_RDONLY | O_DIRECTORY | O_CLOEXEC);
	DIR *entries = fd < 0 ? NULL : fdopendir(fd);
	if (!entries) {
		if (fd >= 0)
			close(fd);
		return 0;
	}
	int count = 0;
	for (struct dirent *entry; (entry = readdir(entries));) {
		if (!is_report(entry->d_name))
			continue;
		if (!count++ || strcmp(entry->d_name, oldest) < 0)
			snprintf(oldest, size, "%s", entry->d_name);
	}
	closedir(entries);
	return count;
}

/* Before the new one is written: it frees disk space, and a clock set back can't make the new one the
 * oldest. */
static void make_room(int dir)
{
	char oldest[NAME_MAX + 1];
	while (find_oldest(dir, oldest, sizeof(oldest)) >= REPORTS_KEPT) {
		if (unlinkat(dir, oldest, 0) && errno != ENOENT) // ENOENT: another process did
			break;
	}
}

static void report_name(char *name, size_t size, struct timespec time, const struct atl_failure *failure)
{
	struct tm utc;
	char seconds[32];
	strftime(seconds, sizeof(seconds), "%Y%m%d-%H%M%S", gmtime_r(&time.tv_sec, &utc));
	const char *package = failure->package ?: "";
	size_t length = strlen(package);
	if (length > PACKAGE_MAX)
		package += length - PACKAGE_MAX;
	int start = snprintf(name, size, "%s-%03ld-%s%s", seconds, time.tv_nsec / 1000000, texts[failure->code].id,
	                     *package ? "-" : "");
	snprintf(name + start, size - start, "%s.txt", package);
	for (char *c = name; *c; c++) {
		if (!(*c >= 'a' && *c <= 'z') && !(*c >= 'A' && *c <= 'Z') && !(*c >= '0' && *c <= '9') && !strchr("._-", *c))
			*c = '_';
	}
}

static int open_report(int dir, struct timespec time, const struct atl_failure *failure, char *name, size_t size)
{
	for (;;) {
		report_name(name, size, time, failure);
		int fd = openat(dir, name, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0600);
		if (fd >= 0 || errno != EEXIST)
			return fd;
		time.tv_nsec += 1000000;
		if (time.tv_nsec >= 1000000000) {
			time.tv_nsec -= 1000000000;
			time.tv_sec++;
		}
	}
}

static void put_report(const struct atl_failure *failure, const struct timespec *time)
{
	struct tm local;
	char when[64];
	strftime(when, sizeof(when), "%Y-%m-%d %H:%M:%S %z", localtime_r(&time->tv_sec, &local));
	put_field("code", texts[failure->code].id);
	put_field("failure", texts[failure->code].kind);
	put_field("app", failure->app);
	put_field("package", failure->package);
	put_field("version", failure->version);
	put_field("time", when);
	put_field("thread", failure->thread);
	put_field("summary", failure->summary);
	put_section("", failure->details);
	put_section("Apps:\n", failure->apps);
	put_section("Threads:\n", failure->threads);
}

static int open_reports_dir(const char *prefix)
{
	int prefix_dir = prefix ? open(prefix, O_RDONLY | O_DIRECTORY | O_CLOEXEC) : -1;
	if (prefix_dir < 0)
		return -1;
	int dir = -1;
	if (!mkdirat(prefix_dir, "reports", 0700) || errno == EEXIST)
		dir = openat(prefix_dir, "reports", O_RDONLY | O_DIRECTORY | O_CLOEXEC);
	int error = errno;
	close(prefix_dir);
	errno = error;
	return dir;
}

static void print_failure(const struct atl_failure *failure)
{
#if defined(ATL_TEST_HOOKS) || !defined(__APPLE__)
	begin(STDERR_FILENO);
	put("atl: app failed: ");
	put(texts[failure->code].id);
	put(" ");
	put_line(failure->package);
	put(": ");
	put_line(failure->summary ?: texts[failure->code].kind);
	put("\n");
	flush();
#endif
}

static bool write_report(const struct atl_failure *failure, char *path, size_t size)
{
	const char *prefix = get_prefix_dir();
	int dir = open_reports_dir(prefix);
	if (dir < 0) {
		fprintf(stderr, "atl: can't open the prefix's reports: %s\n", prefix ? strerror(errno) : "no prefix");
		return false;
	}
	make_room(dir);

	struct timespec now;
	clock_gettime(CLOCK_REALTIME, &now);
	char name[NAME_MAX + 1];
	int fd = open_report(dir, now, failure, name, sizeof(name));
	int error = fd < 0 ? errno : 0;
	if (fd >= 0) {
		begin(fd);
		put_report(failure, &now);
		flush();
		error = out.error;
		close(fd);
		if (error)
			unlinkat(dir, name, 0);
	}
	close(dir);
	if (error)
		fprintf(stderr, "atl: can't write %s/reports/%s: %s\n", prefix, name, strerror(error));
	else
		snprintf(path, size, "%s/reports/%s", prefix, name);
	return !error;
}

bool atl_failure_report(const struct atl_failure *failure, char *path, size_t size)
{
	pthread_mutex_lock(&report_lock);
	print_failure(failure);
	bool written = write_report(failure, path, size);
	pthread_mutex_unlock(&report_lock);
	return written;
}
