/* SPDX-License-Identifier: MIT */
/* The failures' texts, and the reports and log line made of texts of any kind. */

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <sys/stat.h>
#include <unistd.h>

#include "src/shared/failure.h"

static int failures;

static void check_at(int line, bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: line %d: %s\n", line, what);
	}
}
#define CHECK(condition) check_at(__LINE__, condition, #condition)

static char base[] = "/tmp/atl-failure-XXXXXX";
static char reports[64];
static char *prefix = base;

char *get_prefix_dir(void)
{
	return prefix;
}

static char file_text[256 * 1024];

static const char *read_file(const char *path)
{
	int fd = open(path, O_RDONLY);
	ssize_t n = fd < 0 ? 0 : read(fd, file_text, sizeof(file_text) - 1);
	file_text[n < 0 ? 0 : n] = '\0';
	if (fd >= 0)
		close(fd);
	return file_text;
}

static bool in_file(const char *path, const char *text)
{
	return strstr(read_file(path), text);
}

static char printed[8192];
static char report_path[PATH_MAX];

// the report, its path in report_path, and what it wrote to stderr in printed
static bool report(const struct atl_failure *failure)
{
	char log[64];
	snprintf(log, sizeof(log), "%s/stderr", base);
	int real = dup(STDERR_FILENO), fd = open(log, O_RDWR | O_CREAT | O_TRUNC, 0600);
	dup2(fd, STDERR_FILENO);
	*report_path = '\0';
	bool written = atl_failure_report(failure, report_path, sizeof(report_path));
	dup2(real, STDERR_FILENO);
	close(real);
	ssize_t n = pread(fd, printed, sizeof(printed) - 1, 0);
	printed[n < 0 ? 0 : n] = '\0';
	close(fd);
	return written;
}

static int count_reports(const char *with)
{
	int count = 0;
	DIR *dir = opendir(reports);
	for (struct dirent *entry; dir && (entry = readdir(dir));)
		count += entry->d_name[0] != '.' && strstr(entry->d_name, with);
	if (dir)
		closedir(dir);
	return count;
}

static void clear_reports(void)
{
	DIR *dir = opendir(reports);
	for (struct dirent *entry; dir && (entry = readdir(dir));)
		unlinkat(dirfd(dir), entry->d_name, 0);
	if (dir)
		closedir(dir);
}

static void add_file(const char *name)
{
	char path[128];
	snprintf(path, sizeof(path), "%s/%s", reports, name);
	close(open(path, O_WRONLY | O_CREAT, 0600));
}

static bool exists(const char *name)
{
	char path[128];
	snprintf(path, sizeof(path), "%s/%s", reports, name);
	return !access(path, F_OK);
}

static void check_texts(void)
{
	static const char *const ids[ATL_FAILURE_CODES] = {
		"A01", "A02", "A03", "A04", "A05", "A06", "A07", "A08", "A09", "A10", "A11", "D01", "D02", "D03",
	};
	for (int code = 0; code < ATL_FAILURE_CODES; code++) {
		char english[128], spanish[128];
		CHECK(!strcmp(atl_failure_id(code), ids[code]));
		atl_failure_title(code, "en", "50% Off", english, sizeof(english));
		atl_failure_title(code, "es", "50% Off", spanish, sizeof(spanish));
		const char *message = atl_failure_message(code, "en"), *mensaje = atl_failure_message(code, "es");
		CHECK(*english && *spanish && strcmp(english, spanish));
		CHECK(message && mensaje && *message && *mensaje && strcmp(message, mensaje));
		CHECK((code < ATL_FAILURE_VM_STUCK) == !!strstr(english, "50% Off"));
		CHECK((code < ATL_FAILURE_VM_STUCK) == !!strstr(spanish, "50% Off"));
		CHECK(!strstr(english, "%s") && !strstr(spanish, "%s"));
	}
	for (int label = 0; label < ATL_FAILURE_LABELS; label++) {
		const char *english = atl_failure_label(label, "en"), *spanish = atl_failure_label(label, "es");
		CHECK(english && spanish && *english && *spanish && strcmp(english, spanish));
	}

	const char *english = atl_failure_label(ATL_LABEL_WAIT, NULL), *spanish = atl_failure_label(ATL_LABEL_WAIT, "es");
	static const char *const in_spanish[] = {"es-MX", "es_ES.UTF-8", "ES", "es@euro"};
	for (size_t i = 0; i < sizeof(in_spanish) / sizeof(*in_spanish); i++)
		CHECK(atl_failure_label(ATL_LABEL_WAIT, in_spanish[i]) == spanish);
	static const char *const in_english[] = {"", "C", "e", "est", "de_ES", "en-ES"};
	for (size_t i = 0; i < sizeof(in_english) / sizeof(*in_english); i++)
		CHECK(atl_failure_label(ATL_LABEL_WAIT, in_english[i]) == english);

	char cut[8];
	atl_failure_title(ATL_FAILURE_EXCEPTION, "en", "Fixture", cut, sizeof(cut));
	CHECK(!strcmp(cut, "Fixture"));
	atl_failure_title(ATL_FAILURE_EXCEPTION, "en", "123456\xC3\xA9", cut, sizeof(cut));
	CHECK(!strcmp(cut, "123456"));
	atl_failure_title(ATL_FAILURE_EXCEPTION, "en", "12345\xC3\xA9", cut, sizeof(cut));
	CHECK(!strcmp(cut, "12345\xC3\xA9"));
	atl_failure_title(ATL_FAILURE_EXCEPTION, "en", "1234\xF0\x9F\x98\x80", cut, sizeof(cut));
	CHECK(!strcmp(cut, "1234"));
}

