// SPDX-License-Identifier: MIT
package dev.dine.appcode.intents;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.test.AndroidTestCase;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** This APK's manifest filters through PackageManager and broadcasts, as AOSP matches them. */
public class ResolutionTest extends AndroidTestCase {
	private static final String PKG = "dev.dine.appcode.intents";
	private static final String TEXT = PKG + ".TEXT";

	private List<String> own(Intent intent) {
		List<String> names = new ArrayList<>();
		for (ResolveInfo info : getContext().getPackageManager().queryIntentActivities(intent, 0))
			if (info.activityInfo.packageName.equals(PKG))
				names.add(info.activityInfo.name.substring(PKG.length() + 1));
		return names;
	}

	private static Intent view(String uri) {
		return new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
	}

	private static Intent view(String uri, String type) {
		return new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), type);
	}

	private static final List<String> NONE = Collections.emptyList();

	private static List<String> only(String name) {
		return Collections.singletonList("Targets$" + name);
	}

	public void testHostPortAndPath() {
		assertEquals(only("Link"), own(view("https://dine.example:8443/docs/a")));
		assertEquals(NONE, own(view("https://dine.example/docs/a")));
		assertEquals(NONE, own(view("https://dine.example:8443/blog")));
		assertEquals(NONE, own(view("https://other.example:8443/docs/a")));
		assertEquals(NONE, own(view("http://dine.example:8443/docs/a")));
		assertEquals(only("Link"), own(view("https://a.files.dine.example/f/a.txt")));
		assertEquals(NONE, own(view("https://a.files.dine.example/f/a.png")));
	}

	public void testTheMatchAndPriorityComeFromTheManifest() {
		Intent link = view("https://dine.example:8443/docs/a").addCategory(Intent.CATEGORY_BROWSABLE);
		ResolveInfo info = getContext().getPackageManager().resolveActivity(link, PackageManager.MATCH_DEFAULT_ONLY | PackageManager.GET_RESOLVED_FILTER);
		assertEquals(PKG + ".Targets$Link", info.activityInfo.name);
		assertEquals(IntentFilter.MATCH_CATEGORY_PATH | IntentFilter.MATCH_ADJUSTMENT_NORMAL, info.match);
		assertEquals(3, info.priority);
		assertEquals(3, info.filter.getPriority());
		assertEquals(2, info.filter.countDataAuthorities());
		assertEquals(8443, info.filter.getDataAuthority(0).getPort());
		assertEquals(-1, info.filter.getDataAuthority(1).getPort());
		assertTrue(info.isDefault);
	}

	public void testAnActivityWithoutAnIconLoadsOne() {
		PackageManager pm = getContext().getPackageManager();
		assertNotNull(pm.resolveActivity(view("dinenote:note-1"), 0).loadIcon(pm));
	}

	public void testSchemeSpecificPart() {
		assertEquals(only("Note"), own(view("dinenote:note-1")));
		assertEquals(NONE, own(view("dinenote:todo-1")));
	}

	// a filter that names only a type takes typed intents with no data, content: or file: data
	public void testATypeOnlyFilter() {
		assertEquals(only("Text"), own(new Intent(Intent.ACTION_VIEW).setType("text/plain")));
		assertEquals(NONE, own(new Intent(Intent.ACTION_VIEW)));
		assertEquals(NONE, own(new Intent(Intent.ACTION_VIEW).setType("image/png")));
		assertEquals(only("Text"), own(view("file:///tmp/a.txt", "text/plain")));
		assertEquals(NONE, own(view("https://dine.example:8443/docs/a.txt", "text/plain")));
	}

	public void testATypelessContentUriTakesItsProvidersType() {
		assertEquals("text/plain", new Intent(Intent.ACTION_VIEW, TypedProvider.NOTE).resolveType(getContext()));
		assertEquals(only("Text"), own(new Intent(Intent.ACTION_VIEW, TypedProvider.NOTE)));
		assertEquals(only("Image"), own(new Intent(Intent.ACTION_VIEW, TypedProvider.PHOTO)));
		assertEquals(NONE, own(new Intent(Intent.ACTION_VIEW, TypedProvider.UNTYPED)));
		assertNull(getContext().getContentResolver().getType(TypedProvider.BROKEN));
		assertEquals(NONE, own(new Intent(Intent.ACTION_VIEW, TypedProvider.BROKEN)));
		assertEquals(new ComponentName(PKG, PKG + ".Targets$Text"), new Intent(Intent.ACTION_VIEW, TypedProvider.NOTE).resolveActivity(getContext().getPackageManager()));
		Intent explicit = new Intent(Intent.ACTION_VIEW, TypedProvider.NOTE).setComponent(new ComponentName(PKG, PKG + ".Targets$Image"));
		assertNull(explicit.resolveTypeIfNeeded(getContext().getContentResolver()));
	}

	public void testABroadcastMatchesItsResolvedType() throws InterruptedException {
		final List<Uri> heard = new CopyOnWriteArrayList<>();
		final CountDownLatch note = new CountDownLatch(1);
		BroadcastReceiver receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				heard.add(intent.getData());
				if (TypedProvider.NOTE.equals(intent.getData()))
					note.countDown();
			}
		};
		IntentFilter filter = new IntentFilter(TEXT);
		try {
			filter.addDataType("text/plain");
		} catch (IntentFilter.MalformedMimeTypeException e) {
			throw new AssertionError(e);
		}
		TextReceiver.received.clear();
		getContext().registerReceiver(receiver, filter);
		try {
			getContext().sendBroadcast(new Intent(TEXT, TypedProvider.PHOTO).setPackage(PKG));
			getContext().sendBroadcast(new Intent(TEXT, TypedProvider.NOTE).setPackage(PKG));
			assertTrue("the registered receiver heard no note", note.await(5, TimeUnit.SECONDS));
			for (long end = System.currentTimeMillis() + 5000; TextReceiver.received.isEmpty() && System.currentTimeMillis() < end;)
				Thread.sleep(10);
		} finally {
			getContext().unregisterReceiver(receiver);
		}
		assertEquals(Arrays.asList(TypedProvider.NOTE), heard);
		assertEquals(Arrays.asList(TypedProvider.NOTE), TextReceiver.received);
		List<ResolveInfo> receivers = getContext().getPackageManager().queryBroadcastReceivers(new Intent(TEXT, TypedProvider.NOTE), 0);
		assertEquals(1, receivers.size());
		assertEquals(PKG + ".TextReceiver", receivers.get(0).activityInfo.name);
	}

	// BroadcastQueue skips it for an app that targets 26 or later; an expected failure (:=bug-tracker::ATL-522=:)
	public void testABroadcastWithoutAPackageReachesNoManifestReceiver() throws Exception {
		TextReceiver.received.clear();
		getContext().sendBroadcast(new Intent(TEXT, TypedProvider.NOTE));
		Thread.sleep(500);
		assertEquals(Arrays.asList(), TextReceiver.received);
	}
}
