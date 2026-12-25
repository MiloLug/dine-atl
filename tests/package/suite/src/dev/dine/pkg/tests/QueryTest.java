// SPDX-License-Identifier: MIT
package dev.dine.pkg.tests;

import android.atl.ATLTestHooks;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Process;
import java.io.File;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;

/** PackageManager over the registry; the harness installed the fixtures (package.py JUNIT_FIXTURES). */
public class QueryTest extends android.test.InstrumentationTestCase {
	private static final String APP = "dev.dine.pkg.app";
	private static final String EXT = "dev.dine.pkg.ext";

	private PackageManager pm() {
		return getInstrumentation().getTargetContext().getPackageManager();
	}

	private static PackageInfo find(List<PackageInfo> infos, String name) {
		for (PackageInfo info : infos)
			if (info.packageName.equals(name))
				return info;
		return null;
	}

	// Mihon's discovery call: an extension is a package with this feature
	public void testInstalledPackagesReqFeatures() {
		List<PackageInfo> infos = pm().getInstalledPackages(PackageManager.GET_META_DATA | PackageManager.GET_SIGNATURES | PackageManager.GET_CONFIGURATIONS);
		PackageInfo ext = find(infos, EXT);
		assertNotNull(ext);
		assertNotNull(ext.reqFeatures);
		boolean found = false;
		for (FeatureInfo feature : ext.reqFeatures)
			found |= "dine.test.extension".equals(feature.name);
		assertTrue(found);
		assertEquals(".Ext", ext.applicationInfo.metaData.getString("dine.test.ext.class"));
		assertNotNull(ext.signatures);
		assertNull(find(infos, APP).reqFeatures);
		assertNotNull(find(infos, "dev.dine.pkg.tests"));
	}

	public void testInstalledApplications() {
		boolean app = false, ext = false;
		for (ApplicationInfo info : pm().getInstalledApplications(0)) {
			app |= APP.equals(info.packageName);
			ext |= EXT.equals(info.packageName);
		}
		assertTrue(app && ext);
	}

	public void testPackageInfo() throws Exception {
		PackageInfo info = pm().getPackageInfo(APP, PackageManager.GET_ACTIVITIES | PackageManager.GET_RECEIVERS |
		                                                PackageManager.GET_SERVICES | PackageManager.GET_PROVIDERS);
		assertEquals(2, info.versionCode);
		assertEquals(2, info.activities.length);
		assertEquals(1, info.receivers.length);
		assertEquals(1, info.services.length);
		assertEquals(1, info.providers.length);
		File prefix = new File(System.getenv("DINE_PREFIX")).getCanonicalFile();
		assertTrue(info.applicationInfo.sourceDir, new File(info.applicationInfo.sourceDir).getCanonicalPath().startsWith(new File(prefix, "apps/" + APP).getPath()));
		assertEquals(new File(prefix, "data/" + APP).getPath(), new File(info.applicationInfo.dataDir).getCanonicalPath());
		assertTrue(info.firstInstallTime > 0);
		try {
			pm().getPackageInfo("dev.dine.pkg.missing", 0);
			fail("a missing package has info");
		} catch (PackageManager.NameNotFoundException expected) {
		}
	}

	public void testUids() throws Exception {
		int uid = pm().getPackageUid(APP, 0);
		assertTrue(uid >= 10000);
		assertEquals(uid, pm().getApplicationInfo(APP, 0).uid);
		assertEquals(Arrays.asList(APP), Arrays.asList(pm().getPackagesForUid(uid)));
		assertEquals(APP, pm().getNameForUid(uid));
		assertTrue(uid != pm().getPackageUid(EXT, 0));
		assertEquals(pm().getApplicationInfo("dev.dine.pkg.tests", 0).uid, Process.myUid());
	}

	public void testCheckSignatures() {
		assertEquals(PackageManager.SIGNATURE_MATCH, pm().checkSignatures(APP, EXT));
		assertEquals(PackageManager.SIGNATURE_NO_MATCH, pm().checkSignatures(APP, "dev.dine.pkg.extb"));
		assertEquals(PackageManager.SIGNATURE_SECOND_NOT_SIGNED, pm().checkSignatures(APP, "dev.dine.pkg.plain"));
		assertEquals(PackageManager.SIGNATURE_UNKNOWN_PACKAGE, pm().checkSignatures(APP, "dev.dine.pkg.missing"));
	}

	public void testUnsignedHasNoSignatures() throws Exception {
		assertNull(pm().getPackageInfo("dev.dine.pkg.plain", PackageManager.GET_SIGNATURES).signatures);
	}

