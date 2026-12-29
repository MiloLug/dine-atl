/* Portions Copyright (C) 2009 The Android Open Source Project, from
 * services/core/java/com/android/server/accounts/AccountManagerService.java, AccountAuthenticatorCache.java and
 * core/java/android/content/pm/RegisteredServicesCache.java at android-security-10.0.0_r75, Apache License 2.0;
 * see licensing/AOSP.md. */
package android.atl;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.accounts.AuthenticatorDescription;
import android.accounts.IAccountManagerResponse;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import com.android.internal.R;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

/** AOSP's account service as one app sees it. No authenticator ever runs. */
public final class ATLAccounts {
	private static final String TAG = "ATLAccounts";
	private static final String AUTHENTICATOR = AccountManager.ACTION_AUTHENTICATOR_INTENT;
	private static final int MAX_LENGTH = 200;
	private static final int MAX_OTHERS = 100;

	private final ATLLoadedApp app;
	private final HashMap<String, Integer> listeners = new HashMap<>(); // guarded by itself: by type, null being all

	ATLAccounts(ATLLoadedApp app) {
		this.app = app;
	}

	/** What one installed package declares. */
	private static final class Declared {
		final ATLRegistry.Entry entry;
		final List<AuthenticatorDescription> types;

		Declared(ATLRegistry.Entry entry, List<AuthenticatorDescription> types) {
			this.entry = entry;
			this.types = types;
		}
	}

	private static final class Authenticator {
		final ATLRegistry.Entry entry;
		final AuthenticatorDescription type;

		Authenticator(ATLRegistry.Entry entry, AuthenticatorDescription type) {
			this.entry = entry;
			this.type = type;
		}
	}

	private static final HashMap<String, Declared> declared = new HashMap<>(); // guarded by itself

	/** Before a run of the package: the entry may lead to what an earlier run wrote into it. */
	static void forget(String packageName) {
		synchronized (declared) {
			declared.remove(packageName);
		}
	}

	private static List<AuthenticatorDescription> declaredBy(ATLRegistry.Entry entry) {
		synchronized (declared) {
			Declared known = declared.get(entry.row.name);
			if (known != null && known.entry.row.generation == entry.row.generation)
				return known.types;
			List<AuthenticatorDescription> types = new ArrayList<>();
			for (PackageParser.Service service : entry.pkg.services) {
				boolean matches = false;
				for (PackageParser.ServiceIntentInfo filter : service.intents)
					matches |= filter.hasAction(AUTHENTICATOR);
				if (!matches)
					continue;
				try {
					AuthenticatorDescription type = parse(entry.pkg, service);
					if (type != null)
						types.add(type);
				} catch (XmlPullParserException | IOException | Resources.NotFoundException e) {
					Log.w(TAG, "Unable to load service info " + service.className, e);
				}
			}
			declared.put(entry.row.name, new Declared(entry, types));
			return types;
		}
	}

	/* Copyright (C) 2009 The Android Open Source Project: RegisteredServicesCache.parseServiceInfo. */
	private static AuthenticatorDescription parse(PackageParser.Package pkg, PackageParser.Service service) throws XmlPullParserException, IOException {
		int id = service.metaData != null ? service.metaData.getInt(AccountManager.AUTHENTICATOR_META_DATA_NAME) : 0;
		if (id == 0)
			throw new XmlPullParserException("No " + AccountManager.AUTHENTICATOR_META_DATA_NAME + " meta-data");
		// not the app's own: that would load the app
		AssetManager assets = new AssetManager(ATLLoadedApp.classPath(pkg.applicationInfo), null);
		try {
			Resources resources = new Resources(assets, null, null);
			try (XmlResourceParser parser = resources.getXml(id)) {
				int event;
				while ((event = parser.next()) != XmlPullParser.END_DOCUMENT && event != XmlPullParser.START_TAG) {
				}
				if (!AccountManager.AUTHENTICATOR_ATTRIBUTES_NAME.equals(parser.getName()))
					throw new XmlPullParserException("Meta-data does not start with " + AccountManager.AUTHENTICATOR_ATTRIBUTES_NAME + " tag");
				return description(resources.obtainAttributes(parser, R.styleable.AccountAuthenticator), pkg.packageName);
			}
		} finally {
			assets.close();
		}
	}

