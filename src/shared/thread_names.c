/* SPDX-License-Identifier: MIT */
#include "thread_names.h"

#ifdef __APPLE__
#include <mach/mach.h>

void atl_thread_names(void (*visit)(const char *name, void *data), void *data)
{
	thread_act_array_t threads;
	mach_msg_type_number_t n;
	if (task_threads(mach_task_self(), &threads, &n) != KERN_SUCCESS)
		return;
	for (mach_msg_type_number_t i = 0; i < n; i++) {
		thread_extended_info_data_t info;
		mach_msg_type_number_t count = THREAD_EXTENDED_INFO_COUNT;
		if (thread_info(threads[i], THREAD_EXTENDED_INFO, (thread_info_t)&info, &count) == KERN_SUCCESS)
			visit(info.pth_name[0] ? info.pth_name : "-", data);
		mach_port_deallocate(mach_task_self(), threads[i]);
	}
	vm_deallocate(mach_task_self(), (vm_address_t)threads, n * sizeof(*threads));
}
#else
#include <dirent.h>
#include <stdio.h>
#include <string.h>

void atl_thread_names(void (*visit)(const char *name, void *data), void *data)
{
	DIR *threads = opendir("/proc/self/task");
	struct dirent *thread;
	while (threads && (thread = readdir(threads))) {
		char path[sizeof("/proc/self/task//comm") + sizeof(thread->d_name)], name[64];
		snprintf(path, sizeof(path), "/proc/self/task/%s/comm", thread->d_name);
		FILE *file = thread->d_name[0] == '.' ? NULL : fopen(path, "re");
		if (!file)
			continue;
		if (fgets(name, sizeof(name), file)) {
			name[strcspn(name, "\n")] = '\0';
			visit(name, data);
		}
		fclose(file);
	}
	if (threads)
		closedir(threads);
}
#endif
