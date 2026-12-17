/* SPDX-License-Identifier: MIT */
#include <stdio.h>

#include <android/trace.h>

static int failed;
#define CHECK(condition) do { \
		if (!(condition)) { \
			printf("%s:%d: %s\n", __FILE__, __LINE__, #condition); \
			failed = 1; \
		} \
	} while (0)

int main(void)
{
	CHECK(!ATrace_isEnabled());
	ATrace_endSection();
	ATrace_endAsyncSection("async", 1);
	ATrace_setCounter("counter", INT64_MIN);
	ATrace_beginSection("section");
	ATrace_beginSection(NULL);
	ATrace_beginAsyncSection("async", 2);
	ATrace_endSection();
	CHECK(!ATrace_isEnabled());
	return failed;
}
