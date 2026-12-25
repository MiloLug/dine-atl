// SPDX-License-Identifier: MIT
package android.atl;

import android.content.ContentValues;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageCodec;
import android.content.pm.PackageParser;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteDatabaseLockedException;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The installed packages of a prefix, in an SQLite database that every process on it shares. Only
 * ATLInstaller writes packages. All paths in it are relative to the prefix, which may move.
 */
public final class ATLRegistry {
	private static final String TAG = "ATLRegistry";
	private static final int SCHEMA_VERSION = 1;
	private static final int FIRST_UID = 10000;
	private static final long LOCK_TIMEOUT_MS = 60_000;
	private static final long STAGING_AGE_MS = 24 * 3600 * 1000L;

	private static final String[] SCHEMA = {
		"CREATE TABLE packages (name TEXT PRIMARY KEY NOT NULL, uid INTEGER NOT NULL UNIQUE, version_code INTEGER NOT NULL,"
		    + " version_name TEXT, apks TEXT, generated INTEGER NOT NULL, fake_signature INTEGER NOT NULL, installer TEXT,"
		    + " first_install_time INTEGER NOT NULL, last_update_time INTEGER NOT NULL, parse_version INTEGER NOT NULL,"
		    + " parsed BLOB NOT NULL, generation INTEGER NOT NULL)",
		"CREATE TABLE component_actions (pkg TEXT NOT NULL, kind TEXT NOT NULL, component TEXT NOT NULL, action TEXT NOT NULL)",
		"CREATE INDEX component_actions_action ON component_actions (action)",
		"CREATE INDEX component_actions_pkg ON component_actions (pkg)",
		"CREATE TABLE authorities (pkg TEXT NOT NULL, authority TEXT NOT NULL)",
		"CREATE INDEX authorities_authority ON authorities (authority)",
	};
	private static final String PERMISSIONS =
	    "CREATE TABLE IF NOT EXISTS permissions (pkg TEXT NOT NULL, name TEXT NOT NULL, flags INTEGER NOT NULL, PRIMARY KEY (pkg, name))";

	private static final String[] ROW_COLUMNS = {
		"name", "uid", "version_code", "version_name", "apks", "generated", "fake_signature", "installer",
		"first_install_time", "last_update_time", "generation"
	};
	private static final String[] ENTRY_COLUMNS = append(ROW_COLUMNS, "parse_version", "parsed");

	private static ATLRegistry instance;

	private final File prefix = ATLPaths.prefix_dir;
	private final SQLiteDatabase db;
	private final HashMap<String, Entry> entries = new HashMap<>(); // guarded by itself: the last one read of each package

	private ATLRegistry() {
		db = open(new File(prefix, "registry.sqlite"));
		try {
			create();
			for (File dir : new File[] {file("apps"), file("data"), stagingDir(), trashDir()})
				if (!dir.isDirectory() && !dir.mkdir() && !dir.isDirectory())
					throw new IllegalStateException("can't make " + dir);
			sweep();
		} catch (RuntimeException | Error e) {
			db.close();
			throw e;
		}
	}

	public static synchronized ATLRegistry get() {
		if (instance == null)
			instance = new ATLRegistry();
		return instance;
	}

	/** One row of the packages table, as it was when read. */
	public static final class Row {
		public final String name;
		public final int uid;
		public final int versionCode;
		public final String versionName;
		/** Relative to the prefix, the base first; null for a generated package. */
		public final String[] apks;
		public final boolean generated;
		public final boolean fakeSignature;
		public final String installer;
		public final long firstInstallTime;
		public final long lastUpdateTime;
		/** New for each write of the row. */
		public final long generation;

		// c has ROW_COLUMNS first
		private Row(Cursor c) {
			name = c.getString(0);
			uid = c.getInt(1);
			versionCode = c.getInt(2);
			versionName = c.getString(3);
			String paths = c.getString(4);
			apks = paths != null ? paths.split(":") : null;
			generated = c.getInt(5) != 0;
			fakeSignature = c.getInt(6) != 0;
			installer = c.getString(7);
			firstInstallTime = c.getLong(8);
			lastUpdateTime = c.getLong(9);
			generation = c.getLong(10);
		}
	}