	/* Copyright (C) 2009 The Android Open Source Project: AccountAuthenticatorCache.parseServiceAttributes. */
	private static AuthenticatorDescription description(TypedArray sa, String packageName) {
		try {
			String accountType = sa.getString(R.styleable.AccountAuthenticator_accountType);
			if (TextUtils.isEmpty(accountType))
				return null;
			return new AuthenticatorDescription(accountType, packageName, sa.getResourceId(R.styleable.AccountAuthenticator_label, 0),
			                                    sa.getResourceId(R.styleable.AccountAuthenticator_icon, 0),
			                                    sa.getResourceId(R.styleable.AccountAuthenticator_smallIcon, 0),
			                                    sa.getResourceId(R.styleable.AccountAuthenticator_accountPreferences, 0),
			                                    sa.getBoolean(R.styleable.AccountAuthenticator_customTokens, false));
		} finally {
			sa.recycle();
		}
	}

	/** By type. The package that has accounts of the type holds it, and only while it declares it; else the lowest uid. */
	private static Map<String, Authenticator> authenticators() {
		ATLRegistry registry = ATLRegistry.get();
		List<ATLRegistry.Entry> packages = new ArrayList<>();
		for (String name : registry.packagesWithAction("service", AUTHENTICATOR)) {
			ATLRegistry.Entry entry = registry.entry(name);
			if (entry != null && !entry.row.generated)
				packages.add(entry);
		}
		packages.sort(Comparator.comparingInt(entry -> entry.row.uid));
		Map<String, String> owners = ATLAccountStore.get().owners();
		Map<String, Authenticator> authenticators = new LinkedHashMap<>();
		for (ATLRegistry.Entry entry : packages) {
			for (AuthenticatorDescription type : declaredBy(entry)) {
				String owner = owners.get(type.type);
				if (owner == null || owner.equals(entry.row.name))
					authenticators.putIfAbsent(type.type, new Authenticator(entry, type));
			}
		}
		return authenticators;
	}

	private static boolean manages(ATLRegistry.Entry entry, Authenticator authenticator) {
		if (entry == null || authenticator == null)
			return false;
		if (entry.row.uid == authenticator.entry.row.uid)
			return true;
		return entry.pkg.mSignatures != null && entry.pkg.mSignatures.length > 0 &&
		       ATLInstaller.sameSigners(entry.pkg.mSignatures, authenticator.entry.pkg.mSignatures);
	}

	private int uid() {
		return app.pkg.applicationInfo.uid;
	}

	// null once the app's package is uninstalled, also when a new install took the name
	private ATLRegistry.Entry self() {
		ATLRegistry.Entry entry = ATLRegistry.get().entry(app.pkg.packageName);
		return entry != null && entry.row.uid == uid() ? entry : null;
	}

	private boolean manages(String type) {
		return type != null && manages(self(), authenticators().get(type));
	}

	private void enforceManages(String type, String what) {
		if (!manages(type))
			throw new SecurityException(String.format("uid %s cannot " + what + ": %s", uid(), type));
	}

	private static boolean isGranted(String packageName, String permission) {
		return ATLLoadedApp.getSystemApplication().getPackageManager().checkPermission(permission, packageName) == PackageManager.PERMISSION_GRANTED;
	}

	private static boolean isVisible(int visibility) {
		return visibility == AccountManager.VISIBILITY_VISIBLE || visibility == AccountManager.VISIBILITY_USER_MANAGED_VISIBLE;
	}

	/* Copyright (C) 2009 The Android Open Source Project: AccountManagerService.resolveAccountVisibility. */
	private static int resolveVisibility(ATLAccountStore.Stored account, String packageName, Map<String, Authenticator> authenticators) {
		ATLRegistry.Entry entry = ATLRegistry.get().entry(packageName);
		if (entry == null)
			return AccountManager.VISIBILITY_NOT_VISIBLE;
		Authenticator authenticator = authenticators.get(account.account.type);
		if (authenticator != null && authenticator.entry.row.uid == entry.row.uid)
			return AccountManager.VISIBILITY_VISIBLE;
		Map<String, Integer> stored = ATLAccountStore.get().visibility(account);
		Integer visibility = stored.get(packageName);
		if (visibility != null && visibility != AccountManager.VISIBILITY_UNDEFINED)
			return visibility;
		boolean isPrivileged = isGranted(packageName, "android.permission.GET_ACCOUNTS_PRIVILEGED");
		boolean preO = entry.pkg.applicationInfo.targetSdkVersion < Build.VERSION_CODES.O;
		boolean legacyVisible = isPrivileged || manages(entry, authenticator) || (preO && isGranted(packageName, "android.permission.GET_ACCOUNTS")) ||
		                        (authenticator != null && isGranted(packageName, "android.permission.READ_CONTACTS") &&
		                         isGranted(authenticator.entry.row.name, "android.permission.WRITE_CONTACTS"));
		return legacyVisibility(stored, legacyVisible ? AccountManager.PACKAGE_NAME_KEY_LEGACY_VISIBLE : AccountManager.PACKAGE_NAME_KEY_LEGACY_NOT_VISIBLE);
	}