static void check_report(void)
{
	struct atl_failure failure = {
		.code = ATL_FAILURE_HUNG, .app = "Fixture", .package = "dev.dine.fixture", .version = "1.2", .thread = "main",
		.summary = "no answer to a touch", .details = "a trace\n\tat a.B.c(B.java:1)", .threads = "main\nworker",
	};
	CHECK(report(&failure));
	CHECK(!strcmp(printed, "atl: app failed: A07 dev.dine.fixture: no answer to a touch\n"));
	CHECK(!strncmp(report_path, reports, strlen(reports)) && strstr(report_path, "-A07-dev.dine.fixture.txt"));
	CHECK(in_file(report_path, "code: A07\nfailure: not responding, closed by the user\napp: Fixture\n"
	                           "package: dev.dine.fixture\nversion: 1.2\ntime: 20"));
	CHECK(in_file(report_path, "\nthread: main\nsummary: no answer to a touch\n\n"
	                           "a trace\n\tat a.B.c(B.java:1)\n\nThreads:\nmain\nworker\n"));
	struct stat status;
	CHECK(!stat(report_path, &status) && (status.st_mode & 0777) == 0600);

	// D01, without the VM: what the caller knows, and no app of its own
	struct atl_failure stuck = {.code = ATL_FAILURE_VM_STUCK, .apps = "a.b running\nc.d starting", .threads = "GC"};
	CHECK(report(&stuck));
	CHECK(!strcmp(printed, "atl: app failed: D01 -: the whole VM is stuck\n"));
	CHECK(strstr(report_path, "-D01.txt"));
	CHECK(in_file(report_path, "\napp: -\npackage: -\nversion: -\n"));
	CHECK(in_file(report_path, "\nsummary: -\n\nApps:\na.b running\nc.d starting\n\nThreads:\nGC\n"));
}

static void check_broken_text(void)
{
	// a lead byte at the end, a lone continuation byte, an overlong slash, a surrogate; é stays
	struct atl_failure broken = {
		.code = ATL_FAILURE_NO_START, .app = "caf\xC3\xA9\nversion: 9", .package = "../../a b/\xC3", .version = "",
		.summary = "%s%n\r\n\x1B[31m\xE2\x80\xA8 \x80 end\xC3", .details = "\xC0\xAF|\xED\xA0\x80|\x01\tok\nlast\xF0\x9F",
	};
	CHECK(report(&broken));
	CHECK(!strcmp(printed, "atl: app failed: A10 ../../a b/\xEF\xBF\xBD: %s%n   [31m  \xEF\xBF\xBD end\xEF\xBF\xBD\n"));
	CHECK(strstr(report_path, "-A10-.._.._a_b__.txt"));
	CHECK(in_file(report_path, "\napp: caf\xC3\xA9 version: 9\n") && in_file(report_path, "\nversion: -\n"));
	CHECK(in_file(report_path, "|") && in_file(report_path, " \tok\nlast\xEF\xBF\xBD\n"));
	CHECK(!in_file(report_path, "\xC0\xAF") && !in_file(report_path, "\xED\xA0\x80"));

	// longer than any file name, the line's room and a text's: a message of one line, a deep stack
	static char name[400], line[5000], trace[200 * 1024];
	memset(name, 'n', sizeof(name) - 1);
	memset(line, 'l', sizeof(line) - 1);
	size_t used = 0;
	for (int i = 0; used < sizeof(trace) - 32; i++)
		used += sprintf(trace + used, "\tat frame%d\n", i);
	strcpy(trace + used, "Caused by: it");
	struct atl_failure large = {.package = name, .summary = line, .details = trace};
	CHECK(report(&large));
	CHECK(strlen(printed) < 2000 && printed[strlen(printed) - 1] == '\n');
	CHECK(in_file(report_path, "\n\n\tat frame0\n\tat frame1\n") && in_file(report_path, " bytes left out]\n\tat frame"));
	CHECK(in_file(report_path, "\nCaused by: it\n") && strlen(file_text) < 70 * 1024);
	memset(trace, 'x', sizeof(trace) - 1);
	CHECK(report(&large));
	CHECK(in_file(report_path, " bytes left out]\nxxx") && strlen(file_text) > 60 * 1024 && strlen(file_text) < 70 * 1024);
}

