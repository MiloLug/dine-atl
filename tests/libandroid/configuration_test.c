/* SPDX-License-Identifier: MIT */
#include <stddef.h>
#include <stdio.h>
#include <string.h>

#include <android/configuration.h>
#include <androidfw/androidfw_c_api.h>

static int failed;
#define CHECK(condition) do { \
		if (!(condition)) { \
			printf("%s:%d: %s\n", __FILE__, __LINE__, #condition); \
			failed = 1; \
		} \
	} while (0)

// without the padding at its end
#define CONFIG_SIZE (offsetof(struct ResTable_config, localeNumberingSystem) + 8)

// an AConfiguration holds one ResTable_config and nothing else
static struct ResTable_config *inner(AConfiguration *config)
{
	return (struct ResTable_config *)config;
}

#define FIELD(name, field, mask, shift) \
	{#name, AConfiguration_set##name, AConfiguration_get##name, offsetof(struct ResTable_config, field), \
	 sizeof(((struct ResTable_config *)0)->field), mask, shift}

static const struct {
	const char *name;
	void (*set)(AConfiguration *config, int32_t value);
	int32_t (*get)(AConfiguration *config);
	size_t offset, size;
	uint32_t mask;
	int shift;
} fields[] = {
	FIELD(Mcc, mcc, 0xffff, 0),
	FIELD(Mnc, mnc, 0xffff, 0),
	FIELD(Orientation, orientation, 0xff, 0),
	FIELD(Touchscreen, touchscreen, 0xff, 0),
	FIELD(Density, density, 0xffff, 0),
	FIELD(Keyboard, keyboard, 0xff, 0),
	FIELD(Navigation, navigation, 0xff, 0),
	FIELD(KeysHidden, inputFlags, 0x03, 0),
	FIELD(NavHidden, inputFlags, 0x0c, 2),
	FIELD(SdkVersion, sdkVersion, 0xffff, 0),
	FIELD(ScreenSize, screenLayout, 0x0f, 0),
	FIELD(ScreenLong, screenLayout, 0x30, 4),
	FIELD(LayoutDirection, screenLayout, 0xc0, 6),
	FIELD(ScreenRound, screenLayout2, 0x03, 0),
	FIELD(UiModeType, uiMode, 0x0f, 0),
	FIELD(UiModeNight, uiMode, 0x30, 4),
	FIELD(ScreenWidthDp, screenWidthDp, 0xffff, 0),
	FIELD(ScreenHeightDp, screenHeightDp, 0xffff, 0),
	FIELD(SmallestScreenWidthDp, smallestScreenWidthDp, 0xffff, 0),
};

static void test_fields(AConfiguration *config)
{
	static const int32_t values[] = {1, 0, 2, 0x7fffffff, 0x1234, -1};
	for (size_t i = 0; i < sizeof(fields) / sizeof(fields[0]); i++) {
		for (int background = 0; background <= 0xff; background += 0xff) {
			for (size_t j = 0; j < sizeof(values) / sizeof(values[0]); j++) {
				uint32_t bits = ((uint32_t)values[j] << fields[i].shift) & fields[i].mask;
				struct ResTable_config expected;
				memset(&expected, background, sizeof(expected));
				memset(inner(config), background, sizeof(expected));
				if (fields[i].size == 1) {
					uint8_t field = (background & ~fields[i].mask) | bits;
					memcpy((char *)&expected + fields[i].offset, &field, sizeof(field));
				} else {
					uint16_t field = bits;
					memcpy((char *)&expected + fields[i].offset, &field, sizeof(field));
				}
				fields[i].set(config, values[j]);
				if (memcmp(inner(config), &expected, sizeof(expected)) ||
				    fields[i].get(config) != (int32_t)(bits >> fields[i].shift)) {
					printf("%s: set to %d over %#x\n", fields[i].name, values[j], background);
					failed = 1;
				}
			}
		}
	}
	memset(inner(config), 0, sizeof(struct ResTable_config));
}

static void test_locale(AConfiguration *config)
{
	char out[3] = "xyz";
	AConfiguration_getLanguage(config, out);
	CHECK(!memcmp(out, "\0\0z", 3));
	AConfiguration_setLanguage(config, "en");
	AConfiguration_setCountry(config, "US");
	AConfiguration_getLanguage(config, out);
	CHECK(!memcmp(out, "enz", 3));
	AConfiguration_getCountry(config, out);
	CHECK(!memcmp(out, "USz", 3));
	CHECK(!memcmp(inner(config)->language, "en", 2) && !memcmp(inner(config)->country, "US", 2));
	memset(inner(config), 0, sizeof(struct ResTable_config));
}