	/** A row and its parsed package. */
	public static final class Entry {
		public final Row row;
		public final PackageParser.Package pkg;

		private Entry(Row row, PackageParser.Package pkg) {
			this.row = row;
			this.pkg = pkg;
		}
	}

	private static String[] append(String[] first, String... rest) {
		String[] all = Arrays.copyOf(first, first.length + rest.length);
		System.arraycopy(rest, 0, all, first.length, rest.length);
		return all;
	}

	private static void restrict(File file) {
		try {
			try {
				// SQLite gives its other files this one's mode
				Os.close(Os.open(file.getPath(), OsConstants.O_CREAT | OsConstants.O_EXCL | OsConstants.O_RDWR, 0600));
			} catch (ErrnoException e) {
				if (e.errno != OsConstants.EEXIST)
					throw e;
				Os.chmod(file.getPath(), 0600);
			}
		} catch (ErrnoException e) {
			throw new IllegalStateException("can't make " + file, e);
		}
	}

	private static SQLiteDatabase open(File file) {
		restrict(file);
		long end = SystemClock.uptimeMillis() + LOCK_TIMEOUT_MS;
		while (true) {
			SQLiteDatabase db = null;
			try {
				db = SQLiteDatabase.openDatabase(file.getPath(), SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.CREATE_IF_NECESSARY
				                                                    | SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING, "FULL");
				// the switch to WAL fails while another process has the new file open
				if (isWal(db))
					return db;
				db.close();
			} catch (SQLiteDatabaseLockedException e) {
				if (db != null)
					db.close();
			}
			if (SystemClock.uptimeMillis() > end)
				throw new IllegalStateException(file + " stays locked");
			SystemClock.sleep(20);
		}
	}

	private static boolean isWal(SQLiteDatabase db) {
		db.beginTransactionNonExclusive();
		try (Cursor c = db.rawQuery("PRAGMA journal_mode", null)) {
			return c.moveToFirst() && "wal".equalsIgnoreCase(c.getString(0));
		} finally {
			db.endTransaction();
		}
	}

	/** Takes the write lock, which another process may hold for longer than SQLite waits; end it with endTransaction. */
	void beginWrite() {
		long end = SystemClock.uptimeMillis() + LOCK_TIMEOUT_MS;
		while (true) {
			try {
				db.beginTransactionNonExclusive();
				return;
			} catch (SQLiteDatabaseLockedException e) {
				if (SystemClock.uptimeMillis() > end)
					throw e;
			}
		}
	}

	void write(Runnable change) {
		beginWrite();
		try {
			change.run();
			db.setTransactionSuccessful();
		} finally {
			db.endTransaction();
		}
	}

	SQLiteDatabase database() {
		return db;
	}

	boolean hasTable(String table) {
		try (Cursor c = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", new String[] {table})) {
			return c.moveToFirst();
		}
	}

