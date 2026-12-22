/*
 * Portions Copyright (C) 2009 The Android Open Source Project, from
 * services/core/java/com/android/server/accounts/AccountManagerService.java and
 * AccountAuthenticatorCache.java at android-security-10.0.0_r75; the rest is ATL's.
 */

package android.atl;

import android.Manifest;
import android.accounts.Account;
import android.accounts.AccountManager;
import android.accounts.AuthenticatorDescription;
import android.accounts.IAccountManagerResponse;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.Xml;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

/**
 * @hide The account service as one app calls it: AOSP's AccountManagerService for its one user,
 * over ATLAccountStore. The caller is always the app this was made for. Authenticators are read
 * from the manifests, for who owns a type, but never run (:=general-todo::ATL-341=:).
 */
public final class ATLAccounts {
	private static final String TAG = "AccountManagerService";
	private static final int MAX_LENGTH = 200;
	private static final int MAX_OTHER_ACCOUNTS = 100;

	/** What an installed package's authenticator service declares. */
	private static final class Authenticator {
		final AuthenticatorDescription description;
		final int uid;

		Authenticator(AuthenticatorDescription description, int uid) {
			this.description = description;
			this.uid = uid;
		}
	}

	private static final class Declared {
		final String sourceDir; // a new one at each install, so it names the package's generation
		final AuthenticatorDescription description; // null: the XML declares none

		Declared(String sourceDir, AuthenticatorDescription description) {
			this.sourceDir = sourceDir;
			this.description = description;
		}
	}

	// by package and class
	private static final Map<String, Declared> declared = new ConcurrentHashMap<>();

	private final ATLLoadedApp app;
	// a type (null: all) each time a listener for it was added; under itself
	private final ArrayList<String> listened_types = new ArrayList<>();

	ATLAccounts(ATLLoadedApp app) {
		this.app = app;
	}

	private int uid() {
		return app.pkg.applicationInfo.uid;
	}

	private List<Authenticator> authenticators() {
		List<Authenticator> authenticators = new ArrayList<>();
		Intent intent = new Intent(AccountManager.ACTION_AUTHENTICATOR_INTENT);
		for (ResolveInfo info : app.getPackageManager().queryIntentServices(intent, PackageManager.GET_META_DATA)) {
			ServiceInfo service = info.serviceInfo;
			String key = service.packageName + "/" + service.name, sourceDir = service.applicationInfo.sourceDir;
			Declared known = declared.get(key);
			if (known == null || !known.sourceDir.equals(sourceDir)) {
				try {
					known = new Declared(sourceDir, parse(service));
				} catch (XmlPullParserException | IOException | RuntimeException e) {
					// also an update's old APK, gone since the query: the next call reads the new one
					Log.w(TAG, "can't read the account authenticator " + key, e);
					continue;
				}
				declared.put(key, known);
			}
			if (known.description != null)
				authenticators.add(new Authenticator(known.description, service.applicationInfo.uid));
		}
		return authenticators;
	}

	// PackageManager.getXml would load the whole app, and keep an updated app's old resources
	private static Resources resources(ApplicationInfo info) {
		ATLLoadedApp loaded = ATLLoadedAppManager.peekAppFromPackageName(info.packageName);
		if (loaded != null && info.sourceDir.equals(loaded.pkg.applicationInfo.sourceDir))
			return loaded.default_resources;
		String path = ATLLoadedApp.classPath(info) + ":" + System.getProperty("java.class.path");
		return new Resources(new AssetManager(path, null), new DisplayMetrics(), new Configuration());
	}

