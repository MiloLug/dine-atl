/* SPDX-License-Identifier: MIT */
#import <Foundation/Foundation.h>
#import <Security/Security.h>

#include "src/slots/system.h"

/* The Keychain's generic passwords, service "dine.keystore.<package>", account the alias, readable
 * after the first unlock and on this device only. SecItem calls block on the calling thread. */

static NSMutableDictionary *items_of(const char *pkg)
{
	return [@{
		(id)kSecClass : (id)kSecClassGenericPassword,
		(id)kSecAttrService : [@"dine.keystore." stringByAppendingString:@(pkg)],
	} mutableCopy];
}

static NSMutableDictionary *item(const char *pkg, const char *alias)
{
	NSMutableDictionary *query = items_of(pkg);
	query[(id)kSecAttrAccount] = @(alias);
	return query;
}

static bool failed(const char *what, OSStatus status)
{
	if (status == errSecSuccess || status == errSecItemNotFound)
		return false;
	NSLog(@"system: keystore %s: OSStatus %d", what, (int)status);
	return true;
}

bool system_keystore_put(const char *pkg, const char *alias, const void *blob, size_t len)
{
	@autoreleasepool {
		// an update would keep the old item's creation date
		if (failed("put", SecItemDelete((__bridge CFDictionaryRef)item(pkg, alias))))
			return false;
		NSMutableDictionary *add = item(pkg, alias);
		add[(id)kSecValueData] = [NSData dataWithBytes:blob length:len];
		add[(id)kSecAttrAccessible] = (id)kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly;
		return !failed("put", SecItemAdd((__bridge CFDictionaryRef)add, NULL));
	}
}

enum system_keystore_found system_keystore_get(const char *pkg, const char *alias, void **blob, size_t *len,
                                               int64_t *created_ms)
{
	@autoreleasepool {
		NSMutableDictionary *query = item(pkg, alias);
		query[(id)kSecReturnData] = @YES;
		query[(id)kSecReturnAttributes] = @YES;
		query[(id)kSecMatchLimit] = (id)kSecMatchLimitOne;
		CFTypeRef result = NULL;
		OSStatus status = SecItemCopyMatching((__bridge CFDictionaryRef)query, &result);
		if (status == errSecItemNotFound)
			return SYSTEM_KEYSTORE_ABSENT;
		if (failed("get", status))
			return SYSTEM_KEYSTORE_FAILED;
		NSDictionary *found = (__bridge_transfer NSDictionary *)result;
		NSData *data = found[(id)kSecValueData];
		*blob = malloc(data.length ? data.length : 1);
		if (!*blob)
			abort();
		memcpy(*blob, data.bytes, data.length);
		*len = data.length;
		NSDate *created = found[(id)kSecAttrCreationDate];
		*created_ms = created ? (int64_t)(created.timeIntervalSince1970 * 1000) : -1;
		return SYSTEM_KEYSTORE_FOUND;
	}
}

bool system_keystore_delete(const char *pkg, const char *alias)
{
	@autoreleasepool {
		return !failed("delete", SecItemDelete((__bridge CFDictionaryRef)item(pkg, alias)));
	}
}

bool system_keystore_aliases(const char *pkg, char ***aliases, size_t *n)
{
	@autoreleasepool {
		NSMutableDictionary *query = items_of(pkg);
		query[(id)kSecReturnAttributes] = @YES;
		query[(id)kSecMatchLimit] = (id)kSecMatchLimitAll;
		CFTypeRef result = NULL;
		OSStatus status = SecItemCopyMatching((__bridge CFDictionaryRef)query, &result);
		if (failed("aliases", status))
			return false;
		NSArray *found = status == errSecSuccess ? (__bridge_transfer NSArray *)result : @[];
		*aliases = malloc((found.count + 1) * sizeof(**aliases));
		if (!*aliases)
			abort();
		*n = 0;
		for (NSDictionary *attributes in found) {
			NSString *account = attributes[(id)kSecAttrAccount];
			if (account)
				(*aliases)[(*n)++] = strdup(account.UTF8String);
		}
		return true;
	}
}

bool system_keystore_clear(const char *pkg)
{
	@autoreleasepool {
		return !failed("clear", SecItemDelete((__bridge CFDictionaryRef)items_of(pkg)));
	}
}
