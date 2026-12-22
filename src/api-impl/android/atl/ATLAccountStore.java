package android.atl;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Slog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * The accounts' tables, in the registry's database so that an uninstall removes a package's in its
 * own transaction. SQL only: ATLAccounts has the rules. Nothing is cached, since other processes
 * on the prefix write too. Secrets are plain text, as on Android (:=general-todo::ATL-343=:).
 */
final class ATLAccountStore {
	private static final String TAG = "ATLAccountStore";
	private static final String[] CHILD_TABLES = {"account_data", "account_tokens", "account_visibility"};
	private static final String ACCOUNT_ID = "(SELECT _id FROM accounts WHERE name = ? AND type = ? AND owner = ?)";

	static final class Row {
		/** never another account's later, so a change through a stale row does nothing */
		final long id;
		final String name;
		final String type;
		/** the package whose authenticator the type was when the account was added */
		final String owner;

		Row(Cursor c) {
			id = c.getLong(0);
			name = c.getString(1);
			type = c.getString(2);
			owner = c.getString(3);
		}
	}

	private static ATLAccountStore instance;

	private final ATLRegistry registry;
	private final SQLiteDatabase db;

	static synchronized ATLAccountStore get() {
		if (instance == null)
			instance = new ATLAccountStore(ATLRegistry.get());
		return instance;
	}

	private ATLAccountStore(ATLRegistry registry) {
		this.registry = registry;
		db = registry.db;
		change(() -> {
			db.execSQL("CREATE TABLE IF NOT EXISTS accounts(_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, type TEXT NOT NULL, " +
			           "owner TEXT NOT NULL, password TEXT, previous_name TEXT, UNIQUE(name, type))");
			db.execSQL("CREATE TABLE IF NOT EXISTS account_data(account INTEGER NOT NULL, key TEXT NOT NULL, value TEXT, " +
			           "PRIMARY KEY(account, key))");
			db.execSQL("CREATE TABLE IF NOT EXISTS account_tokens(account INTEGER NOT NULL, type TEXT NOT NULL, token TEXT, " +
			           "PRIMARY KEY(account, type))");
			db.execSQL("CREATE TABLE IF NOT EXISTS account_visibility(account INTEGER NOT NULL, pkg TEXT NOT NULL, " +
			           "visibility INTEGER NOT NULL, PRIMARY KEY(account, pkg))");
			return true;
		});
		for (String suffix : new String[] {"", "-wal", "-shm"}) {
			try {
				Os.chmod(db.getPath() + suffix, 0600);
			} catch (ErrnoException e) {
				if (e.errno != OsConstants.ENOENT)
					Slog.w(TAG, "registry.sqlite" + suffix + " stays readable to other users", e);
			}
		}
	}

	/** One transaction, committed when body answers true. */
	private boolean change(BooleanSupplier body) {
		synchronized (registry) {
			db.beginTransactionNonExclusive();
			try {
				boolean done = body.getAsBoolean();
				if (done)
					db.setTransactionSuccessful();
				return done;
			} finally {
				db.endTransaction();
			}
		}
	}

	private String string(String query, String... args) {
		synchronized (registry) {
			try (Cursor c = db.rawQuery(query, args)) {
				return c.moveToFirst() ? c.getString(0) : null;
			}
		}
	}

	/**
	 * In the caller's write transaction: the accounts the package owns, and what others let it see.
	 * Works on a registry without the tables, so installs don't depend on this store opening.
	 */
	static void deletePackage(ATLRegistry registry, String name) {
		SQLiteDatabase db = registry.db;
		try (Cursor c = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'accounts'", null)) {
			if (!c.moveToFirst())
				return;
		}
		for (String table : CHILD_TABLES)
			db.execSQL("DELETE FROM " + table + " WHERE account IN (SELECT _id FROM accounts WHERE owner = ?)", new Object[] {name});
		db.execSQL("DELETE FROM accounts WHERE owner = ?", new Object[] {name});
		db.execSQL("DELETE FROM account_visibility WHERE pkg = ?", new Object[] {name});
	}

	/** In the order they were added; type null: all. */
	List<Row> accounts(String type) {
		List<Row> rows = new ArrayList<>();
		synchronized (registry) {
			try (Cursor c = db.rawQuery("SELECT _id, name, type, owner FROM accounts" + (type != null ? " WHERE type = ?" : "") +
			                                " ORDER BY _id",
			                            type != null ? new String[] {type} : null)) {
				while (c.moveToNext())
					rows.add(new Row(c));
			}
		}
		return rows;
	}

	Row account(String name, String type) {
		synchronized (registry) {
			try (Cursor c = db.rawQuery("SELECT _id, name, type, owner FROM accounts WHERE name = ? AND type = ?", new String[] {name, type})) {
				return c.moveToFirst() ? new Row(c) : null;
			}
		}
	}

	/** The installed package that has accounts of the type, or null. */
	String ownerOf(String type) {
		return string("SELECT owner FROM accounts WHERE type = ? AND owner IN (SELECT name FROM packages)", type);
	}