	/* Copyright (C) 2009 The Android Open Source Project: RegisteredServicesCache's checks, AccountAuthenticatorCache's attributes */
	private static AuthenticatorDescription parse(ServiceInfo service) throws XmlPullParserException, IOException {
		int id = service.metaData != null ? service.metaData.getInt(AccountManager.AUTHENTICATOR_META_DATA_NAME) : 0;
		if (id == 0) {
			Log.w(TAG, "No " + AccountManager.AUTHENTICATOR_META_DATA_NAME + " meta-data in " + service.name);
			return null;
		}
		Resources res = resources(service.applicationInfo);
		try (XmlResourceParser parser = res.getXml(id)) {
			int event;
			while ((event = parser.next()) != XmlPullParser.END_DOCUMENT && event != XmlPullParser.START_TAG) {}
			if (!AccountManager.AUTHENTICATOR_ATTRIBUTES_NAME.equals(parser.getName())) {
				Log.w(TAG, "Meta-data does not start with " + AccountManager.AUTHENTICATOR_ATTRIBUTES_NAME + " tag in " + service.name);
				return null;
			}
			TypedArray sa = res.obtainAttributes(Xml.asAttributeSet(parser), com.android.internal.R.styleable.AccountAuthenticator);
			try {
				String type = sa.getString(com.android.internal.R.styleable.AccountAuthenticator_accountType);
				if (TextUtils.isEmpty(type))
					return null;
				return new AuthenticatorDescription(
				    type, service.packageName,
				    sa.getResourceId(com.android.internal.R.styleable.AccountAuthenticator_label, 0),
				    sa.getResourceId(com.android.internal.R.styleable.AccountAuthenticator_icon, 0),
				    sa.getResourceId(com.android.internal.R.styleable.AccountAuthenticator_smallIcon, 0),
				    sa.getResourceId(com.android.internal.R.styleable.AccountAuthenticator_accountPreferences, 0),
				    sa.getBoolean(com.android.internal.R.styleable.AccountAuthenticator_customTokens, false));
			} finally {
				sa.recycle();
			}
		}
	}

	/**
	 * Of the packages that declare the type, the one that has accounts of it, else the one installed
	 * first, so a later app can't take a type over. Null too while the owner of the accounts is
	 * installed but declares the type no more: they stay stored, unseen.
	 */
	private static Authenticator owner(List<Authenticator> authenticators, String type) {
		String holder = ATLAccountStore.get().ownerOf(type);
		Authenticator owner = null;
		for (Authenticator authenticator : authenticators) {
			if (!authenticator.description.type.equals(type) || (holder != null && !holder.equals(authenticator.description.packageName)))
				continue;
			if (owner == null || authenticator.uid < owner.uid)
				owner = authenticator;
		}
		return owner;
	}

	/** The types' owners, one for each type that has one. */
	private Map<String, Authenticator> owners() {
		List<Authenticator> authenticators = authenticators();
		Map<String, Authenticator> owners = new LinkedHashMap<>();
		for (Authenticator authenticator : authenticators) {
			String type = authenticator.description.type;
			Authenticator owner = owners.containsKey(type) ? null : owner(authenticators, type);
			if (owner != null)
				owners.put(type, owner);
		}
		return owners;
	}

	private boolean manages(Authenticator owner) {
		if (owner == null)
			return false;
		if (owner.uid == uid())
			return true;
		// an app that still runs after its uninstall is no package's: its name may be another's by now
		ATLRegistry.Row row = ATLRegistry.get().row(app.pkg.packageName);
		return row != null && row.uid == uid() && signedAlike(owner, app.pkg.packageName);
	}

	// two unsigned packages give SIGNATURE_NEITHER_SIGNED, which is no match
	private boolean signedAlike(Authenticator owner, String pkg) {
		return app.getPackageManager().checkSignatures(owner.description.packageName, pkg) == PackageManager.SIGNATURE_MATCH;
	}

	/** The type's owner, when the app manages the type; else AOSP's SecurityException: action completes "uid %s cannot". */
	private Authenticator enforceManages(String type, String action) {
		Authenticator owner = owner(authenticators(), type);
		if (!manages(owner))
			throw new SecurityException("uid " + uid() + " cannot " + action + " accounts of type: " + type);
		return owner;
	}

	/** The account's row under the type's owner, or null. */
	private static ATLAccountStore.Row row(Account account, Authenticator owner) {
		ATLAccountStore.Row row = ATLAccountStore.get().account(account.name, account.type);
		return row != null && row.owner.equals(owner.description.packageName) ? row : null;
	}

