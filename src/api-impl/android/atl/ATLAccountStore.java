// SPDX-License-Identifier: MIT
package android.atl;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The accounts, in the registry's database. Other processes write there too, so a write names its
 * account by the _id, which is never used twice, and does nothing when that account is gone.
 */
final class ATLAccountStore {
	private static final String[] SCHEMA = {
		"CREATE TABLE IF NOT EXISTS accounts (_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, type TEXT NOT NULL,"
		    + " owner TEXT NOT NULL, password TEXT, previous_name TEXT, UNIQUE (name, type))",
		"CREATE TABLE IF NOT EXISTS account_data (account INTEGER NOT NULL, key TEXT NOT NULL, value TEXT, PRIMARY KEY (account, key))",
		"CREATE TABLE IF NOT EXISTS account_tokens (account INTEGER NOT NULL, type TEXT NOT NULL, token TEXT, PRIMARY KEY (account, type))",
		"CREATE TABLE IF NOT EXISTS account_visibility (account INTEGER NOT NULL, pkg TEXT NOT NULL, visibility INTEGER NOT NULL,"
		    + " PRIMARY KEY (account, pkg))",
	};
	private static final String[] DETAILS = {"account_data", "account_tokens", "account_visibility"};
	private static final String[] COLUMNS = {"_id", "name", "type", "owner"};

	private static ATLAccountStore instance;

	private final ATLRegistry registry = ATLRegistry.get();
	private final SQLiteDatabase db = registry.database();

	private ATLAccountStore() {
		if (exists(registry))
			return;
		registry.beginWrite();
		try {
			for (String statement : SCHEMA)
				db.execSQL(statement);
			db.setTransactionSuccessful();
		} finally {
			db.endTransaction();
		}
	}

	/** Makes the tables at the first call, which fails with an SQLException when it can't. */
	static synchronized ATLAccountStore get() {
		if (instance == null)
			instance = new ATLAccountStore();
		return instance;
	}

	/** Whether the tables were ever made. */
	static boolean exists(ATLRegistry registry) {
		return registry.hasTable("accounts");
	}

	static final class Stored {
		final long id;
		final Account account;
		/** The authenticator's package. */
		final String owner;

		private Stored(Cursor c) {
			id = c.getLong(0);
			account = new Account(c.getString(1), c.getString(2));
			owner = c.getString(3);
		}
	}

	private List<Stored> query(String where, String... args) {
		List<Stored> found = new ArrayList<>();
		try (Cursor c = db.query("accounts", COLUMNS, where, args, null, null, "_id")) {
			while (c.moveToNext())
				found.add(new Stored(c));
		}
		return found;
	}

	/** Null for none. */
	Stored account(String name, String type) {
		if (name == null || type == null)
			return null;
		List<Stored> found = query("name = ? AND type = ?", name, type);
		return found.isEmpty() ? null : found.get(0);
	}

	List<Stored> ofType(String type) {
		return query("type = ?", type);
	}

	List<Stored> ofOwner(String owner) {
		return query("owner = ?", owner);
	}

	/** The package that holds the accounts of each type there are accounts of. */
	Map<String, String> owners() {
		Map<String, String> owners = new HashMap<>();
		try (Cursor c = db.rawQuery("SELECT DISTINCT type, owner FROM accounts", null)) {
			while (c.moveToNext())
				owners.put(c.getString(0), c.getString(1));
		}
		return owners;
	}

	private String string(String sql, String... args) {
		try (Cursor c = db.rawQuery(sql, args)) {
			return c.moveToFirst() ? c.getString(0) : null;
		}
	}

	String password(Stored account) {
		return string("SELECT password FROM accounts WHERE _id = ?", String.valueOf(account.id));
	}

	String previousName(Stored account) {
		return string("SELECT previous_name FROM accounts WHERE _id = ?", String.valueOf(account.id));
	}

	String data(Stored account, String key) {
		return string("SELECT value FROM account_data WHERE account = ? AND key = ?", String.valueOf(account.id), key);
	}

	String token(Stored account, String type) {
		return string("SELECT token FROM account_tokens WHERE account = ? AND type = ?", String.valueOf(account.id), type);
	}

	/** By package or PACKAGE_NAME_KEY_LEGACY_* key. */
	Map<String, Integer> visibility(Stored account) {
		Map<String, Integer> visibility = new HashMap<>();
		try (Cursor c = db.rawQuery("SELECT pkg, visibility FROM account_visibility WHERE account = ?", new String[] {String.valueOf(account.id)})) {
			while (c.moveToNext())
				visibility.put(c.getString(0), c.getInt(1));
		}
		return visibility;
	}

	static boolean isLegacyKey(String pkg) {
		return AccountManager.PACKAGE_NAME_KEY_LEGACY_VISIBLE.equals(pkg) || AccountManager.PACKAGE_NAME_KEY_LEGACY_NOT_VISIBLE.equals(pkg);
	}