	private static int legacyVisibility(Map<String, Integer> stored, String key) {
		Integer visibility = stored.get(key);
		if (visibility != null && visibility != AccountManager.VISIBILITY_UNDEFINED)
			return visibility;
		return key.equals(AccountManager.PACKAGE_NAME_KEY_LEGACY_VISIBLE) ? AccountManager.VISIBILITY_USER_MANAGED_VISIBLE
		                                                                  : AccountManager.VISIBILITY_USER_MANAGED_NOT_VISIBLE;
	}

	// broadcasts

	private static void send(ATLLoadedApp to, Intent intent) {
		Looper looper = to.main_looper;
		if (looper == null)
			return;
		intent.setPackage(to.pkg.packageName);
		new Handler(looper).post(() -> to.getApplication().sendBroadcast(intent));
	}

	private static void sendLoginAccountsChanged() {
		for (ATLLoadedApp to : ATLLoadedAppManager.loaded())
			send(to, new Intent(AccountManager.LOGIN_ACCOUNTS_CHANGED_ACTION));
	}

	private static void sendVisibleAccountsChanged(ATLLoadedApp to, Account account) {
		if (to.accounts().listensTo(account.type))
			send(to, new Intent(AccountManager.ACTION_VISIBLE_ACCOUNTS_CHANGED));
	}

	private static void sendRemoved(ATLLoadedApp to, Account account) {
		Intent intent = new Intent(AccountManager.ACTION_ACCOUNT_REMOVED);
		intent.putExtra(AccountManager.KEY_ACCOUNT_NAME, account.name);
		intent.putExtra(AccountManager.KEY_ACCOUNT_TYPE, account.type);
		send(to, intent);
	}

	private static Set<ATLLoadedApp> viewers(ATLAccountStore.Stored account) {
		Map<String, Authenticator> authenticators = authenticators();
		Set<ATLLoadedApp> viewers = new LinkedHashSet<>();
		// an account whose type its owner stopped declaring is shown to nobody
		if (!authenticators.containsKey(account.account.type))
			return viewers;
		for (ATLLoadedApp running : ATLLoadedAppManager.loaded())
			if (isVisible(resolveVisibility(account, running.pkg.packageName, authenticators)))
				viewers.add(running);
		return viewers;
	}

	private static void announceUpdate(Account account) {
		ATLAccountStore.Stored stored = ATLAccountStore.get().account(account.name, account.type);
		if (stored != null)
			for (ATLLoadedApp viewer : viewers(stored))
				sendVisibleAccountsChanged(viewer, account);
		sendLoginAccountsChanged();
	}

	/** The notices of an uninstall, collected before it. */
	static final class Removal {
		private final Map<Account, Set<ATLLoadedApp>> viewers = new LinkedHashMap<>();

		private Removal() {}

		/** Null when the package has no accounts, or the store fails. */
		static Removal of(String packageName) {
			try {
				if (!ATLAccountStore.exists(ATLRegistry.get()))
					return null;
				Removal removal = new Removal();
				for (ATLAccountStore.Stored account : ATLAccountStore.get().ofOwner(packageName)) {
					Set<ATLLoadedApp> viewers = viewers(account);
					viewers.removeIf(viewer -> viewer.pkg.packageName.equals(packageName));
					removal.viewers.put(account.account, viewers);
				}
				return removal.viewers.isEmpty() ? null : removal;
			} catch (RuntimeException e) {
				Log.e(TAG, "no notices of the accounts of " + packageName, e);
				return null;
			}
		}