	public AuthenticatorDescription[] getAuthenticatorTypes() {
		List<AuthenticatorDescription> types = new ArrayList<>();
		for (Authenticator owner : owners().values())
			types.add(owner.description);
		return types.toArray(new AuthenticatorDescription[0]);
	}

	private static boolean visible(int visibility) {
		return visibility == AccountManager.VISIBILITY_VISIBLE || visibility == AccountManager.VISIBILITY_USER_MANAGED_VISIBLE;
	}

	private static boolean isSpecialPackageKey(String pkg) {
		return AccountManager.PACKAGE_NAME_KEY_LEGACY_VISIBLE.equals(pkg) || AccountManager.PACKAGE_NAME_KEY_LEGACY_NOT_VISIBLE.equals(pkg);
	}

	/* Copyright (C) 2009 The Android Open Source Project: resolveAccountVisibility */
	private int visibility(ATLAccountStore.Row row, Authenticator owner, String pkg) {
		PackageManager pm = app.getPackageManager();
		ApplicationInfo viewer;
		try {
			viewer = pm.getApplicationInfo(pkg, 0);
		} catch (PackageManager.NameNotFoundException e) {
			return AccountManager.VISIBILITY_NOT_VISIBLE;
		}
		if (viewer.uid == owner.uid)
			return AccountManager.VISIBILITY_VISIBLE;
		Map<String, Integer> stored = ATLAccountStore.get().visibility(row);
		int visibility = stored.getOrDefault(pkg, AccountManager.VISIBILITY_UNDEFINED);
		if (visibility != AccountManager.VISIBILITY_UNDEFINED)
			return visibility;
		if (signedAlike(owner, pkg)
		    || (viewer.targetSdkVersion < Build.VERSION_CODES.O && granted(Manifest.permission.GET_ACCOUNTS, pkg))
		    || (granted(Manifest.permission.READ_CONTACTS, pkg) && granted(Manifest.permission.WRITE_CONTACTS, owner.description.packageName))
		    || granted("android.permission.GET_ACCOUNTS_PRIVILEGED", pkg))
			return legacyVisibility(stored, AccountManager.PACKAGE_NAME_KEY_LEGACY_VISIBLE);
		return legacyVisibility(stored, AccountManager.PACKAGE_NAME_KEY_LEGACY_NOT_VISIBLE);
	}

	private static int legacyVisibility(Map<String, Integer> stored, String key) {
		int visibility = stored.getOrDefault(key, AccountManager.VISIBILITY_UNDEFINED);
		if (visibility != AccountManager.VISIBILITY_UNDEFINED)
			return visibility;
		return AccountManager.PACKAGE_NAME_KEY_LEGACY_VISIBLE.equals(key) ? AccountManager.VISIBILITY_USER_MANAGED_VISIBLE
		                                                                 : AccountManager.VISIBILITY_USER_MANAGED_NOT_VISIBLE;
	}

	private boolean granted(String permission, String pkg) {
		return app.getPackageManager().checkPermission(permission, pkg) == PackageManager.PERMISSION_GRANTED;
	}

	/** What pkg sees, with each account's visibility to it; type null: all types. */
	private Map<Account, Integer> seen(String type, String pkg, boolean includeUserManagedNotVisible) {
		Map<Account, Integer> accounts = new LinkedHashMap<>();
		List<ATLAccountStore.Row> rows = ATLAccountStore.get().accounts(type);
		if (rows.isEmpty())
			return accounts;
		Map<String, Authenticator> owners = owners();
		for (ATLAccountStore.Row row : rows) {
			Authenticator owner = owners.get(row.type);
			if (owner == null || !row.owner.equals(owner.description.packageName))
				continue;
			int visibility = visibility(row, owner, pkg);
			if (visible(visibility) || (includeUserManagedNotVisible && visibility == AccountManager.VISIBILITY_USER_MANAGED_NOT_VISIBLE))
				accounts.put(new Account(row.name, row.type), visibility);
		}
		return accounts;
	}

	/** type null: all types. */
	public Account[] getAccounts(String type) {
		return seen(type, app.pkg.packageName, false).keySet().toArray(new Account[0]);
	}