static void test_compare(void)
{
	AConfiguration *a = AConfiguration_new(), *b = AConfiguration_new(), *requested = AConfiguration_new();
	CHECK(AConfiguration_diff(a, b) == 0);
	AConfiguration_setMcc(a, 310);
	AConfiguration_setDensity(b, ACONFIGURATION_DENSITY_HIGH);
	CHECK(AConfiguration_diff(a, b) == (ACONFIGURATION_MCC | ACONFIGURATION_DENSITY));
	AConfiguration_copy(b, a);
	CHECK(!memcmp(inner(a), inner(b), CONFIG_SIZE) && AConfiguration_getMcc(b) == 310);
	CHECK(AConfiguration_diff(a, b) == 0);
	AConfiguration_setMcc(b, 0);
	CHECK(AConfiguration_getMcc(a) == 310);
	AConfiguration_setMcc(a, 0);

	AConfiguration_setOrientation(a, ACONFIGURATION_ORIENTATION_LAND);
	CHECK(AConfiguration_match(a, requested) == 0); // land, for a request that has no orientation
	CHECK(AConfiguration_match(requested, a) == 1);
	CHECK(AConfiguration_match(a, a) == 1);
	CHECK(AConfiguration_isBetterThan(a, b, NULL) == 1); // more specific
	CHECK(AConfiguration_isBetterThan(b, a, NULL) == 0);
	AConfiguration_setOrientation(a, ACONFIGURATION_ORIENTATION_ANY);

	AConfiguration_setDensity(a, ACONFIGURATION_DENSITY_MEDIUM);
	AConfiguration_setDensity(b, ACONFIGURATION_DENSITY_XHIGH);
	AConfiguration_setDensity(requested, ACONFIGURATION_DENSITY_MEDIUM);
	CHECK(AConfiguration_isBetterThan(a, b, requested) == 1);
	CHECK(AConfiguration_isBetterThan(b, a, requested) == 0);
	AConfiguration_setDensity(requested, ACONFIGURATION_DENSITY_XHIGH);
	CHECK(AConfiguration_isBetterThan(a, b, requested) == 0);
	CHECK(AConfiguration_isBetterThan(b, a, requested) == 1);

	AConfiguration_delete(a);
	AConfiguration_delete(b);
	AConfiguration_delete(requested);
}

static void test_asset_manager(AConfiguration *config)
{
	static struct AssetManager *manager; // nothing frees one, so it stays reachable
	manager = AssetManager_new();
	struct ResTable_config set = {
		.size = sizeof(set), .mcc = 262, .language = "de", .country = "DE", .density = 320,
		.sdkVersion = 29, .screenWidthDp = 800, .screenLayout2 = 1, .localeNumberingSystem = "latn",
	};
	AConfiguration_setKeyboard(config, ACONFIGURATION_KEYBOARD_QWERTY); // to be overwritten
	for (int i = 0; i < 2; i++) {
		struct ResTable_config expected;
		AssetManager_lock(manager);
		AssetManager_setConfiguration(manager, &set);
		AssetManager_getConfiguration(manager, &expected);
		AssetManager_unlock(manager);
		AConfiguration_fromAssetManager(config, (AAssetManager *)manager);
		CHECK(!memcmp(inner(config), &expected, CONFIG_SIZE));
		CHECK(AConfiguration_getMcc(config) == set.mcc);
		CHECK(AConfiguration_getDensity(config) == set.density);
		CHECK(AConfiguration_getKeyboard(config) == 0);
		CHECK(AConfiguration_getScreenWidthDp(config) == 800);
		set.mcc = 310;
		set.density = 160;
	}
}

int main(void)
{
	AConfiguration *config = AConfiguration_new();
	static const struct ResTable_config zero;
	CHECK(!memcmp(inner(config), &zero, sizeof(zero)));
	test_fields(config);
	test_locale(config);
	test_compare();
	test_asset_manager(config);
	AConfiguration_delete(config);
	AConfiguration_delete(NULL);
	return failed;
}
