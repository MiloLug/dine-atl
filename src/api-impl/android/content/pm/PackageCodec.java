/* SPDX-License-Identifier: MIT */
package android.content.pm;

import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.PatternMatcher;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * The stored form of a parsed package: ATLRegistry keeps it, so that an app starts without a parse
 * of its APK.
 */
public final class PackageCodec {
	/**
	 * The version of the bytes and of what ATLInstaller.parse makes of a manifest. Raise it with every change
	 * of either, of a listed class or of its parcel code, or of Parcel's layout: rows with another
	 * number are parsed again, rows with the same one are trusted.
	 */
	public static final int PARSE_VERSION = 7;

	/** {@link #fieldsHash()} of the current classes. A new field is stored or added to SKIPPED. */
	public static final String FIELDS_HASH = "044a353e131ebca8044b2eed054668d7c45ae8d493d0626db626252aa1c454ab";

	/** Every class whose fields are stored. */
	public static final Class<?>[] CLASSES = {
	    PackageParser.Package.class,
	    PackageParser.Component.class,
	    PackageParser.Activity.class,
	    PackageParser.Service.class,
	    PackageParser.Provider.class,
	    PackageParser.Instrumentation.class,
	    PackageParser.Permission.class,
	    PackageParser.PermissionGroup.class,
	    PackageParser.IntentInfo.class,
	    PackageParser.ActivityIntentInfo.class,
	    PackageParser.ServiceIntentInfo.class,
	    PackageParser.ProviderIntentInfo.class,
	    IntentFilter.class,
	    IntentFilter.AuthorityEntry.class,
	    PatternMatcher.class,
	    PathPermission.class,
	    PackageItemInfo.class,
	    ApplicationInfo.class,
	    ComponentInfo.class,
	    ActivityInfo.class,
	    ServiceInfo.class,
	    ProviderInfo.class,
	    PermissionInfo.class,
	    PermissionGroupInfo.class,
	    InstrumentationInfo.class,
	    FeatureInfo.class,
	    ConfigurationInfo.class,
	    Signature.class,
	};

	/** The fields of these classes that are not stored. */
	public static final List<String> SKIPPED = Collections.unmodifiableList(Arrays.asList(
	    "PackageParser$Package.mExtras",
	    "PackageParser$Package.mOperationPending",
	    "PackageParser$Package.manifestDigest",
	    "PackageParser$Package.mSigningKeys",
	    "PackageParser$Package.mKeySetMapping",
	    "PackageParser$Component.componentName",
	    "PackageParser$Component.componentShortName",
	    "PackageParser$Permission.group",
	    "Signature.mCertificateChain",
	    "Signature.mFlags"));

	// The components refer to the package's one ApplicationInfo, which is written once.
	private static final int INFO_FLAGS = Parcelable.PARCELABLE_ELIDE_DUPLICATES;

	private static final int BUNDLE_NONE = 0;
	private static final int BUNDLE_SHARED = 1;
	private static final int BUNDLE_OWN = 2;

	private PackageCodec() {}