	public Account[] getAccountsByTypeForPackage(String type, String pkg) {
		if (type == null)
			return getAccounts(null);
		if (!manages(owner(authenticators(), type)))
			return new Account[0];
		return seen(type, pkg, true).keySet().toArray(new Account[0]);
	}

	public Map<String, Integer> getPackagesAndVisibilityForAccount(Account account) {
		Authenticator owner = owner(authenticators(), account.type);
		if (!manages(owner))
			throw new SecurityException("uid " + uid() + " cannot get secrets for account " + account);
		ATLAccountStore.Row row = row(account, owner);
		return row != null ? ATLAccountStore.get().visibility(row) : new HashMap<>();
	}

	public Map<Account, Integer> getAccountsAndVisibilityForPackage(String pkg, String type) {
		Authenticator owner = type != null ? owner(authenticators(), type) : null;
		if (!manages(owner))
			throw new SecurityException("getAccountsAndVisibilityForPackage() called from unauthorized uid " + uid() +
			                            " with packageName=" + pkg);
		Map<Account, Integer> accounts = new LinkedHashMap<>();
		if (!installed(pkg))
			return accounts;
		for (ATLAccountStore.Row row : ATLAccountStore.get().accounts(type))
			if (row.owner.equals(owner.description.packageName))
				accounts.put(new Account(row.name, row.type), visibility(row, owner, pkg));
		return accounts;
	}

	private static boolean installed(String pkg) {
		return ATLRegistry.get().row(pkg) != null;
	}

	public int getAccountVisibility(Account account, String pkg) {
		if (pkg == null)
			throw new NullPointerException("packageName cannot be null");
		Authenticator owner = enforceManages(account.type, "get secrets for");
		ATLAccountStore.Row row = row(account, owner);
		if (row == null)
			return isSpecialPackageKey(pkg) ? legacyVisibility(Collections.emptyMap(), pkg) : AccountManager.VISIBILITY_NOT_VISIBLE;
		return isSpecialPackageKey(pkg) ? legacyVisibility(ATLAccountStore.get().visibility(row), pkg) : visibility(row, owner, pkg);
	}

	public boolean setAccountVisibility(Account account, String pkg, int visibility) {
		if (pkg == null)
			throw new NullPointerException("packageName cannot be null");
		Authenticator owner = enforceManages(account.type, "get secrets for");
		ATLAccountStore.Row row = row(account, owner);
		if (row == null || (!isSpecialPackageKey(pkg) && !installed(pkg)))
			return false;
		List<ATLLoadedApp> before = viewers(row, owner);
		if (!ATLAccountStore.get().setVisibility(row, pkg, visibility))
			return false;
		List<ATLLoadedApp> after = viewers(row, owner);
		List<ATLLoadedApp> lost = new ArrayList<>(before), gained = new ArrayList<>(after);
		lost.removeAll(after);
		gained.removeAll(before);
		sendVisibleAccountsChanged(lost, account.type);
		sendVisibleAccountsChanged(gained, account.type);
		sendAccountRemoved(lost, account);
		sendAccountsChanged();
		return true;
	}

	/** The running apps that see the account. */
	private List<ATLLoadedApp> viewers(ATLAccountStore.Row row, Authenticator owner) {
		List<ATLLoadedApp> viewers = new ArrayList<>();
		for (ATLLoadedApp loaded : ATLLoadedAppManager.loaded())
			if (loaded.started && visible(visibility(row, owner, loaded.pkg.packageName)))
				viewers.add(loaded);
		return viewers;
	}

	private static void send(ATLLoadedApp to, Intent intent) {
		Looper looper = to.main_looper;
		if (!to.started || looper == null)
			return;
		Intent own = new Intent(intent).setPackage(to.pkg.packageName);
		new Handler(looper).post(() -> to.receiveBroadcast(to.getApplication(), own, null));
	}

	/** To those with a listener for the type; AccountManager then reads the accounts again. */
	private static void sendVisibleAccountsChanged(List<ATLLoadedApp> apps, String type) {
		for (ATLLoadedApp to : apps)
			if (to.accounts().listensTo(type))
				send(to, new Intent(AccountManager.ACTION_VISIBLE_ACCOUNTS_CHANGED));
	}