static void check_newest_stay(void)
{
	clear_reports();
	struct atl_failure failure = {.code = ATL_FAILURE_EXCEPTION, .package = "first"};
	CHECK(report(&failure));
	failure.package = "next";
	for (int i = 0; i < 19; i++)
		CHECK(report(&failure));
	CHECK(count_reports("") == 20 && count_reports("-first.txt") == 1);
	CHECK(report(&failure));
	CHECK(count_reports("") == 20 && count_reports("-first.txt") == 0 && count_reports("-next.txt") == 20);

	// a clock set back: every other report is newer by its name, the new one stays all the same
	clear_reports();
	char name[64];
	for (int i = 0; i < 25; i++) {
		snprintf(name, sizeof(name), "29990101-0000%02d-000-A01-later.txt", i);
		add_file(name);
	}
	add_file("notes.txt");
	failure.package = "back";
	CHECK(report(&failure));
	CHECK(count_reports("-later.txt") == 19 && count_reports("-back.txt") == 1);
	CHECK(!exists("29990101-000005-000-A01-later.txt") && exists("29990101-000006-000-A01-later.txt"));
	CHECK(exists("notes.txt"));
}

// each thread's reports hold its own trace alone
static void *report_many(void *letter)
{
	char trace[3000], path[PATH_MAX], text[4096];
	memset(trace, *(char *)letter, sizeof(trace) - 1);
	trace[sizeof(trace) - 1] = '\0';
	struct atl_failure failure = {.code = ATL_FAILURE_EXCEPTION, .package = "many", .details = trace};
	for (int i = 0; i < 5; i++) {
		if (!atl_failure_report(&failure, path, sizeof(path)))
			return letter;
		int fd = open(path, O_RDONLY);
		ssize_t n = read(fd, text, sizeof(text) - 1);
		close(fd);
		text[n < 0 ? 0 : n] = '\0';
		const char *found = strstr(text, "\n\n");
		if (!found || strncmp(found + 2, trace, strlen(trace)) || strcmp(found + 2 + strlen(trace), "\n"))
			return letter;
	}
	return NULL;
}

static void check_at_once(void)
{
	clear_reports();
	char letters[] = "abcd";
	pthread_t threads[4];
	int real = dup(STDERR_FILENO), null = open("/dev/null", O_WRONLY);
	dup2(null, STDERR_FILENO);
	for (int i = 0; i < 4; i++)
		pthread_create(&threads[i], NULL, report_many, &letters[i]);
	void *failed[4];
	for (int i = 0; i < 4; i++)
		pthread_join(threads[i], &failed[i]);
	dup2(real, STDERR_FILENO);
	close(real);
	close(null);
	CHECK(!failed[0] && !failed[1] && !failed[2] && !failed[3]);
	CHECK(count_reports("-many.txt") == 20);
}

static int line_count(const char *text)
{
	int lines = 0;
	for (; *text; text++)
		lines += *text == '\n';
	return lines;
}

// each gives the failure's line, then one that says why there is no report
static void check_unwritable(void)
{
	static char trace[8192];
	memset(trace, 'x', sizeof(trace) - 1);
	struct atl_failure failure = {.code = ATL_FAILURE_EXCEPTION, .package = "p", .summary = "s", .details = trace};
	const char *line = "atl: app failed: A01 p: s\n";

	clear_reports();
	struct rlimit limit, small;
	getrlimit(RLIMIT_FSIZE, &limit);
	small = limit;
	small.rlim_cur = 4096;
	signal(SIGXFSZ, SIG_IGN);
	setrlimit(RLIMIT_FSIZE, &small);
	bool written = report(&failure);
	setrlimit(RLIMIT_FSIZE, &limit);
	CHECK(!written && !*report_path && !strncmp(printed, line, strlen(line)) && line_count(printed) == 2);
	CHECK(strstr(printed, "atl: can't write ") && strstr(printed, strerror(EFBIG)) && count_reports("") == 0);

	rmdir(reports);
	close(open(reports, O_WRONLY | O_CREAT, 0600));
	CHECK(!report(&failure) && !strncmp(printed, line, strlen(line)) && line_count(printed) == 2);
	CHECK(strstr(printed, strerror(ENOTDIR)));
	unlink(reports);

	char missing[64];
	snprintf(missing, sizeof(missing), "%s/missing", base);
	prefix = missing;
	CHECK(!report(&failure) && !strncmp(printed, line, strlen(line)) && strstr(printed, strerror(ENOENT)));
	prefix = NULL;
	CHECK(!report(&failure) && !strncmp(printed, line, strlen(line)) && strstr(printed, "no prefix"));
	prefix = base;
}

int main(void)
{
	alarm(60);
	if (!mkdtemp(base))
		return 1;
	snprintf(reports, sizeof(reports), "%s/reports", base);

	check_texts();
	check_report();
	check_broken_text();
	check_newest_stay();
	check_at_once();
	check_unwritable();

	char log[64];
	snprintf(log, sizeof(log), "%s/stderr", base);
	unlink(log);
	CHECK(!rmdir(base));
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
