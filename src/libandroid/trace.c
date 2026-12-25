/*
 * Copyright (C) 2015 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * From native/android/trace.cpp at android-17.0.0_r2, modified.
 */
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include <android/trace.h>

// Tracing is always off.

bool ATrace_isEnabled(void)
{
	return false;
}

void ATrace_beginSection(const char *sectionName) {}

void ATrace_endSection(void) {}

void ATrace_beginAsyncSection(const char *sectionName, int32_t cookie) {}

void ATrace_endAsyncSection(const char *sectionName, int32_t cookie) {}

void ATrace_setCounter(const char *counterName, int64_t counterValue) {}