	private static void sendAccountsChanged() {
		for (ATLLoadedApp to : ATLLoadedAppManager.loaded())
			send(to, new Intent(AccountManager.LOGIN_ACCOUNTS_CHANGED_ACTION));
	}

	private static void sendAccountRemoved(List<ATLLoadedApp> apps, Account account) {
		for (ATLLoadedApp to : apps)
			send(to, new Intent(AccountManager.ACTION_ACCOUNT_REMOVED)
			             .putExtra(AccountManager.KEY_ACCOUNT_NAME, account.name)
			             .putExtra(AccountManager.KEY_ACCOUNT_TYPE, account.type));
	}

	/**
	 * Called before a package's uninstall; the result, run after it, tells the other running apps which
	 * accounts it took. Neither throws: an uninstall works without the store.
	 */
	static Runnable uninstallNotices(String pkg) {
		Map<ATLLoadedApp, Account[]> before = new HashMap<>();
		try {
			for (ATLLoadedApp loaded : ATLLoadedAppManager.loaded())
				if (loaded.started && !loaded.pkg.packageName.equals(pkg))
					before.put(loaded, loaded.accounts().getAccounts(null));
		} catch (RuntimeException e) {
			Log.w(TAG, "no account notices for the uninstall of " + pkg, e);
			return () -> {};
		}
		return () -> {
			try {
				boolean removed = false;
				for (Map.Entry<ATLLoadedApp, Account[]> entry : before.entrySet()) {
					List<Account> lost = new ArrayList<>(Arrays.asList(entry.getValue()));
					lost.removeAll(Arrays.asList(entry.getKey().accounts().getAccounts(null)));
					List<ATLLoadedApp> viewer = Collections.singletonList(entry.getKey());
					Set<String> types = new HashSet<>();
					for (Account account : lost) {
						if (types.add(account.type))
							sendVisibleAccountsChanged(viewer, account.type);
						sendAccountRemoved(viewer, account);
						removed = true;
					}
				}
				if (removed)
					sendAccountsChanged();
			} catch (RuntimeException e) {
				Log.w(TAG, "account notices for the uninstall of " + pkg + " failed", e);
			}
		};
	}

	private boolean listensTo(String type) {
		synchronized (listened_types) {
			return listened_types.contains(null) || listened_types.contains(type);
		}
	}

	public void registerAccountListener(String[] types) {
		synchronized (listened_types) {
			listened_types.addAll(types != null ? Arrays.asList(types) : Collections.singletonList((String)null));
		}
	}

	public void unregisterAccountListener(String[] types) {
		synchronized (listened_types) {
			for (String type : types != null ? types : new String[] {null})
				listened_types.remove(type);
		}
	}

	public boolean addAccountExplicitly(Account account, String password, Bundle userdata) {
		return addAccountExplicitlyWithVisibility(account, password, userdata, null);
	}

	public boolean addAccountExplicitlyWithVisibility(Account account, String password, Bundle userdata, Map<String, Integer> visibility) {
		Authenticator owner = enforceManages(account.type, "explicitly add");
		if (account.name.length() > MAX_LENGTH || account.type.length() > MAX_LENGTH) {
			Log.w(TAG, "Account cannot be added - Name longer than 200 chars");
			return false;
		}
		Map<String, String> data = new HashMap<>();
		if (userdata != null)
			for (String key : userdata.keySet())
				data.put(key, userdata.getString(key));
		Map<String, Integer> shown = new HashMap<>();
		if (visibility != null)
			for (Map.Entry<String, Integer> entry : visibility.entrySet())
				if (isSpecialPackageKey(entry.getKey()) || installed(entry.getKey()))
					shown.put(entry.getKey(), entry.getValue());
		if (!ATLAccountStore.get().insert(account.name, account.type, owner.description.packageName, owner.uid, password, data, shown,
		                                  MAX_OTHER_ACCOUNTS)) {
			Log.w(TAG, account.toSafeString() + " not added");
			return false;
		}
		accountUpdated(account, owner);
		return true;
	}