	private boolean isOwner(String pkg, int uid, String type) {
		ATLRegistry.Row row = registry.row(pkg);
		return row != null && row.uid == uid && !row.generated && query("type = ? AND owner <> ?", type, pkg).isEmpty();
	}

	/**
	 * False when owner isn't installed with ownerUid or is a generated package, another package holds the type,
	 * the account exists, or there are more than maxOthers accounts.
	 */
	boolean insert(String name, String type, String owner, int ownerUid, String password, Map<String, String> data,
	               Map<String, Integer> visibility, int maxOthers) {
		registry.beginWrite();
		try {
			if (!isOwner(owner, ownerUid, type) || account(name, type) != null || query(null).size() > maxOthers)
				return false;
			ContentValues values = new ContentValues();
			values.put("name", name);
			values.put("type", type);
			values.put("owner", owner);
			values.put("password", password);
			long id = db.insertOrThrow("accounts", null, values);
			for (Map.Entry<String, String> entry : data.entrySet())
				put("account_data", "key", entry.getKey(), "value", entry.getValue(), id);
			for (Map.Entry<String, Integer> entry : visibility.entrySet())
				if (isLegacyKey(entry.getKey()) || registry.row(entry.getKey()) != null)
					put("account_visibility", "pkg", entry.getKey(), "visibility", entry.getValue(), id);
			db.setTransactionSuccessful();
			return true;
		} finally {
			db.endTransaction();
		}
	}

	private void put(String table, String keyColumn, String key, String valueColumn, Object value, long id) {
		db.execSQL("INSERT OR REPLACE INTO " + table + " (account, " + keyColumn + ", " + valueColumn
		               + ") SELECT _id, ?, ? FROM accounts WHERE _id = ?",
		           new Object[] {key, value, id});
	}

	void setData(Stored account, String key, String value) {
		registry.write(() -> put("account_data", "key", key, "value", value, account.id));
	}

	void setToken(Stored account, String type, String token) {
		registry.write(() -> put("account_tokens", "type", type, "token", token, account.id));
	}

	/** False when the account is gone, or pkg is neither installed nor a legacy key. */
	boolean setVisibility(Stored account, String pkg, int visibility) {
		registry.beginWrite();
		try {
			if (query("_id = ?", String.valueOf(account.id)).isEmpty() || !(isLegacyKey(pkg) || registry.row(pkg) != null))
				return false;
			put("account_visibility", "pkg", pkg, "visibility", visibility, account.id);
			db.setTransactionSuccessful();
			return true;
		} finally {
			db.endTransaction();
		}
	}

	/** Drops the tokens too. False when the account is gone. */
	boolean setPassword(Stored account, String password) {
		String[] id = {String.valueOf(account.id)};
		ContentValues values = new ContentValues();
		values.put("password", password);
		registry.beginWrite();
		try {
			db.delete("account_tokens", "account = ?", id);
			if (db.update("accounts", values, "_id = ?", id) == 0)
				return false;
			db.setTransactionSuccessful();
			return true;
		} finally {
			db.endTransaction();
		}
	}

	/** False when the account is gone or the name is taken. */
	boolean rename(Stored account, String newName) {
		ContentValues values = new ContentValues();
		values.put("name", newName);
		values.put("previous_name", account.account.name);
		registry.beginWrite();
		try {
			if (account(newName, account.account.type) != null || db.update("accounts", values, "_id = ?", new String[] {String.valueOf(account.id)}) == 0)
				return false;
			db.setTransactionSuccessful();
			return true;
		} finally {
			db.endTransaction();
		}
	}

	/** False when the account is gone. */
	boolean remove(Stored account) {
		registry.beginWrite();
		try {
			if (delete(db, "_id = ?", String.valueOf(account.id)) == 0)
				return false;
			db.setTransactionSuccessful();
			return true;
		} finally {
			db.endTransaction();
		}
	}

	void invalidateToken(String accountType, String token) {
		registry.write(() -> db.delete("account_tokens", "token = ? AND account IN (SELECT _id FROM accounts WHERE type = ?)", new String[] {token, accountType}));
	}

	private static int delete(SQLiteDatabase db, String where, String arg) {
		for (String table : DETAILS)
			db.delete(table, "account IN (SELECT _id FROM accounts WHERE " + where + ")", new String[] {arg});
		return db.delete("accounts", where, new String[] {arg});
	}

	/** Deletes the package's accounts and what it was shown, in the caller's transaction. */
	static void removePackage(ATLRegistry registry, String name) {
		if (!exists(registry))
			return;
		SQLiteDatabase db = registry.database();
		delete(db, "owner = ?", name);
		db.delete("account_visibility", "pkg = ?", new String[] {name});
	}
}