		/** Once the accounts are gone. */
		void announce() {
			viewers.forEach((account, apps) -> {
				for (ATLLoadedApp viewer : apps) {
					sendVisibleAccountsChanged(viewer, account);
					sendRemoved(viewer, account);
				}
			});
			sendLoginAccountsChanged();
		}
	}

	private boolean listensTo(String type) {
		synchronized (listeners) {
			return listeners.containsKey(type) || listeners.containsKey(null);
		}
	}

	private static Collection<String> listenerKeys(String[] types) {
		return types != null ? Arrays.asList(types) : Collections.singletonList(null);
	}

	/** types null: all. */
	public void registerAccountListener(String[] types) {
		synchronized (listeners) {
			for (String type : listenerKeys(types))
				listeners.merge(type, 1, Integer::sum);
		}
	}

	public void unregisterAccountListener(String[] types) {
		synchronized (listeners) {
			for (String type : listenerKeys(types)) {
				Integer count = listeners.get(type);
				if (count == null)
					throw new IllegalArgumentException("attempt to unregister wrong receiver");
				if (count == 1)
					listeners.remove(type);
				else
					listeners.put(type, count - 1);
			}
		}
	}

	private static ATLAccountStore.Stored stored(Account account) {
		return ATLAccountStore.get().account(account.name, account.type);
	}

	/* Copyright (C) 2009 The Android Open Source Project: from here on the public methods' checks and messages are
	 * AccountManagerService's. */

	public AuthenticatorDescription[] getAuthenticatorTypes() {
		List<AuthenticatorDescription> types = new ArrayList<>();
		for (Authenticator authenticator : authenticators().values())
			types.add(authenticator.type);
		return types.toArray(new AuthenticatorDescription[0]);
	}

	public String getPassword(Account account) {
		if (account == null)
			throw new IllegalArgumentException("account is null");
		enforceManages(account.type, "get secrets for accounts of type");
		ATLAccountStore.Stored stored = stored(account);
		return stored != null ? ATLAccountStore.get().password(stored) : null;
	}

	/** Any app may ask, as in AOSP. */
	public String getPreviousName(Account account) {
		Objects.requireNonNull(account, "account cannot be null");
		ATLAccountStore.Stored stored = stored(account);
		return stored != null ? ATLAccountStore.get().previousName(stored) : null;
	}

	public String getUserData(Account account, String key) {
		Objects.requireNonNull(account, "account cannot be null");
		Objects.requireNonNull(key, "key cannot be null");
		enforceManages(account.type, "get user data for accounts of type");
		ATLAccountStore.Stored stored = stored(account);
		return stored != null ? ATLAccountStore.get().data(stored, key) : null;
	}

	public void setUserData(Account account, String key, String value) {
		if (key == null)
			throw new IllegalArgumentException("key is null");
		if (account == null)
			throw new IllegalArgumentException("account is null");
		enforceManages(account.type, "set user data for accounts of type");
		ATLAccountStore.Stored stored = stored(account);
		if (stored != null)
			ATLAccountStore.get().setData(stored, key, value);
	}

	public boolean addAccountExplicitly(Account account, String password, Bundle extras) {
		return addAccountExplicitlyWithVisibility(account, password, extras, null);
	}

	public boolean addAccountExplicitlyWithVisibility(Account account, String password, Bundle extras, Map<String, Integer> packageToVisibility) {
		Objects.requireNonNull(account, "account cannot be null");
		Authenticator authenticator = authenticators().get(account.type);
		if (!manages(self(), authenticator))
			throw new SecurityException(String.format("uid %s cannot explicitly add accounts of type: %s", uid(), account.type));
		if (account.name.length() > MAX_LENGTH || account.type.length() > MAX_LENGTH) {
			Log.w(TAG, "Account cannot be added - Name longer than 200 chars");
			return false;
		}
		Map<String, String> data = new HashMap<>();
		if (extras != null)
			for (String key : extras.keySet())
				data.put(key, extras.getString(key));
		if (!ATLAccountStore.get().insert(account.name, account.type, authenticator.entry.row.name, authenticator.entry.row.uid, password, data,
		                                  packageToVisibility != null ? packageToVisibility : Collections.emptyMap(), MAX_OTHERS))
			return false;
		announceUpdate(account);
		return true;
	}