	public static String fieldsHash() {
		TreeSet<String> lines = new TreeSet<>();
		for (Class<?> c : CLASSES) {
			for (Field f : c.getDeclaredFields()) {
				if (!Modifier.isStatic(f.getModifiers()))
					lines.add(c.getName() + "." + f.getName() + ":" + f.getType().getName() + "\n");
			}
		}
		MessageDigest digest;
		try {
			digest = MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
		for (String line : lines)
			digest.update(line.getBytes(StandardCharsets.UTF_8));
		StringBuilder hex = new StringBuilder();
		for (byte b : digest.digest())
			hex.append(String.format("%02x", b & 0xff));
		return hex.toString();
	}

	public static byte[] marshall(PackageParser.Package pkg) {
		Parcel out = Parcel.obtain();
		try {
			out.writeInt(PARSE_VERSION);
			writePackage(out, pkg);
			return out.marshall();
		} finally {
			out.recycle();
		}
	}

	/** @throws IllegalArgumentException if another version of this class wrote the bytes */
	public static PackageParser.Package unmarshall(byte[] bytes) {
		Parcel in = Parcel.obtain();
		try {
			in.unmarshall(bytes, 0, bytes.length);
			int version = in.readInt();
			if (version != PARSE_VERSION)
				throw new IllegalArgumentException("parse version " + version + ", not " + PARSE_VERSION);
			PackageParser.Package pkg = readPackage(in);
			if (in.dataAvail() != 0)
				throw new IllegalArgumentException(in.dataAvail() + " bytes after package " + pkg.packageName);
			return pkg;
		} finally {
			in.recycle();
		}
	}

	private static void writePackage(Parcel out, PackageParser.Package pkg) {
		out.writeString(pkg.packageName);
		pkg.applicationInfo.writeToParcel(out, 0);
		writeBundle(out, pkg.mAppMetaData, pkg.applicationInfo.metaData);
		out.writeString(pkg.mPath);
		out.writeString(pkg.mScanPath);
		out.writeInt(pkg.mVersionCode);
		out.writeString(pkg.mVersionName);
		out.writeString(pkg.mSharedUserId);
		out.writeInt(pkg.mSharedUserLabel);
		out.writeTypedArray(pkg.mSignatures, 0);
		out.writeInt(pkg.mPreferredOrder);
		out.writeBoolean(pkg.mDidDexOpt);
		out.writeInt(pkg.installLocation);
		out.writeBoolean(pkg.mRequiredForAllUsers);
		out.writeString(pkg.mRestrictedAccountType);
		out.writeString(pkg.mRequiredAccountType);
		out.writeString(pkg.mRealPackage);
		out.writeStringList(pkg.mOriginalPackages);
		out.writeStringList(pkg.mAdoptPermissions);
		out.writeStringList(pkg.protectedBroadcasts);
		out.writeStringList(pkg.libraryNames);
		out.writeStringList(pkg.usesLibraries);
		out.writeStringList(pkg.usesOptionalLibraries);
		out.writeStringArray(pkg.usesLibraryFiles);
		out.writeStringList(pkg.requestedPermissions);
		for (Boolean required : pkg.requestedPermissionsRequired)
			out.writeBoolean(required);
		out.writeTypedList(pkg.configPreferences);
		out.writeTypedList(pkg.reqFeatures);

		out.writeInt(pkg.permissions.size());
		for (PackageParser.Permission p : pkg.permissions) {
			p.info.writeToParcel(out, INFO_FLAGS);
			out.writeBoolean(p.tree);
			writeBundle(out, p.metaData, p.info.metaData);
		}
		out.writeInt(pkg.permissionGroups.size());
		for (PackageParser.PermissionGroup g : pkg.permissionGroups) {
			g.info.writeToParcel(out, INFO_FLAGS);
			writeBundle(out, g.metaData, g.info.metaData);
		}
		writeActivities(out, pkg.activities);
		writeActivities(out, pkg.receivers);
		out.writeInt(pkg.services.size());
		for (PackageParser.Service s : pkg.services) {
			s.info.writeToParcel(out, INFO_FLAGS);
			writeComponent(out, s, s.info);
		}
		out.writeInt(pkg.providers.size());
		for (PackageParser.Provider p : pkg.providers) {
			p.info.writeToParcel(out, INFO_FLAGS);
			writeComponent(out, p, p.info);
			out.writeBoolean(p.syncable);
		}
		out.writeInt(pkg.instrumentation.size());
		for (PackageParser.Instrumentation i : pkg.instrumentation) {
			i.info.writeToParcel(out, INFO_FLAGS);
			writeComponent(out, i, i.info);
		}

		if (pkg.preferredActivityFilters == null) {
			out.writeInt(-1);
		} else {
			out.writeInt(pkg.preferredActivityFilters.size());
			for (PackageParser.ActivityIntentInfo filter : pkg.preferredActivityFilters) {
				out.writeInt(pkg.activities.indexOf(filter.activity));
				filter.writeIntentInfoToParcel(out, 0);
			}
		}
	}

	private static PackageParser.Package readPackage(Parcel in) {
		PackageParser.Package pkg = new PackageParser.Package(in.readString());
		pkg.applicationInfo.readFromParcel(in);
		pkg.mAppMetaData = readBundle(in, pkg.applicationInfo.metaData);
		pkg.mPath = in.readString();
		pkg.mScanPath = in.readString();
		pkg.mVersionCode = in.readInt();
		pkg.mVersionName = in.readString();
		pkg.mSharedUserId = in.readString();
		pkg.mSharedUserLabel = in.readInt();
		pkg.mSignatures = in.createTypedArray(Signature.CREATOR);
		pkg.mPreferredOrder = in.readInt();
		pkg.mDidDexOpt = in.readBoolean();
		pkg.installLocation = in.readInt();
		pkg.mRequiredForAllUsers = in.readBoolean();
		pkg.mRestrictedAccountType = in.readString();
		pkg.mRequiredAccountType = in.readString();
		pkg.mRealPackage = in.readString();
		pkg.mOriginalPackages = in.createStringArrayList();
		pkg.mAdoptPermissions = in.createStringArrayList();
		pkg.protectedBroadcasts = in.createStringArrayList();
		pkg.libraryNames = in.createStringArrayList();
		pkg.usesLibraries = in.createStringArrayList();
		pkg.usesOptionalLibraries = in.createStringArrayList();
		pkg.usesLibraryFiles = in.createStringArray();
		pkg.requestedPermissions.addAll(in.createStringArrayList());
		for (int i = 0; i < pkg.requestedPermissions.size(); i++)
			pkg.requestedPermissionsRequired.add(in.readBoolean());
		pkg.configPreferences.addAll(in.createTypedArrayList(ConfigurationInfo.CREATOR));
		pkg.reqFeatures = in.createTypedArrayList(FeatureInfo.CREATOR);

		for (int n = in.readInt(); n > 0; n--) {
			PackageParser.Permission p = new PackageParser.Permission(pkg, new PermissionInfo(in));
			p.tree = in.readBoolean();
			p.metaData = readBundle(in, p.info.metaData);
			pkg.permissions.add(p);
		}
		for (int n = in.readInt(); n > 0; n--) {
			PackageParser.PermissionGroup g = new PackageParser.PermissionGroup(pkg, new PermissionGroupInfo(in));
			g.metaData = readBundle(in, g.info.metaData);
			pkg.permissionGroups.add(g);
		}
		readActivities(in, pkg, pkg.activities);
		readActivities(in, pkg, pkg.receivers);
		for (int n = in.readInt(); n > 0; n--) {
			ServiceInfo info = new ServiceInfo(in);
			PackageParser.Service s = new PackageParser.Service(pkg, in.readString(), info);
			s.metaData = readBundle(in, info.metaData);
			for (int f = in.readInt(); f > 0; f--)
				s.intents.add(new PackageParser.ServiceIntentInfo(s, in));
			pkg.services.add(s);
		}
		for (int n = in.readInt(); n > 0; n--) {
			ProviderInfo info = new ProviderInfo(in);
			PackageParser.Provider p = new PackageParser.Provider(pkg, in.readString(), info);
			p.metaData = readBundle(in, info.metaData);
			for (int f = in.readInt(); f > 0; f--)
				p.intents.add(new PackageParser.ProviderIntentInfo(p, in));
			p.syncable = in.readBoolean();
			pkg.providers.add(p);
		}
		for (int n = in.readInt(); n > 0; n--) {
			InstrumentationInfo info = new InstrumentationInfo(in);
			PackageParser.Instrumentation i = new PackageParser.Instrumentation(pkg, in.readString(), info);
			i.metaData = readBundle(in, info.metaData);
			for (int f = in.readInt(); f > 0; f--)
				i.intents.add(new PackageParser.IntentInfo(in));
			pkg.instrumentation.add(i);
		}

		int preferred = in.readInt();
		if (preferred >= 0) {
			pkg.preferredActivityFilters = new ArrayList<>(preferred);
			for (; preferred > 0; preferred--)
				pkg.preferredActivityFilters.add(new PackageParser.ActivityIntentInfo(pkg.activities.get(in.readInt()), in));
		}
		return pkg;
	}

	private static void writeActivities(Parcel out, List<PackageParser.Activity> activities) {
		out.writeInt(activities.size());
		for (PackageParser.Activity a : activities) {
			a.info.writeToParcel(out, INFO_FLAGS);
			writeComponent(out, a, a.info);
		}
	}

	private static void readActivities(Parcel in, PackageParser.Package pkg, List<PackageParser.Activity> activities) {
		for (int n = in.readInt(); n > 0; n--) {
			ActivityInfo info = new ActivityInfo(in);
			PackageParser.Activity a = new PackageParser.Activity(pkg, in.readString(), info);
			a.metaData = readBundle(in, info.metaData);
			for (int f = in.readInt(); f > 0; f--)
				a.intents.add(new PackageParser.ActivityIntentInfo(a, in));
			activities.add(a);
		}
	}

	private static void writeComponent(Parcel out, PackageParser.Component<?> component, PackageItemInfo info) {
		out.writeString(component.className);
		writeBundle(out, component.metaData, info.metaData);
		out.writeInt(component.intents.size());
		for (PackageParser.IntentInfo filter : component.intents)
			filter.writeIntentInfoToParcel(out, 0);
	}

	/** other is a bundle that is already written, which the field may share. */
	private static void writeBundle(Parcel out, Bundle bundle, Bundle other) {
		if (bundle == null) {
			out.writeInt(BUNDLE_NONE);
		} else if (bundle == other) {
			out.writeInt(BUNDLE_SHARED);
		} else {
			out.writeInt(BUNDLE_OWN);
			out.writeBundle(bundle);
		}
	}

	private static Bundle readBundle(Parcel in, Bundle other) {
		int mark = in.readInt();
		switch (mark) {
			case BUNDLE_NONE:
				return null;
			case BUNDLE_SHARED:
				return other;
			case BUNDLE_OWN:
				try {
					return in.readBundle(PackageCodec.class.getClassLoader());
				} catch (ReflectiveOperationException e) {
					throw new IllegalArgumentException(e);
				}
			default:
				throw new IllegalArgumentException("bundle mark " + mark);
		}
	}
}
