// SPDX-License-Identifier: MIT
package android.atl;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageParser;
import android.os.Build;
import android.os.Bundle;
import dalvik.system.PathClassLoader;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The preinstalled stand-ins for Google's packages. They have no APK: their code is gstub.jar, their
 * resources are the system's. Versions are those microG reports.
 */
final class ATLGStub {
	private static final String GMS = "com.google.android.gms";
	private static final String GSF = "com.google.android.gsf";
	private static final String STORE = "com.android.vending";

	/** In the order a new registry adds them, GMS on the first uid. */
	static final List<String> PACKAGES = Collections.unmodifiableList(Arrays.asList(GMS, GSF, STORE));

	private ATLGStub() {}

	private static final class Loader {
		static final ClassLoader SHARED = new PathClassLoader(ATLPaths.gstub_jar.getPath(), ATLGStub.class.getClassLoader());
	}

	static ClassLoader classLoader() {
		return Loader.SHARED;
	}

	/** As PackageParser would give it, without paths and uid. */
	static PackageParser.Package parse(String name) {
		switch (name) {
			case GMS:
				PackageParser.Package gms = make(name, "Google Play services", 250932030, "25.09.32");
				gms.mAppMetaData = new Bundle();
				gms.mAppMetaData.putInt("com.google.android.gms.version", 12451000);
				gms.applicationInfo.metaData = gms.mAppMetaData;
				return gms;
			case GSF:
				return make(name, "Google Services Framework", Build.VERSION.SDK_INT, Build.VERSION.RELEASE);
			case STORE:
				return make(name, "Google Play Store", 84022630, "40.2.26");
			default:
				throw new IllegalArgumentException(name + " isn't preinstalled");
		}
	}

	private static PackageParser.Package make(String name, String label, int versionCode, String versionName) {
		PackageParser.Package pkg = new PackageParser.Package(name);
		pkg.mVersionCode = versionCode;
		pkg.mVersionName = versionName;
		ApplicationInfo info = pkg.applicationInfo;
		info.processName = name;
		info.nonLocalizedLabel = label;
		info.flags = ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_HAS_CODE;
		info.minSdkVersion = info.targetSdkVersion = Build.VERSION.SDK_INT;
		ATLSigHelper.addGMSSignatures(pkg);
		return pkg;
	}
}