	private static boolean remove(Account account) {
		ATLAccountStore.Stored stored = stored(account);
		if (stored == null)
			return false;
		Set<ATLLoadedApp> viewers = viewers(stored);
		if (!ATLAccountStore.get().remove(stored))
			return false;
		for (ATLLoadedApp viewer : viewers)
			sendVisibleAccountsChanged(viewer, account);
		sendLoginAccountsChanged();
		for (ATLLoadedApp viewer : viewers)
			sendRemoved(viewer, account);
		return true;
	}

	public boolean removeAccountExplicitly(Account account) {
		if (account == null) {
			Log.e(TAG, "account is null");
			return false;
		}
		enforceManages(account.type, "explicitly remove accounts of type");
		return remove(account);
	}

	/** Succeeds without asking the authenticator. */
	public void removeAccount(IAccountManagerResponse response, Account account) {
		if (account == null)
			throw new IllegalArgumentException("account cannot be null");
		enforceManages(account.type, "remove accounts of type");
		remove(account);
		Bundle result = new Bundle();
		result.putBoolean(AccountManager.KEY_BOOLEAN_RESULT, true);
		response.onResult(result);
	}

	public void renameAccount(IAccountManagerResponse response, Account account, String newName) {
		if (account == null)
			throw new IllegalArgumentException("account is null");
		if (newName != null && newName.length() > MAX_LENGTH)
			throw new IllegalArgumentException("account name longer than 200");
		enforceManages(account.type, "rename accounts of type");
		Account renamed = new Account(newName, account.type);
		ATLAccountStore.Stored stored = stored(account);
		Set<ATLLoadedApp> viewers = stored != null ? viewers(stored) : Collections.emptySet();
		if (stored == null || !ATLAccountStore.get().rename(stored, newName)) {
			response.onError(AccountManager.ERROR_CODE_BAD_ARGUMENTS, "the account is gone, or the new name is taken");
			return;
		}
		announceUpdate(renamed);
		for (ATLLoadedApp viewer : viewers)
			sendRemoved(viewer, account);
		Bundle result = new Bundle();
		result.putString(AccountManager.KEY_ACCOUNT_NAME, renamed.name);
		result.putString(AccountManager.KEY_ACCOUNT_TYPE, renamed.type);
		response.onResult(result);
	}

	/** False when there is no such account. The time isn't kept: nothing shows it. */
	public boolean accountAuthenticated(Account account) {
		Objects.requireNonNull(account, "account cannot be null");
		enforceManages(account.type, "notify authentication for accounts of type");
		return stored(account) != null;
	}

	private void setPasswordInternal(Account account, String password) {
		ATLAccountStore.Stored stored = stored(account);
		if (stored != null && ATLAccountStore.get().setPassword(stored, password))
			announceUpdate(account);
	}

	public void setPassword(Account account, String password) {
		Objects.requireNonNull(account, "account cannot be null");
		enforceManages(account.type, "set secrets for accounts of type");
		setPasswordInternal(account, password);
	}

	public void clearPassword(Account account) {
		Objects.requireNonNull(account, "account cannot be null");
		enforceManages(account.type, "clear passwords for accounts of type");
		setPasswordInternal(account, null);
	}

	public String peekAuthToken(Account account, String authTokenType) {
		Objects.requireNonNull(account, "account cannot be null");
		Objects.requireNonNull(authTokenType, "authTokenType cannot be null");
		enforceManages(account.type, "peek the authtokens associated with accounts of type");
		ATLAccountStore.Stored stored = stored(account);
		return stored != null ? ATLAccountStore.get().token(stored, authTokenType) : null;
	}

	public void setAuthToken(Account account, String authTokenType, String authToken) {
		Objects.requireNonNull(account, "account cannot be null");
		Objects.requireNonNull(authTokenType, "authTokenType cannot be null");
		enforceManages(account.type, "set auth tokens associated with accounts of type");
		ATLAccountStore.Stored stored = stored(account);
		if (stored != null)
			ATLAccountStore.get().setToken(stored, authTokenType, authToken);
	}

	/** Any app may, as in AOSP: it has to know the token. */
	public void invalidateAuthToken(String accountType, String authToken) {
		Objects.requireNonNull(accountType, "accountType cannot be null");
		Objects.requireNonNull(authToken, "authToken cannot be null");
		ATLAccountStore.get().invalidateToken(accountType, authToken);
	}

