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
 * From native/android/configuration.cpp at android-17.0.0_r2, modified.
 */
#include <stdint.h>
#include <stdlib.h>

#include <android/configuration.h>
#include <androidfw/androidfw_c_api.h>

struct AConfiguration {
	struct ResTable_config config;
};

// ResTable_config's, androidfw/ResourceTypes.h
enum {
	MASK_KEYSHIDDEN = 0x03,
	MASK_NAVHIDDEN = 0x0c,
	SHIFT_NAVHIDDEN = 2,
	MASK_SCREENSIZE = 0x0f,
	MASK_SCREENLONG = 0x30,
	SHIFT_SCREENLONG = 4,
	MASK_LAYOUTDIR = 0xc0,
	SHIFT_LAYOUTDIR = 6,
	MASK_SCREENROUND = 0x03,
	MASK_UI_MODE_TYPE = 0x0f,
	MASK_UI_MODE_NIGHT = 0x30,
	SHIFT_UI_MODE_NIGHT = 4,
};

AConfiguration *AConfiguration_new(void)
{
	return calloc(1, sizeof(AConfiguration));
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

#define FIELD(name, field) \
	int32_t AConfiguration_get##name(AConfiguration *config) \
	{ \
		return config->config.field; \
	} \
	void AConfiguration_set##name(AConfiguration *config, int32_t value) \
	{ \
		config->config.field = value; \
	}

#define BITS(name, field, mask, shift) \
	int32_t AConfiguration_get##name(AConfiguration *config) \
	{ \
		return (config->config.field & (mask)) >> (shift); \
	} \
	void AConfiguration_set##name(AConfiguration *config, int32_t value) \
	{ \
		config->config.field = (config->config.field & ~(mask)) | (((uint32_t)value << (shift)) & (mask)); \
	}

FIELD(Mcc, mcc)
FIELD(Mnc, mnc)
FIELD(Orientation, orientation)
FIELD(Touchscreen, touchscreen)
FIELD(Density, density)
FIELD(Keyboard, keyboard)
FIELD(Navigation, navigation)
FIELD(SdkVersion, sdkVersion)
FIELD(ScreenWidthDp, screenWidthDp)
FIELD(ScreenHeightDp, screenHeightDp)
FIELD(SmallestScreenWidthDp, smallestScreenWidthDp)
BITS(KeysHidden, inputFlags, MASK_KEYSHIDDEN, 0)
BITS(NavHidden, inputFlags, MASK_NAVHIDDEN, SHIFT_NAVHIDDEN)
BITS(ScreenSize, screenLayout, MASK_SCREENSIZE, 0)
BITS(ScreenLong, screenLayout, MASK_SCREENLONG, SHIFT_SCREENLONG)
BITS(LayoutDirection, screenLayout, MASK_LAYOUTDIR, SHIFT_LAYOUTDIR)
BITS(ScreenRound, screenLayout2, MASK_SCREENROUND, 0)
BITS(UiModeType, uiMode, MASK_UI_MODE_TYPE, 0)
BITS(UiModeNight, uiMode, MASK_UI_MODE_NIGHT, SHIFT_UI_MODE_NIGHT)

void AConfiguration_getLanguage(AConfiguration *config, char *outLanguage)
{
	outLanguage[0] = config->config.language[0];
	outLanguage[1] = config->config.language[1];
}

void AConfiguration_setLanguage(AConfiguration *config, const char *language)
{
	config->config.language[0] = language[0];
	config->config.language[1] = language[1];
}

void AConfiguration_getCountry(AConfiguration *config, char *outCountry)
{
	outCountry[0] = config->config.country[0];
	outCountry[1] = config->config.country[1];
}

void AConfiguration_setCountry(AConfiguration *config, const char *country)
{
	config->config.country[0] = country[0];
	config->config.country[1] = country[1];
}

// androidfw_c_api.h's ResTable_config has no field for the gender
int32_t AConfiguration_getGrammaticalGender(AConfiguration *config)
{
	return ACONFIGURATION_GRAMMATICAL_GENDER_ANY;
}

void AConfiguration_setGrammaticalGender(AConfiguration *config, int32_t value) {}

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
	return ResTable_config_isBetterThan(&base->config, &test->config, requested ? &requested->config : NULL);
}