	/**
	 * False when the account exists, when more than maxOthers do, and when the owner was removed,
	 * reinstalled or beaten to the type since the caller looked it up.
	 */
	boolean insert(String name, String type, String owner, int ownerUid, String password, Map<String, String> data,
	               Map<String, Integer> visibility, int maxOthers) {
		return change(() -> {
			ATLRegistry.Row installed = registry.row(owner);
			String holder = ownerOf(type);
			if (installed == null || installed.generated || installed.uid != ownerUid || (holder != null && !holder.equals(owner))) {
				Slog.w(TAG, owner + " no longer owns " + type + ": account not added");
				return false;
			}
			if (account(name, type) != null || accounts(null).size() > maxOthers)
				return false;
			db.execSQL("INSERT INTO accounts(name, type, owner, password) VALUES(?, ?, ?, ?)", new Object[] {name, type, owner, password});
			long id = account(name, type).id;
			for (Map.Entry<String, String> entry : data.entrySet())
				db.execSQL("INSERT INTO account_data(account, key, value) VALUES(?, ?, ?)", new Object[] {id, entry.getKey(), entry.getValue()});
			for (Map.Entry<String, Integer> entry : visibility.entrySet())
				db.execSQL("INSERT INTO account_visibility(account, pkg, visibility) VALUES(?, ?, ?)",
				           new Object[] {id, entry.getKey(), entry.getValue()});
			return true;
		});
	}

	/** This and the changes below: false when the row is gone. */
	private boolean changeRow(Row row, Runnable body) {
		return change(() -> {
			if (string("SELECT 1 FROM accounts WHERE _id = ? AND name = ? AND owner = ?", Long.toString(row.id), row.name, row.owner) == null)
				return false;
			body.run();
			return true;
		});
	}

	boolean delete(Row row) {
		return changeRow(row, () -> {
			for (String table : CHILD_TABLES)
				db.execSQL("DELETE FROM " + table + " WHERE account = ?", new Object[] {row.id});
			db.execSQL("DELETE FROM accounts WHERE _id = ?", new Object[] {row.id});
		});
	}

	/** False too when the new name is taken. */
	boolean rename(Row row, String newName) {
		return change(() -> {
			Row now = account(row.name, row.type);
			if (now == null || now.id != row.id || account(newName, row.type) != null)
				return false;
			db.execSQL("UPDATE accounts SET name = ?, previous_name = ? WHERE _id = ?", new Object[] {newName, row.name, row.id});
			return true;
		});
	}

	/** Drops the account's tokens, as AOSP. */
	boolean setPassword(Row row, String password) {
		return changeRow(row, () -> {
			db.execSQL("UPDATE accounts SET password = ? WHERE _id = ?", new Object[] {password, row.id});
			db.execSQL("DELETE FROM account_tokens WHERE account = ?", new Object[] {row.id});
		});
	}

	boolean setData(Row row, String key, String value) {
		return changeRow(row, () -> db.execSQL("INSERT OR REPLACE INTO account_data(account, key, value) VALUES(?, ?, ?)",
		                                       new Object[] {row.id, key, value}));
	}

	boolean setToken(Row row, String tokenType, String token) {
		return changeRow(row, () -> db.execSQL("INSERT OR REPLACE INTO account_tokens(account, type, token) VALUES(?, ?, ?)",
		                                       new Object[] {row.id, tokenType, token}));
	}

	boolean setVisibility(Row row, String pkg, int visibility) {
		return changeRow(row, () -> db.execSQL("INSERT OR REPLACE INTO account_visibility(account, pkg, visibility) VALUES(?, ?, ?)",
		                                       new Object[] {row.id, pkg, visibility}));
	}

	void deleteToken(String type, String token) {
		change(() -> {
			db.execSQL("DELETE FROM account_tokens WHERE token = ? AND account IN (SELECT _id FROM accounts WHERE type = ?)",
			           new Object[] {token, type});
			return true;
		});
	}

	String password(String name, String type, String owner) {
		return string("SELECT password FROM accounts WHERE _id = " + ACCOUNT_ID, name, type, owner);
	}

	String data(String name, String type, String owner, String key) {
		return string("SELECT value FROM account_data WHERE account = " + ACCOUNT_ID + " AND key = ?", name, type, owner, key);
	}

	String token(String name, String type, String owner, String tokenType) {
		return string("SELECT token FROM account_tokens WHERE account = " + ACCOUNT_ID + " AND type = ?", name, type, owner, tokenType);
	}

	String previousName(String name, String type) {
		return string("SELECT previous_name FROM accounts WHERE name = ? AND type = ?", name, type);
	}

	/** By package, or by one of AccountManager's legacy keys. */
	Map<String, Integer> visibility(Row row) {
		Map<String, Integer> visibility = new HashMap<>();
		synchronized (registry) {
			try (Cursor c = db.rawQuery("SELECT pkg, visibility FROM account_visibility WHERE account = ?", new String[] {Long.toString(row.id)})) {
				while (c.moveToNext())
					visibility.put(c.getString(0), c.getInt(1));
			}
		}
		return visibility;
	}
}