	public Map<String, Integer> getPackagesAndVisibilityForAccount(Account account) {
		Objects.requireNonNull(account, "account cannot be null");
		if (!manages(account.type))
			throw new SecurityException(String.format("uid %s cannot get secrets for account %s", uid(), account));
		ATLAccountStore.Stored stored = stored(account);
		return stored != null ? ATLAccountStore.get().visibility(stored) : new HashMap<>();
	}

	public Map<Account, Integer> getAccountsAndVisibilityForPackage(String packageName, String accountType) {
		if (!manages(accountType))
			throw new SecurityException("getAccountsAndVisibilityForPackage() called from unauthorized uid " + uid() + " with packageName=" + packageName);
		Map<Account, Integer> result = new LinkedHashMap<>();
		if (ATLRegistry.get().row(packageName) == null)
			return result;
		Map<String, Authenticator> authenticators = authenticators();
		for (ATLAccountStore.Stored account : ATLAccountStore.get().ofType(accountType))
			result.put(account.account, resolveVisibility(account, packageName, authenticators));
		return result;
	}

	public int getAccountVisibility(Account account, String packageName) {
		Objects.requireNonNull(account, "account cannot be null");
		Objects.requireNonNull(packageName, "packageName cannot be null");
		enforceManages(account.type, "get secrets for accounts of type");
		ATLAccountStore.Stored stored = stored(account);
		if (stored == null)
			return AccountManager.VISIBILITY_NOT_VISIBLE;
		if (ATLAccountStore.isLegacyKey(packageName))
			return legacyVisibility(ATLAccountStore.get().visibility(stored), packageName);
		return resolveVisibility(stored, packageName, authenticators());
	}

	public boolean setAccountVisibility(Account account, String packageName, int newVisibility) {
		Objects.requireNonNull(account, "account cannot be null");
		Objects.requireNonNull(packageName, "packageName cannot be null");
		enforceManages(account.type, "get secrets for accounts of type");
		ATLAccountStore.Stored stored = stored(account);
		if (stored == null)
			return false;
		Set<ATLLoadedApp> before = viewers(stored);
		if (!ATLAccountStore.get().setVisibility(stored, packageName, newVisibility))
			return false;
		Set<ATLLoadedApp> after = viewers(stored);
		for (ATLLoadedApp running : ATLLoadedAppManager.loaded())
			if (before.contains(running) != after.contains(running))
				sendVisibleAccountsChanged(running, account);
		for (ATLLoadedApp viewer : before)
			if (!after.contains(viewer))
				sendRemoved(viewer, account);
		sendLoginAccountsChanged();
		return true;
	}

	// type null: all the declared ones
	private static Account[] accountsFor(String packageName, String type, boolean includeManagedNotVisible) {
		Map<String, Authenticator> authenticators = authenticators();
		List<Account> accounts = new ArrayList<>();
		for (String declaredType : authenticators.keySet()) {
			if (type != null && !type.equals(declaredType))
				continue;
			for (ATLAccountStore.Stored account : ATLAccountStore.get().ofType(declaredType)) {
				int visibility = resolveVisibility(account, packageName, authenticators);
				if (isVisible(visibility) || (includeManagedNotVisible && visibility == AccountManager.VISIBILITY_USER_MANAGED_NOT_VISIBLE))
					accounts.add(account.account);
			}
		}
		return accounts.toArray(new Account[0]);
	}

	private Account[] ownAccounts(String type, boolean includeManagedNotVisible) {
		return self() != null ? accountsFor(app.pkg.packageName, type, includeManagedNotVisible) : new Account[0];
	}

	/** type null: of all types. */
	public Account[] getAccounts(String type) {
		return ownAccounts(type, false);
	}

	public Account[] getAccountsByTypeForPackage(String type, String packageName) {
		if (ATLRegistry.get().row(packageName) == null)
			return new Account[0];
		if (type == null)
			return ownAccounts(null, false);
		return manages(type) ? accountsFor(packageName, type, true) : new Account[0];
	}

	/** No account has features: no authenticator answers for one. */
	public void getAccountsByFeatures(IAccountManagerResponse response, String type, String[] features) {
		if (type == null)
			throw new IllegalArgumentException("accountType is null");
		Bundle result = new Bundle();
		result.putParcelableArray(AccountManager.KEY_ACCOUNTS, features == null || features.length == 0 ? ownAccounts(type, false) : new Account[0]);
		response.onResult(result);
	}