	private void create() {
		if (!hasTable("meta") || !hasTable("permissions")) {
			beginWrite();
			try {
				if (!hasTable("meta")) {
					db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY NOT NULL, value INTEGER NOT NULL)");
					setMeta("schema_version", SCHEMA_VERSION);
					setMeta("next_uid", FIRST_UID);
					setMeta("next_serial", 1);
					for (String statement : SCHEMA)
						db.execSQL(statement);
					for (String name : ATLGStub.PACKAGES)
						insertGenerated(name, takeUid());
				}
				checkSchema();
				db.execSQL(PERMISSIONS);
				db.setTransactionSuccessful();
			} finally {
				db.endTransaction();
			}
		}
		checkSchema();
	}

	private void checkSchema() {
		long version = meta("schema_version");
		if (version != SCHEMA_VERSION)
			throw new IllegalStateException(db.getPath() + " has schema version " + version + ", not " + SCHEMA_VERSION);
	}

	private long meta(String key) {
		try (Cursor c = db.rawQuery("SELECT value FROM meta WHERE key = ?", new String[] {key})) {
			if (!c.moveToFirst())
				throw new IllegalStateException(db.getPath() + " has no " + key);
			return c.getLong(0);
		}
	}

	private void setMeta(String key, long value) {
		db.execSQL("INSERT OR REPLACE INTO meta (key, value) VALUES (?, ?)", new Object[] {key, value});
	}

	public synchronized void setInstaller(String name, String installer) {
		db.execSQL("UPDATE packages SET installer = ? WHERE name = ?", new Object[] {installer, name});
	}

	// from here to authorities(): for a writer, inside beginWrite

	private long take(String key) {
		long value = meta(key);
		setMeta(key, value + 1);
		return value;
	}

	int takeUid() {
		return (int)take("next_uid");
	}

	long takeSerial() {
		return take("next_serial");
	}

	void insertGenerated(String name, int uid) {
		long now = System.currentTimeMillis();
		insert(ATLGStub.parse(name), uid, null, false, null, now, now, takeSerial());
	}

	/** apks is null for a generated package. Replaces the package's row and what is found by it. */
	void insert(PackageParser.Package pkg, int uid, String[] apks, boolean fakeSignature, String installer, long firstInstallTime,
	            long lastUpdateTime, long generation) {
		ContentValues values = new ContentValues();
		values.put("name", pkg.packageName);
		values.put("uid", uid);
		values.put("version_code", pkg.mVersionCode);
		values.put("version_name", pkg.mVersionName);
		values.put("apks", apks != null ? String.join(":", apks) : null);
		values.put("generated", apks == null ? 1 : 0);
		values.put("fake_signature", fakeSignature ? 1 : 0);
		values.put("installer", installer);
		values.put("first_install_time", firstInstallTime);
		values.put("last_update_time", lastUpdateTime);
		values.put("generation", generation);
		putParsed(values, pkg);
		db.replaceOrThrow("packages", null, values);
		deleteLookups(pkg.packageName);
		insertLookups(pkg);
	}

	private static void putParsed(ContentValues values, PackageParser.Package pkg) {
		values.put("parse_version", PackageCodec.PARSE_VERSION);
		values.put("parsed", PackageCodec.marshall(pkg));
	}

	void delete(String name) {
		db.delete("packages", "name = ?", new String[] {name});
		deleteLookups(name);
	}

	private void deleteLookups(String name) {
		db.delete("component_actions", "pkg = ?", new String[] {name});
		db.delete("authorities", "pkg = ?", new String[] {name});
	}

	private void insertLookups(PackageParser.Package pkg) {
		insertActions(pkg.packageName, "activity", pkg.activities);
		insertActions(pkg.packageName, "receiver", pkg.receivers);
		insertActions(pkg.packageName, "service", pkg.services);
		insertActions(pkg.packageName, "provider", pkg.providers);
		for (String authority : authorities(pkg))
			db.execSQL("INSERT INTO authorities (pkg, authority) VALUES (?, ?)", new Object[] {pkg.packageName, authority});
	}

	private void insertActions(String name, String kind, List<? extends PackageParser.Component<? extends PackageParser.IntentInfo>> components) {
		for (PackageParser.Component<? extends PackageParser.IntentInfo> component : components) {
			Set<String> actions = new TreeSet<>();
			for (PackageParser.IntentInfo filter : component.intents)
				for (int i = 0; i < filter.countActions(); i++)
					actions.add(filter.getAction(i));
			for (String action : actions)
				db.execSQL("INSERT INTO component_actions (pkg, kind, component, action) VALUES (?, ?, ?, ?)",
				           new Object[] {name, kind, component.className, action});
		}
	}

	static Set<String> authorities(PackageParser.Package pkg) {
		Set<String> authorities = new TreeSet<>();
		for (PackageParser.Provider provider : pkg.providers) {
			ProviderInfo info = provider.info;
			if (info.authority != null)
				for (String authority : info.authority.split(";"))
					if (!authority.isEmpty())
						authorities.add(authority);
		}
		return authorities;
	}

	private List<Row> rows(String where, String... args) {
		List<Row> rows = new ArrayList<>();
		try (Cursor c = db.query("packages", ROW_COLUMNS, where, args, null, null, "name")) {
			while (c.moveToNext())
				rows.add(new Row(c));
		}
		return rows;
	}

	public List<Row> rows() {
		return rows(null);
	}

	public List<Row> rowsForUid(int uid) {
		return rows("uid = ?", String.valueOf(uid));
	}

	public Row row(String name) {
		if (name == null)
			return null;
		List<Row> rows = rows("name = ?", name);
		return rows.isEmpty() ? null : rows.get(0);
	}

	/** The package whose APKs have the same bytes as apks, base first; null for none. */
	public Row rowHolding(File[] apks) {
		for (Row row : rows())
			if (!row.generated && holds(row, apks))
				return row;
		return null;
	}

	private boolean holds(Row row, File[] apks) {
		if (row.apks.length != apks.length)
			return false;
		for (int i = 0; i < apks.length; i++)
			if (file(row.apks[i]).length() != apks[i].length())
				return false;
		for (int i = 0; i < apks.length; i++)
			if (!ATLInstaller.sameBytes(file(row.apks[i]).getPath(), apks[i].getPath()))
				return false;
		return true;
	}

	public PackageParser.Package pkg(String name) {
		Entry entry = entry(name);
		return entry != null ? entry.pkg : null;
	}

	public Entry entry(String name) {
		Row row = row(name);
		return row != null ? entry(row) : null;
	}

	/** The row's package, or the current row with its own when row was replaced meanwhile; null when it is gone. */
	public Entry entry(Row row) {
		synchronized (entries) {
			Entry known = entries.get(row.name);
			if (known != null && known.row.generation == row.generation)
				return known;
		}
		Entry read = read(row.name);
		while (read == null) {
			if (row(row.name) == null)
				return null;
			PackageParser.Package pkg = parseAgain(row.name);
			if (pkg == null)
				return null;
			read = read(row.name);
		}
		synchronized (entries) {
			Entry known = entries.get(row.name);
			if (known != null && known.row.generation >= read.row.generation)
				return known;
			entries.put(row.name, read);
			return read;
		}
	}

	void forget(String name) {
		synchronized (entries) {
			entries.remove(name);
		}
	}

	// null for no row, and for one that another PARSE_VERSION wrote
	private Entry read(String name) {
		Row row;
		byte[] parsed;
		try (Cursor c = db.query("packages", ENTRY_COLUMNS, "name = ?", new String[] {name}, null, null, null)) {
			if (!c.moveToFirst() || c.getInt(ROW_COLUMNS.length) != PackageCodec.PARSE_VERSION)
				return null;
			row = new Row(c);
			parsed = c.getBlob(ROW_COLUMNS.length + 1);
		}
		PackageParser.Package pkg = PackageCodec.unmarshall(parsed);
		ApplicationInfo info = pkg.applicationInfo;
		info.uid = row.uid;
		info.dataDir = dataDir(row.name).getPath();
		if (row.generated) {
			info.sourceDir = ATLPaths.gstub_jar.getPath();
		} else {
			info.sourceDir = file(row.apks[0]).getPath();
			info.nativeLibraryDir = new File(info.dataDir, "lib").getPath();
			if (row.apks.length > 1) {
				info.splitSourceDirs = new String[row.apks.length - 1];
				for (int i = 1; i < row.apks.length; i++)
					info.splitSourceDirs[i - 1] = file(row.apks[i]).getPath();
				info.splitPublicSourceDirs = info.splitSourceDirs.clone();
			}
		}
		info.publicSourceDir = info.sourceDir;
		pkg.mPath = pkg.mScanPath = info.sourceDir;
		return new Entry(row, pkg);
	}

	// null when it can't be parsed; a row that another process replaced meanwhile stays
	private PackageParser.Package parseAgain(String name) {
		Row row = row(name);
		if (row == null)
			return null;
		PackageParser.Package pkg;
		try {
			pkg = row.generated ? ATLGStub.parse(name) : ATLInstaller.parse(file(row.apks[0]));
		} catch (IOException | IllegalArgumentException e) {
			Log.e(TAG, "can't parse " + name + " again", e);
			return null;
		}
		beginWrite();
		try {
			ContentValues values = new ContentValues();
			values.put("generation", takeSerial());
			putParsed(values, pkg);
			if (db.update("packages", values, "name = ? AND generation = ?", new String[] {name, String.valueOf(row.generation)}) == 1) {
				deleteLookups(name);
				insertLookups(pkg);
				db.setTransactionSuccessful();
			}
		} finally {
			db.endTransaction();
		}
		return pkg;
	}

	/** The packages with a component of kind (activity, receiver, service, provider) that has a filter for action. */
	public Set<String> packagesWithAction(String kind, String action) {
		Set<String> names = new TreeSet<>();
		try (Cursor c = db.rawQuery("SELECT DISTINCT pkg FROM component_actions WHERE action = ? AND kind = ?", new String[] {action, kind})) {
			while (c.moveToNext())
				names.add(c.getString(0));
		}
		return names;
	}

	/** Null for none. */
	public String packageForAuthority(String authority) {
		if (authority == null)
			return null;
		try (Cursor c = db.rawQuery("SELECT pkg FROM authorities WHERE authority = ?", new String[] {authority})) {
			return c.moveToFirst() ? c.getString(0) : null;
		}
	}

	/** The stored answers by permission; ATLPermissions knows what they mean. */
	public Map<String, Integer> permissionFlags(String name) {
		Map<String, Integer> flags = new HashMap<>();
		try (Cursor c = db.rawQuery("SELECT name, flags FROM permissions WHERE pkg = ?", new String[] {name})) {
			while (c.moveToNext())
				flags.put(c.getString(0), c.getInt(1));
		}
		return flags;
	}

	/** The file at a path relative to the prefix. */
	public File file(String path) {
		return new File(prefix, path);
	}

	public File dataDir(String name) {
		return file("data/" + name);
	}

	File packageDir(String name) {
		return file("apps/" + name);
	}

	File stagingDir() {
		return file("apps/.staging");
	}

	File trashDir() {
		return file(".trash");
	}

	/** Of a file or a directory. */
	public static void fsync(File file) throws IOException {
		try {
			FileDescriptor fd = Os.open(file.getPath(), OsConstants.O_RDONLY, 0);
			try {
				Os.fsync(fd);
			} finally {
				Os.close(fd);
			}
		} catch (ErrnoException e) {
			throw new IOException("can't sync " + file, e);
		}
	}

	private static File[] list(File dir) {
		File[] files = dir.listFiles();
		return files != null ? files : new File[0];
	}

	private Set<File> versionDirs() {
		Set<File> dirs = new HashSet<>();
		for (Row row : rows("generated = 0"))
			dirs.add(file(row.apks[0]).getParentFile());
		return dirs;
	}

	private List<File> strayVersions() {
		Set<File> named = versionDirs();
		List<File> strays = new ArrayList<>();
		for (File dir : list(file("apps")))
			if (!dir.getName().startsWith("."))
				for (File version : list(dir))
					if (!named.contains(version))
						strays.add(version);
		return strays;
	}

	/* What killed processes left. Every move into or out of apps/ and data/ holds the write lock until its
	 * commit, so under the lock, and only there, a stray file belongs to nobody. */
	private void sweep() {
		long old = System.currentTimeMillis() - STAGING_AGE_MS;
		for (File staged : list(stagingDir()))
			if (staged.lastModified() < old)
				ATLInstaller.deleteDir(staged);
		if (list(trashDir()).length > 0 || !strayVersions().isEmpty()) {
			beginWrite();
			try {
				for (File trash : list(trashDir()))
					if (restore(trash))
						ATLInstaller.deleteDir(trash);
				for (File version : strayVersions())
					ATLInstaller.deleteDir(version);
			} finally {
				db.endTransaction();
			}
		}
	}

	// an uninstall that ended before its commit; false when what it holds has to stay
	private boolean restore(File trash) {
		int dash = trash.getName().lastIndexOf('-');
		String name = dash > 0 ? trash.getName().substring(0, dash) : null;
		Row row = row(name);
		return row == null || row.generated || putBack(trash, name);
	}

	/** Moves what trash holds of the package into the places that are free; false when a move failed. */
	boolean putBack(File trash, String name) {
		boolean apps = move(new File(trash, "apps"), packageDir(name));
		return move(new File(trash, "data"), dataDir(name)) && apps;
	}

	private static boolean move(File from, File to) {
		if (to.exists() || !from.exists() || from.renameTo(to))
			return true;
		Log.e(TAG, "can't move " + from + " back");
		return false;
	}
}