	/** After a commit: the account is new or its credentials changed. */
	private void accountUpdated(Account account, Authenticator owner) {
		ATLAccountStore.Row row = row(account, owner);
		if (row != null)
			sendVisibleAccountsChanged(viewers(row, owner), account.type);
		sendAccountsChanged();
	}

	public boolean removeAccountExplicitly(Account account) {
		return remove(account, enforceManages(account.type, "explicitly remove"));
	}

	private boolean remove(Account account, Authenticator owner) {
		ATLAccountStore.Row row = row(account, owner);
		if (row == null)
			return false;
		List<ATLLoadedApp> viewers = viewers(row, owner);
		if (!ATLAccountStore.get().delete(row))
			return false;
		sendVisibleAccountsChanged(viewers, account.type);
		sendAccountsChanged();
		sendAccountRemoved(viewers, account);
		return true;
	}

	/** Without asking the authenticator, which may refuse in AOSP. */
	public void removeAccount(IAccountManagerResponse response, Account account) {
		remove(account, enforceManages(account.type, "remove"));
		Bundle result = new Bundle();
		result.putBoolean(AccountManager.KEY_BOOLEAN_RESULT, true);
		response.onResult(result);
	}

	public void renameAccount(IAccountManagerResponse response, Account account, String newName) {
		if (newName.length() > MAX_LENGTH)
			throw new IllegalArgumentException("account name longer than 200");
		Authenticator owner = enforceManages(account.type, "rename");
		ATLAccountStore.Row row = row(account, owner);
		List<ATLLoadedApp> viewers = row != null ? viewers(row, owner) : null;
		if (row == null || !ATLAccountStore.get().rename(row, newName)) {
			// AOSP's service hits a null pointer here
			response.onError(AccountManager.ERROR_CODE_BAD_ARGUMENTS, "no such account, or the new name is taken");
			return;
		}
		accountUpdated(new Account(newName, account.type), owner);
		sendAccountRemoved(viewers, account);
		Bundle result = new Bundle();
		result.putString(AccountManager.KEY_ACCOUNT_NAME, newName);
		result.putString(AccountManager.KEY_ACCOUNT_TYPE, account.type);
		response.onResult(result);
	}

	public String getPreviousName(Account account) {
		return ATLAccountStore.get().previousName(account.name, account.type);
	}

	public boolean accountAuthenticated(Account account) {
		return row(account, enforceManages(account.type, "notify authentication for")) != null;
	}

	public String getPassword(Account account) {
		Authenticator owner = enforceManages(account.type, "get secrets for");
		return ATLAccountStore.get().password(account.name, account.type, owner.description.packageName);
	}

	public void setPassword(Account account, String password) {
		setPassword(account, password, "set secrets for");
	}

	public void clearPassword(Account account) {
		setPassword(account, null, "clear passwords for");
	}

	private void setPassword(Account account, String password, String action) {
		Authenticator owner = enforceManages(account.type, action);
		ATLAccountStore.Row row = row(account, owner);
		if (row != null && ATLAccountStore.get().setPassword(row, password))
			accountUpdated(account, owner);
	}

	public String getUserData(Account account, String key) {
		Authenticator owner = enforceManages(account.type, "get user data for");
		return ATLAccountStore.get().data(account.name, account.type, owner.description.packageName, key);
	}

	public void setUserData(Account account, String key, String value) {
		ATLAccountStore.Row row = row(account, enforceManages(account.type, "set user data for"));
		if (row != null)
			ATLAccountStore.get().setData(row, key, value);
	}

	public String peekAuthToken(Account account, String tokenType) {
		Authenticator owner = enforceManages(account.type, "peek the authtokens associated with");
		return ATLAccountStore.get().token(account.name, account.type, owner.description.packageName, tokenType);
	}

	public void setAuthToken(Account account, String tokenType, String token) {
		ATLAccountStore.Row row = row(account, enforceManages(account.type, "set auth tokens associated with"));
		if (row != null)
			ATLAccountStore.get().setToken(row, tokenType, token);
	}