	// spoof asks to be reported with key B's certificate; the CLI granted it, not spoofdeny's
	public void testFakeSignature() throws Exception {
		Signature keyB = pm().getPackageInfo("dev.dine.pkg.extb", PackageManager.GET_SIGNATURES).signatures[0];
		Signature keyA = pm().getPackageInfo(EXT, PackageManager.GET_SIGNATURES).signatures[0];
		PackageInfo spoof = pm().getPackageInfo("dev.dine.pkg.spoof", PackageManager.GET_SIGNATURES | PackageManager.GET_SIGNING_CERTIFICATES);
		assertEquals(Arrays.asList(keyB), Arrays.asList(spoof.signatures));
		assertEquals(Arrays.asList(keyB), Arrays.asList(spoof.signingInfo.getApkContentsSigners()));
		PackageInfo deny = pm().getPackageInfo("dev.dine.pkg.spoofdeny", PackageManager.GET_SIGNATURES);
		assertEquals(Arrays.asList(keyA), Arrays.asList(deny.signatures));
	}

	public void testPreinstalledPlayServices() throws Exception {
		PackageInfo gms = pm().getPackageInfo("com.google.android.gms", PackageManager.GET_SIGNATURES | PackageManager.GET_META_DATA);
		assertTrue((gms.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0);
		assertEquals(250932030, gms.versionCode);
		// Google's release certificate alone: client libraries compare its SHA-256
		assertEquals(1, gms.signatures.length);
		byte[] sha = MessageDigest.getInstance("SHA-256").digest(gms.signatures[0].toByteArray());
		StringBuilder hex = new StringBuilder();
		for (byte b : sha)
			hex.append(String.format("%02x", b));
		assertEquals("f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83", hex.toString());
		assertTrue(gms.applicationInfo.uid >= 10000);
	}

	public void testLaunchIntent() {
		Intent launch = pm().getLaunchIntentForPackage(APP);
		assertEquals(new ComponentName(APP, APP + ".Main"), launch.getComponent());
		assertEquals(Intent.ACTION_MAIN, launch.getAction());
		assertTrue((launch.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
		assertNull(pm().getLaunchIntentForPackage(EXT));
	}

	private static java.util.Set<String> packages(List<ResolveInfo> infos) {
		java.util.Set<String> names = new java.util.HashSet<>();
		for (ResolveInfo info : infos)
			names.add((info.activityInfo != null ? info.activityInfo : info.serviceInfo).packageName);
		return names;
	}

	// plain is app under another name: each filter matches in both
	public void testResolveAcrossPackages() throws Exception {
		java.util.Set<String> both = new java.util.HashSet<>(Arrays.asList(APP, "dev.dine.pkg.plain"));
		List<ResolveInfo> viewers = pm().queryIntentActivities(new Intent(Intent.ACTION_VIEW, Uri.parse("dineapp:x")), 0);
		assertEquals(both, packages(viewers));
		assertEquals(APP + ".Viewer", viewers.get(0).activityInfo.name);
		assertTrue(pm().queryIntentActivities(new Intent(Intent.ACTION_VIEW, Uri.parse("other:x")), 0).isEmpty());
		assertEquals(both, packages(pm().queryBroadcastReceivers(new Intent("dev.dine.pkg.PING"), 0)));
		ResolveInfo service = pm().resolveService(new Intent("dev.dine.pkg.BIND").setPackage(APP), 0);
		assertEquals(APP, service.serviceInfo.packageName);
		assertEquals(APP + ".Svc", service.serviceInfo.name);
		assertNull(service.activityInfo);
		assertEquals("svc", pm().getServiceInfo(new ComponentName(APP, APP + ".Svc"), PackageManager.GET_META_DATA).metaData.getString("dine.test.svc"));
		ProviderInfo provider = pm().resolveContentProvider("dev.dine.pkg.app.prov", PackageManager.GET_META_DATA);
		assertEquals(APP + ".Prov", provider.name);
		assertEquals("prov", provider.metaData.getString("dine.test.prov"));
		assertEquals(APP + ".Prov", pm().resolveContentProvider("dev.dine.pkg.app.prov2", 0).name);
	}

	private static List<String> ordered(List<ResolveInfo> infos) {
		List<String> names = new java.util.ArrayList<>();
		for (ResolveInfo info : infos)
			names.add((info.activityInfo != null ? info.activityInfo : info.serviceInfo).packageName);
		return names;
	}

	// AOSP's order: the filter's priority, then the package name (plain's BIND filter has priority 100)
	public void testMatchOrder() {
		Intent bind = new Intent("dev.dine.pkg.BIND");
		List<ResolveInfo> services = pm().queryIntentServices(bind, 0);
		assertEquals(Arrays.asList("dev.dine.pkg.plain", APP), ordered(services));
		assertEquals(100, services.get(0).priority);
		assertEquals("dev.dine.pkg.plain", pm().resolveService(bind, 0).serviceInfo.packageName);
		assertEquals(Arrays.asList(APP, "dev.dine.pkg.plain"), ordered(pm().queryBroadcastReceivers(new Intent("dev.dine.pkg.PING"), 0)));
	}

	// ATL's browser answers a link of a scheme the shell opens (the host opens the link)
	public void testBrowserResolves() throws InterruptedException {
		ATLTestHooks.takeShell();
		try {
			ATLTestHooks.shellOpens(new String[] {"https"}, false);
			Intent https = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org"));
			ResolveInfo browser = pm().resolveActivity(https, PackageManager.MATCH_DEFAULT_ONLY);
			assertNotNull(browser);
			assertEquals("atl.browser", browser.activityInfo.name);
			assertEquals("atl.browser", pm().queryIntentActivities(https, 0).get(0).activityInfo.name);
			assertEquals(new ComponentName("atl", "atl.browser"), https.resolveActivity(pm()));
			assertNull(new Intent(Intent.ACTION_VIEW, Uri.parse("http://example.org")).resolveActivity(pm()));
		} finally {
			ATLTestHooks.releaseShell();
		}
	}

	public void testIntentResolveActivity() {
		assertEquals(new ComponentName(APP, APP + ".Viewer"), new Intent(Intent.ACTION_VIEW, Uri.parse("dineapp:x")).resolveActivity(pm()));
		assertNull(new Intent(Intent.ACTION_VIEW, Uri.parse("other:x")).resolveActivity(pm()));
		ComponentName explicit = new ComponentName(APP, APP + ".Main");
		assertEquals(explicit, new Intent().setComponent(explicit).resolveActivity(pm()));
	}

	private static Intent typed(String uri, String type) {
		return new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), type);
	}

	// a typed intent passes over Viewer's scheme-only filter to its second, whose data parts all count
	public void testDataParts() {
		java.util.Set<String> both = new java.util.HashSet<>(Arrays.asList(APP, "dev.dine.pkg.plain"));
		List<ResolveInfo> docs = pm().queryIntentActivities(typed("dineapp://dine.example:8080/docs/a", "text/plain"), PackageManager.GET_RESOLVED_FILTER);
		assertEquals(both, packages(docs));
		assertEquals(APP + ".Viewer", docs.get(0).activityInfo.name);
		assertEquals(7, docs.get(0).priority);
		assertEquals(2, docs.get(0).filter.countDataPaths());
		assertEquals(both, packages(pm().queryIntentActivities(typed("dineapp://dine.example:8080/files/a.txt", "text/html"), 0)));
		assertEquals(both, packages(pm().queryIntentActivities(typed("dineapp://ssp-1", "text/plain"), 0)));
		assertTrue(pm().queryIntentActivities(typed("dineapp://dine.example:8081/docs/a", "text/plain"), 0).isEmpty());
		assertTrue(pm().queryIntentActivities(typed("dineapp://dine.example:8080/blog", "text/plain"), 0).isEmpty());
		assertTrue(pm().queryIntentActivities(typed("dineapp://dine.example:8080/docs/a", "image/png"), 0).isEmpty());
	}

	// an intent's categories must all be in the filter; MATCH_DEFAULT_ONLY wants CATEGORY_DEFAULT in it
	public void testCategoriesAndDefaultOnly() {
		assertTrue(pm().queryIntentActivities(new Intent(Intent.ACTION_VIEW, Uri.parse("dineapp:x")).addCategory(Intent.CATEGORY_BROWSABLE), 0).isEmpty());
		Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(APP);
		assertEquals(APP + ".Main", pm().queryIntentActivities(launcher, 0).get(0).activityInfo.name);
		assertTrue(pm().queryIntentActivities(launcher, PackageManager.MATCH_DEFAULT_ONLY).isEmpty());
	}

	public void testMissingComponents() {
		try {
			pm().getServiceInfo(new ComponentName(APP, APP + ".Missing"), 0);
			fail("a missing service has info");
		} catch (PackageManager.NameNotFoundException expected) {
		}
		try {
			pm().getActivityInfo(new ComponentName("dev.dine.pkg.missing", "dev.dine.pkg.missing.Main"), 0);
			fail("an activity of a missing package has info");
		} catch (PackageManager.NameNotFoundException expected) {
		}
	}

	// the CLI and the system install with no installer app; the driver's scenarios check an app's install
	public void testInstallerPackageName() {
		assertNull(pm().getInstallerPackageName(APP));
		assertNull(pm().getInstallerPackageName("com.google.android.gms"));
		try {
			pm().getInstallerPackageName("dev.dine.pkg.missing");
			fail("a missing package has an installer");
		} catch (IllegalArgumentException expected) {
		}
	}

	// the harness set this row to an older parse version
	public void testStaleRowParsedAgain() throws Exception {
		assertEquals(1, pm().getPackageInfo(EXT, 0).versionCode);
		assertEquals(EXT, pm().getApplicationInfo(EXT, 0).processName);
	}
}
