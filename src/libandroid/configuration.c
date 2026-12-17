/*
 * Copyright (C) 2010 The Android Open Source Project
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
 * From native/android/configuration.cpp at android-security-10.0.0_r75, ported to C for dine-atl.
 */

#include <stdlib.h>

#include <android/configuration.h>
#include <androidfw/androidfw_c_api.h>

struct AConfiguration {
	struct ResTable_config config;
};

// ResTable_config's, from ResourceTypes.h
enum {
	MASK_KEYSHIDDEN = 0x0003,
	MASK_NAVHIDDEN = 0x000c,
	SHIFT_NAVHIDDEN = 2,
	MASK_SCREENSIZE = 0x0f,
	MASK_SCREENLONG = 0x30,
	SHIFT_SCREENLONG = 4,
	MASK_LAYOUTDIR = 0xC0,
	SHIFT_LAYOUTDIR = 6,
	MASK_UI_MODE_TYPE = 0x0f,
	MASK_UI_MODE_NIGHT = 0x30,
	SHIFT_UI_MODE_NIGHT = 4,
	MASK_SCREENROUND = 0x03,
};

AConfiguration *AConfiguration_new(void)
{
	AConfiguration *config = calloc(1, sizeof(*config));
	if (!config)
		abort();
	return config;
}

void AConfiguration_delete(AConfiguration *config)
{
	free(config);
}

void AConfiguration_fromAssetManager(AConfiguration *out, AAssetManager *am)
{
	struct AssetManager *manager = (struct AssetManager *)am;
	AssetManager_lock(manager);
	AssetManager_getConfiguration(manager, &out->config);
	AssetManager_unlock(manager);
}

void AConfiguration_copy(AConfiguration *dest, AConfiguration *src)
{
	*dest = *src;
}

int32_t AConfiguration_getMcc(AConfiguration *config)
{
	return config->config.mcc;
}

int32_t AConfiguration_getMnc(AConfiguration *config)
{
	return config->config.mnc;
}

void AConfiguration_getLanguage(AConfiguration *config, char *outLanguage)
{
	outLanguage[0] = config->config.language[0];
	outLanguage[1] = config->config.language[1];
}

void AConfiguration_getCountry(AConfiguration *config, char *outCountry)
{
	outCountry[0] = config->config.country[0];
	outCountry[1] = config->config.country[1];
}

int32_t AConfiguration_getOrientation(AConfiguration *config)
{
	return config->config.orientation;
}

int32_t AConfiguration_getTouchscreen(AConfiguration *config)
{
	return config->config.touchscreen;
}

int32_t AConfiguration_getDensity(AConfiguration *config)
{
	return config->config.density;
}

int32_t AConfiguration_getKeyboard(AConfiguration *config)
{
	return config->config.keyboard;
}

int32_t AConfiguration_getNavigation(AConfiguration *config)
{
	return config->config.navigation;
}

int32_t AConfiguration_getKeysHidden(AConfiguration *config)
{
	return config->config.inputFlags & MASK_KEYSHIDDEN;
}

int32_t AConfiguration_getNavHidden(AConfiguration *config)
{
	return (config->config.inputFlags & MASK_NAVHIDDEN) >> SHIFT_NAVHIDDEN;
}

int32_t AConfiguration_getSdkVersion(AConfiguration *config)
{
	return config->config.sdkVersion;
}

int32_t AConfiguration_getScreenSize(AConfiguration *config)
{
	return config->config.screenLayout & MASK_SCREENSIZE;
}

int32_t AConfiguration_getScreenLong(AConfiguration *config)
{
	return (config->config.screenLayout & MASK_SCREENLONG) >> SHIFT_SCREENLONG;
}

int32_t AConfiguration_getScreenRound(AConfiguration *config)
{
	return config->config.screenLayout2 & MASK_SCREENROUND;
}

int32_t AConfiguration_getUiModeType(AConfiguration *config)
{
	return config->config.uiMode & MASK_UI_MODE_TYPE;
}

int32_t AConfiguration_getUiModeNight(AConfiguration *config)
{
	return (config->config.uiMode & MASK_UI_MODE_NIGHT) >> SHIFT_UI_MODE_NIGHT;
}

int32_t AConfiguration_getScreenWidthDp(AConfiguration *config)
{
	return config->config.screenWidthDp;
}

int32_t AConfiguration_getScreenHeightDp(AConfiguration *config)
{
	return config->config.screenHeightDp;
}

int32_t AConfiguration_getSmallestScreenWidthDp(AConfiguration *config)
{
	return config->config.smallestScreenWidthDp;
}

int32_t AConfiguration_getLayoutDirection(AConfiguration *config)
{
	return (config->config.screenLayout & MASK_LAYOUTDIR) >> SHIFT_LAYOUTDIR;
}