	/** Open to every app, as in AOSP: who holds a token may drop it. */
	public void invalidateAuthToken(String type, String token) {
		if (type == null)
			throw new NullPointerException("accountType cannot be null");
		ATLAccountStore.get().deleteToken(type, token);
	}

	public void getAuthToken(IAccountManagerResponse response, Account account, String tokenType) {
		Authenticator owner = owner(authenticators(), account.type);
		if (manages(owner) && !owner.description.customTokens) {
			String token = ATLAccountStore.get().token(account.name, account.type, owner.description.packageName, tokenType);
			if (token != null) {
				Bundle result = new Bundle();
				result.putString(AccountManager.KEY_AUTHTOKEN, token);
				result.putString(AccountManager.KEY_ACCOUNT_NAME, account.name);
				result.putString(AccountManager.KEY_ACCOUNT_TYPE, account.type);
				response.onResult(result);
				return;
			}
		}
		askAuthenticator(response, "getAuthToken", account.type);
	}

	/** AOSP's answer when it can't bind to the authenticator. */
	private static void askAuthenticator(IAccountManagerResponse response, String call, String type) {
		Log.w(TAG, call + ": account authenticators don't run, so none answers for " + type);
		response.onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "bind failure");
	}

	public void addAccount(IAccountManagerResponse response, String type) {
		askAuthenticator(response, "addAccount", type);
	}

	public void confirmCredentials(IAccountManagerResponse response, Account account) {
		askAuthenticator(response, "confirmCredentials", account.type);
	}

	public void updateCredentials(IAccountManagerResponse response, Account account) {
		askAuthenticator(response, "updateCredentials", account.type);
	}

	public void editProperties(IAccountManagerResponse response, String type) {
		if (!manages(owner(authenticators(), type)))
			throw new SecurityException("uid " + uid() + " cannot edit authenticator properites for account type: " + type);
		askAuthenticator(response, "editProperties", type);
	}

	public void startAddAccountSession(IAccountManagerResponse response, String type) {
		askAuthenticator(response, "startAddAccountSession", type);
	}

	public void startUpdateCredentialsSession(IAccountManagerResponse response, Account account) {
		askAuthenticator(response, "startUpdateCredentialsSession", account.type);
	}

	/** No session was ever started here, so the bundle is none of this service's. */
	public void finishSession(IAccountManagerResponse response, Bundle session) {
		if (session.isEmpty())
			throw new IllegalArgumentException("sessionBundle is empty");
		response.onError(AccountManager.ERROR_CODE_BAD_REQUEST, "failed to decrypt session bundle");
	}

	public void isCredentialsUpdateSuggested(IAccountManagerResponse response, Account account) {
		askAuthenticator(response, "isCredentialsUpdateSuggested", account.type);
	}

	public void hasFeatures(IAccountManagerResponse response, Account account) {
		Bundle result = new Bundle();
		result.putBoolean(AccountManager.KEY_BOOLEAN_RESULT, false);
		response.onResult(result);
	}

	private static boolean isEmpty(String[] features) {
		return features == null || features.length == 0;
	}

	/** As hasFeatures: no account has any feature. */
	public void getAccountsByFeatures(IAccountManagerResponse response, String type, String[] features) {
		Bundle result = new Bundle();
		result.putParcelableArray(AccountManager.KEY_ACCOUNTS, isEmpty(features) ? getAccounts(type) : new Account[0]);
		response.onResult(result);
	}

	/** AOSP has the person choose among several accounts, or grant one (:=general-todo::ATL-342=:). */
	public void getAccountByTypeAndFeatures(IAccountManagerResponse response, String type, String[] features) {
		Map<Account, Integer> accounts = isEmpty(features) ? seen(type, app.pkg.packageName, true) : Collections.emptyMap();
		Bundle result = new Bundle();
		for (Map.Entry<Account, Integer> only : accounts.entrySet()) {
			if (accounts.size() > 1 || !visible(only.getValue())) {
				response.onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "no screen to choose an account");
				return;
			}
			result.putString(AccountManager.KEY_ACCOUNT_NAME, only.getKey().name);
			result.putString(AccountManager.KEY_ACCOUNT_TYPE, only.getKey().type);
		}
		response.onResult(result);
	}
}