	/** AOSP asks the person when there are several, or the app doesn't see the only one yet; here that is an error. */
	public void getAccountByTypeAndFeatures(IAccountManagerResponse response, String accountType, String[] features) {
		if (accountType == null)
			throw new IllegalArgumentException("accountType is null");
		Account[] accounts = features == null || features.length == 0 ? ownAccounts(accountType, true) : new Account[0];
		Bundle result = new Bundle();
		if (accounts.length > 0) {
			if (accounts.length > 1 || ownAccounts(accountType, false).length == 0) {
				response.onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "no way to ask which account to use");
				return;
			}
			result.putString(AccountManager.KEY_ACCOUNT_NAME, accounts[0].name);
			result.putString(AccountManager.KEY_ACCOUNT_TYPE, accounts[0].type);
		}
		response.onResult(result);
	}

	public void hasFeatures(IAccountManagerResponse response, Account account) {
		if (account == null)
			throw new IllegalArgumentException("account cannot be null");
		if (!authenticators().containsKey(account.type))
			throw new SecurityException(String.format("caller uid %s cannot access %s accounts", uid(), account.type));
		Bundle result = new Bundle();
		result.putBoolean(AccountManager.KEY_BOOLEAN_RESULT, false);
		response.onResult(result);
	}

	// AOSP's answer when it can't bind to the authenticator
	private static void bindFailure(IAccountManagerResponse response) {
		response.onError(AccountManager.ERROR_CODE_REMOTE_EXCEPTION, "bind failure");
	}

	public void getAuthToken(IAccountManagerResponse response, Account account, String authTokenType) {
		if (account == null) {
			response.onError(AccountManager.ERROR_CODE_BAD_ARGUMENTS, "account is null");
			return;
		}
		if (authTokenType == null) {
			response.onError(AccountManager.ERROR_CODE_BAD_ARGUMENTS, "authTokenType is null");
			return;
		}
		Authenticator authenticator = authenticators().get(account.type);
		ATLAccountStore.Stored stored = stored(account);
		// a customTokens type keeps its tokens itself
		if (stored == null || !manages(self(), authenticator) || authenticator.type.customTokens) {
			bindFailure(response);
			return;
		}
		String token = ATLAccountStore.get().token(stored, authTokenType);
		if (token == null) {
			bindFailure(response);
			return;
		}
		Bundle result = new Bundle();
		result.putString(AccountManager.KEY_AUTHTOKEN, token);
		result.putString(AccountManager.KEY_ACCOUNT_NAME, account.name);
		result.putString(AccountManager.KEY_ACCOUNT_TYPE, account.type);
		response.onResult(result);
	}

	public void addAccount(IAccountManagerResponse response, String accountType) {
		if (accountType == null)
			throw new IllegalArgumentException("accountType is null");
		bindFailure(response);
	}

	public void startAddAccountSession(IAccountManagerResponse response, String accountType) {
		if (accountType == null)
			throw new IllegalArgumentException("accountType cannot be null");
		bindFailure(response);
	}

	private static void askAbout(IAccountManagerResponse response, Account account) {
		if (account == null)
			throw new IllegalArgumentException("account is null");
		bindFailure(response);
	}

	public void confirmCredentials(IAccountManagerResponse response, Account account) {
		askAbout(response, account);
	}

	public void updateCredentials(IAccountManagerResponse response, Account account) {
		askAbout(response, account);
	}

	public void startUpdateCredentialsSession(IAccountManagerResponse response, Account account) {
		askAbout(response, account);
	}

	public void isCredentialsUpdateSuggested(IAccountManagerResponse response, Account account) {
		askAbout(response, account);
	}

	public void editProperties(IAccountManagerResponse response, String accountType) {
		if (accountType == null)
			throw new IllegalArgumentException("accountType is null");
		enforceManages(accountType, "edit authenticator properites for account type");
		bindFailure(response);
	}

	/** No bundle can be a session's: none was ever started. */
	public void finishSession(IAccountManagerResponse response, Bundle sessionBundle) {
		if (sessionBundle == null || sessionBundle.size() == 0)
			throw new IllegalArgumentException("sessionBundle is empty");
		response.onError(AccountManager.ERROR_CODE_BAD_REQUEST, "failed to decrypt session bundle");
	}
}