void AConfiguration_setMcc(AConfiguration *config, int32_t mcc)
{
	config->config.mcc = mcc;
}

void AConfiguration_setMnc(AConfiguration *config, int32_t mnc)
{
	config->config.mnc = mnc;
}

void AConfiguration_setLanguage(AConfiguration *config, const char *language)
{
	config->config.language[0] = language[0];
	config->config.language[1] = language[1];
}

void AConfiguration_setCountry(AConfiguration *config, const char *country)
{
	config->config.country[0] = country[0];
	config->config.country[1] = country[1];
}

void AConfiguration_setOrientation(AConfiguration *config, int32_t orientation)
{
	config->config.orientation = orientation;
}

void AConfiguration_setTouchscreen(AConfiguration *config, int32_t touchscreen)
{
	config->config.touchscreen = touchscreen;
}

void AConfiguration_setDensity(AConfiguration *config, int32_t density)
{
	config->config.density = density;
}

void AConfiguration_setKeyboard(AConfiguration *config, int32_t keyboard)
{
	config->config.keyboard = keyboard;
}

void AConfiguration_setNavigation(AConfiguration *config, int32_t navigation)
{
	config->config.navigation = navigation;
}

void AConfiguration_setKeysHidden(AConfiguration *config, int32_t keysHidden)
{
	config->config.inputFlags = (config->config.inputFlags & ~MASK_KEYSHIDDEN)
		| (keysHidden & MASK_KEYSHIDDEN);
}

void AConfiguration_setNavHidden(AConfiguration *config, int32_t navHidden)
{
	config->config.inputFlags = (config->config.inputFlags & ~MASK_NAVHIDDEN)
		| (((uint32_t)navHidden << SHIFT_NAVHIDDEN) & MASK_NAVHIDDEN);
}

void AConfiguration_setSdkVersion(AConfiguration *config, int32_t sdkVersion)
{
	config->config.sdkVersion = sdkVersion;
}

void AConfiguration_setScreenSize(AConfiguration *config, int32_t screenSize)
{
	config->config.screenLayout = (config->config.screenLayout & ~MASK_SCREENSIZE)
		| (screenSize & MASK_SCREENSIZE);
}

void AConfiguration_setScreenLong(AConfiguration *config, int32_t screenLong)
{
	config->config.screenLayout = (config->config.screenLayout & ~MASK_SCREENLONG)
		| (((uint32_t)screenLong << SHIFT_SCREENLONG) & MASK_SCREENLONG);
}

void AConfiguration_setScreenRound(AConfiguration *config, int32_t screenRound)
{
	config->config.screenLayout2 = (config->config.screenLayout2 & ~MASK_SCREENROUND)
		| (screenRound & MASK_SCREENROUND);
}

void AConfiguration_setUiModeType(AConfiguration *config, int32_t uiModeType)
{
	config->config.uiMode = (config->config.uiMode & ~MASK_UI_MODE_TYPE)
		| (uiModeType & MASK_UI_MODE_TYPE);
}

void AConfiguration_setUiModeNight(AConfiguration *config, int32_t uiModeNight)
{
	config->config.uiMode = (config->config.uiMode & ~MASK_UI_MODE_NIGHT)
		| (((uint32_t)uiModeNight << SHIFT_UI_MODE_NIGHT) & MASK_UI_MODE_NIGHT);
}

void AConfiguration_setScreenWidthDp(AConfiguration *config, int32_t value)
{
	config->config.screenWidthDp = value;
}

void AConfiguration_setScreenHeightDp(AConfiguration *config, int32_t value)
{
	config->config.screenHeightDp = value;
}

void AConfiguration_setSmallestScreenWidthDp(AConfiguration *config, int32_t value)
{
	config->config.smallestScreenWidthDp = value;
}

void AConfiguration_setLayoutDirection(AConfiguration *config, int32_t value)
{
	config->config.screenLayout = (config->config.screenLayout & ~MASK_LAYOUTDIR)
		| (((uint32_t)value << SHIFT_LAYOUTDIR) & MASK_LAYOUTDIR);
}

int32_t AConfiguration_diff(AConfiguration *config1, AConfiguration *config2)
{
	return ResTable_config_diff(&config1->config, &config2->config);
}

int32_t AConfiguration_match(AConfiguration *base, AConfiguration *requested)
{
	return ResTable_config_match(&base->config, &requested->config);
}

int32_t AConfiguration_isBetterThan(AConfiguration *base, AConfiguration *test, AConfiguration *requested)
{
	// without a request, AOSP's answers whether base is more specific than test
	return ResTable_config_isBetterThan(&base->config, &test->config, requested ? &requested->config : NULL);
}
