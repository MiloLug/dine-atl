// SPDX-License-Identifier: MIT
package dev.dine.framework.permissions;

import android.atl.ATLLoadedAppManager;
import android.atl.ATLPaths;
import android.atl.ATLPermissions;
import android.atl.ATLRegistry;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import java.io.File;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

// Android 10's runtime permissions over the test host: the question and its answers, what they
// store, the host's access behind each group and the wait for it, the rationale and the reset.
public class RuntimePermissionsTest extends android.test.InstrumentationTestCase {
	private static final long WAIT_MS = 5000;
	private static final String PKG = "dev.dine.framework.permissions";
	private static final String FINE = "android.permission.ACCESS_FINE_LOCATION";
	private static final String COARSE = "android.permission.ACCESS_COARSE_LOCATION";
	private static final String BACKGROUND = "android.permission.ACCESS_BACKGROUND_LOCATION";
	private static final String MOTION = "android.permission.ACTIVITY_RECOGNITION";
	private static final String MICROPHONE = "android.permission.RECORD_AUDIO";
	private static final String ALLOW_LOCATION = "Allow only while using the app";
	private static final String ALLOW = "Allow";
	private static final String DENY = "Deny";
	private static final String DONT_ASK = "Deny & don’t ask again";
	private static final String LOCATION_QUESTION = "Allow framework permissions to access this device's location?";
	private static final String MOTION_QUESTION = "Allow framework permissions to access your physical activity?";
	private static final String MICROPHONE_QUESTION = "Allow framework permissions to record audio?";
	private static final String GRANTED = "0";
	private static final String DENIED = "-1";

	private Context context;
	private AskActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		ATLTestHooks.takeAccess();
		try {
			ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_GRANTED);
			ATLTestHooks.setAccess(ATLPermissions.KIND_MOTION, ATLPermissions.ACCESS_GRANTED);
			ATLTestHooks.setAccess(ATLPermissions.KIND_MICROPHONE, ATLPermissions.ACCESS_GRANTED);
			ATLTestHooks.accessRequests(ATLPermissions.KIND_LOCATION);
			ATLTestHooks.accessRequests(ATLPermissions.KIND_MOTION);
			ATLTestHooks.accessRequests(ATLPermissions.KIND_MICROPHONE);
			ATLTestHooks.resetPermissions(PKG);
			activity = (AskActivity)getInstrumentation().startActivitySync(new Intent(context, AskActivity.class));
		} catch (Throwable t) {
			ATLTestHooks.releaseAccess(); // JUnit 3 skips tearDown after a failed setUp
			throw t;
		}
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			if (activity != null)
				activity.finish();
			getInstrumentation().waitForIdleSync();
			ATLTestHooks.resetPermissions(PKG);
		} finally {
			ATLTestHooks.releaseAccess();
		}
		super.tearDown();
	}

	private static String result(String[] permissions, String... results) {
		return "5 " + Arrays.toString(permissions) + " [" + String.join(", ", results) + "]";
	}

	private void request(final String... permissions) {
		getInstrumentation().runOnMainSync(() -> activity.requestPermissions(permissions, 5));
	}

	private String take() throws InterruptedException {
		String result = activity.results.poll(WAIT_MS, TimeUnit.MILLISECONDS);
		assertNotNull("no result", result);
		return result;
	}

	private String ask(String... permissions) throws InterruptedException {
		request(permissions);
		return take();
	}

	private boolean granted(String permission) {
		return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
	}

	private boolean rationale(final String permission) {
		final boolean[] shown = new boolean[1];
		getInstrumentation().runOnMainSync(() -> shown[0] = activity.shouldShowRequestPermissionRationale(permission));
		return shown[0];
	}

	private static String dialog(String question, String allow, String neutral) {
		return question + " | " + allow + " | " + DENY + " | " + (neutral != null ? neutral : "-");
	}

	private static String location(String neutral) {
		return dialog(LOCATION_QUESTION, ALLOW_LOCATION, neutral);
	}

	private static List<String> dialogs() {
		return ATLTestHooks.permissionDialogs(PKG);
	}

	private static Map<String, Integer> stored() {
		return new TreeMap<>(ATLRegistry.get().permissionFlags(PKG));
	}

	// the host requests for kind, once they reach count
	private static int hostRequests(int kind, int count) throws InterruptedException {
		int seen = 0;
		for (long end = System.currentTimeMillis() + WAIT_MS; System.currentTimeMillis() < end && seen < count; Thread.sleep(10))
			seen += ATLTestHooks.accessRequests(kind);
		return seen;
	}

	public void testAllowGrantsFineAndTheCoarseItImplies() throws Exception {
		ATLTestHooks.answerPermissions(PKG, ALLOW_LOCATION);
		assertEquals(result(new String[] {FINE}, GRANTED), ask(FINE));
		assertEquals(Collections.singletonList(location(null)), dialogs());
		assertTrue(granted(FINE));
		assertTrue(granted(COARSE));
		List<String> requested = Arrays.asList(context.getPackageManager().getPackageInfo(PKG, PackageManager.GET_PERMISSIONS).requestedPermissions);
		assertTrue(requested.toString(), requested.contains(COARSE));
		assertEquals("{" + COARSE + "=" + ATLPermissions.GRANTED + ", " + FINE + "=" + ATLPermissions.GRANTED + "}", stored().toString());
	}

	public void testDenyShowsTheRationale() throws Exception {
		assertFalse(rationale(FINE));
		ATLTestHooks.answerPermissions(PKG, DENY);
		assertEquals(result(new String[] {FINE}, DENIED), ask(FINE));
		assertFalse(granted(COARSE));
		assertTrue(rationale(FINE));
		assertTrue(rationale(COARSE));
		assertEquals("{" + COARSE + "=" + PackageManager.FLAG_PERMISSION_USER_SET + ", " + FINE + "=" + PackageManager.FLAG_PERMISSION_USER_SET + "}",
		             stored().toString());
	}

	public void testTheRepeatOffersDontAskAgain() throws Exception {
		ATLTestHooks.answerPermissions(PKG, DENY, DONT_ASK);
		ask(FINE);
		assertEquals(result(new String[] {FINE}, DENIED), ask(FINE));
		assertEquals(Arrays.asList(location(null), location(DONT_ASK)), dialogs());
		assertFalse(rationale(FINE));
		assertEquals(result(new String[] {FINE}, DENIED), ask(FINE));
		assertEquals(Collections.emptyList(), dialogs());
	}

	// Allow clears the denial: no rationale, and the stored grant asks nothing while the host says no
	public void testDenyThenAllow() throws Exception {
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_DENIED);
		ATLTestHooks.answerPermissions(PKG, DENY, ALLOW_LOCATION);
		ask(FINE);
		assertEquals(result(new String[] {FINE}, DENIED), ask(FINE));
		assertEquals(Arrays.asList(location(null), location(DONT_ASK)), dialogs());
		assertFalse(rationale(FINE));
		assertEquals(result(new String[] {FINE}, DENIED), ask(FINE));
		assertEquals(Collections.emptyList(), dialogs());
		assertEquals(0, ATLTestHooks.accessRequests(ATLPermissions.KIND_LOCATION));
	}

	public void testTheResultWaitsForTheHost() throws Exception {
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_UNDETERMINED);
		ATLTestHooks.answerPermissions(PKG, ALLOW_LOCATION);
		request(FINE);
		assertEquals(1, hostRequests(ATLPermissions.KIND_LOCATION, 1));
		assertNull(activity.results.poll(200, TimeUnit.MILLISECONDS));
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_GRANTED);
		assertEquals(result(new String[] {FINE}, GRANTED), take());
		assertEquals(0, ATLTestHooks.accessRequests(ATLPermissions.KIND_LOCATION));
	}

	// iOS ends a request when Dine goes to the background; the host isn't asked again
	public void testAWaitTheBackgroundEndsReadsDenied() throws Exception {
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_UNDETERMINED);
		ATLTestHooks.answerPermissions(PKG, ALLOW_LOCATION);
		request(FINE);
		assertEquals(1, hostRequests(ATLPermissions.KIND_LOCATION, 1));
		ATLTestHooks.setForeground(false);
		assertEquals(result(new String[] {FINE}, DENIED), take());
		assertEquals(0, ATLTestHooks.accessRequests(ATLPermissions.KIND_LOCATION));
	}

	public void testAStoredGrantWaitsForTheHostWithNoQuestion() throws Exception {
		ATLTestHooks.setPermissionFlags(PKG, FINE, ATLPermissions.GRANTED);
		ATLTestHooks.setPermissionFlags(PKG, COARSE, ATLPermissions.GRANTED);
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_UNDETERMINED);
		ATLTestHooks.answerPermissions(PKG);
		request(FINE, COARSE);
		assertEquals(1, hostRequests(ATLPermissions.KIND_LOCATION, 1));
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_GRANTED);
		assertEquals(result(new String[] {FINE, COARSE}, GRANTED, GRANTED), take());
		assertEquals(Collections.emptyList(), dialogs());
	}

	public void testAReducedHostGrantsOnlyCoarse() throws Exception {
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_REDUCED);
		ATLTestHooks.answerPermissions(PKG, ALLOW_LOCATION);
		assertEquals(result(new String[] {FINE, COARSE}, DENIED, GRANTED), ask(FINE, COARSE));
		assertEquals(Collections.singletonList(location(null)), dialogs());
	}

	public void testADeniedHostIsNotAsked() throws Exception {
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_DENIED);
		ATLTestHooks.answerPermissions(PKG, ALLOW_LOCATION);
		assertEquals(result(new String[] {FINE}, DENIED), ask(FINE));
		assertEquals(0, ATLTestHooks.accessRequests(ATLPermissions.KIND_LOCATION));
		assertFalse(rationale(FINE));
	}

	// Dine has no background location: one question, for the foreground's
	public void testBackgroundLocationIsDenied() throws Exception {
		ATLTestHooks.answerPermissions(PKG, ALLOW_LOCATION);
		assertEquals(result(new String[] {FINE, BACKGROUND}, GRANTED, DENIED), ask(FINE, BACKGROUND));
		assertEquals(Collections.singletonList(location(null)), dialogs());
	}

	public void testActivityRecognition() throws Exception {
		ATLTestHooks.answerPermissions(PKG, ALLOW);
		assertEquals(result(new String[] {MOTION}, GRANTED), ask(MOTION));
		assertEquals(Collections.singletonList(dialog(MOTION_QUESTION, ALLOW, null)), dialogs());
		ATLTestHooks.setAccess(ATLPermissions.KIND_MOTION, ATLPermissions.ACCESS_DENIED);
		assertFalse(granted(MOTION));
	}

	public void testRecordAudio() throws Exception {
		ATLTestHooks.answerPermissions(PKG, ALLOW);
		assertEquals(result(new String[] {MICROPHONE}, GRANTED), ask(MICROPHONE));
		assertEquals(Collections.singletonList(dialog(MICROPHONE_QUESTION, ALLOW, null)), dialogs());
		assertTrue(granted(MICROPHONE));
		ATLTestHooks.setAccess(ATLPermissions.KIND_MICROPHONE, ATLPermissions.ACCESS_DENIED);
		assertFalse(granted(MICROPHONE));
	}

	public void testRecordAudioWaitsForTheHost() throws Exception {
		ATLTestHooks.setAccess(ATLPermissions.KIND_MICROPHONE, ATLPermissions.ACCESS_UNDETERMINED);
		ATLTestHooks.answerPermissions(PKG, ALLOW);
		request(MICROPHONE);
		assertEquals(1, hostRequests(ATLPermissions.KIND_MICROPHONE, 1));
		assertNull(activity.results.poll(200, TimeUnit.MILLISECONDS));
		ATLTestHooks.setAccess(ATLPermissions.KIND_MICROPHONE, ATLPermissions.ACCESS_GRANTED);
		assertEquals(result(new String[] {MICROPHONE}, GRANTED), take());
		assertEquals(0, ATLTestHooks.accessRequests(ATLPermissions.KIND_LOCATION));
		assertEquals(0, ATLTestHooks.accessRequests(ATLPermissions.KIND_MOTION));
	}

	// Deny asks the host nothing: on iOS the system's microphone question never shows
	public void testRecordAudioDenyAsksNoHost() throws Exception {
		ATLTestHooks.setAccess(ATLPermissions.KIND_MICROPHONE, ATLPermissions.ACCESS_UNDETERMINED);
		ATLTestHooks.answerPermissions(PKG, DENY);
		assertEquals(result(new String[] {MICROPHONE}, DENIED), ask(MICROPHONE));
		assertEquals(0, ATLTestHooks.accessRequests(ATLPermissions.KIND_MICROPHONE));
		assertTrue(rationale(MICROPHONE));
	}

	public void testADeniedHostDeniesRecordAudio() throws Exception {
		ATLTestHooks.setAccess(ATLPermissions.KIND_MICROPHONE, ATLPermissions.ACCESS_DENIED);
		ATLTestHooks.answerPermissions(PKG, ALLOW);
		assertEquals(result(new String[] {MICROPHONE}, DENIED), ask(MICROPHONE));
		assertEquals(0, ATLTestHooks.accessRequests(ATLPermissions.KIND_MICROPHONE));
	}

	public void testTwoGroupsAreAskedInOrder() throws Exception {
		ATLTestHooks.answerPermissions(PKG, ALLOW, DENY);
		assertEquals(result(new String[] {MOTION, FINE}, GRANTED, DENIED), ask(MOTION, FINE));
		assertEquals(Arrays.asList(dialog(MOTION_QUESTION, ALLOW, null), location(null)), dialogs());
	}

	public void testASecondRequestWhileOneRunsIsCancelled() throws Exception {
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_UNDETERMINED);
		ATLTestHooks.answerPermissions(PKG, ALLOW_LOCATION);
		request(FINE);
		assertEquals(1, hostRequests(ATLPermissions.KIND_LOCATION, 1));
		getInstrumentation().runOnMainSync(() -> activity.requestPermissions(new String[] {COARSE}, 6));
		assertEquals("6 [] []", take());
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_GRANTED);
		assertEquals(result(new String[] {FINE}, GRANTED), take());
	}

	public void testAFragmentsRequestAndRationale() throws Exception {
		final AskActivity.AskFragment fragment = new AskActivity.AskFragment();
		getInstrumentation().runOnMainSync(() -> activity.getFragmentManager().beginTransaction().add(fragment, "ask").commit());
		ATLTestHooks.answerPermissions(PKG, DENY);
		getInstrumentation().runOnMainSync(() -> fragment.requestPermissions(new String[] {FINE}, 9));
		assertEquals("9 [" + FINE + "] [" + DENIED + "]", fragment.results.poll(WAIT_MS, TimeUnit.MILLISECONDS));
		assertNull(activity.results.poll());
		final boolean[] shown = new boolean[1];
		getInstrumentation().runOnMainSync(() -> shown[0] = fragment.shouldShowRequestPermissionRationale(FINE));
		assertTrue(shown[0]);
	}

	// what Dine's launcher button does (:=general-todo::DINE-18=:): every answer goes at the next read
	public void testTheResetMarker() throws Exception {
		ATLTestHooks.answerPermissions(PKG, DENY);
		ask(FINE);
		assertTrue(rationale(FINE));
		File marker = new File(ATLPaths.prefix_dir, "permissions-reset");
		ATLTestHooks.writePermissionsReset();
		assertTrue(marker.exists());
		assertFalse(rationale(FINE));
		assertFalse(marker.exists());
		assertEquals("{}", stored().toString());
		ATLTestHooks.answerPermissions(PKG, DENY);
		ask(FINE);
		assertEquals(Collections.singletonList(location(null)), dialogs());
	}

	public void testAPermissionTheManifestLacksIsNotAsked() throws Exception {
		List<String> requested = ATLLoadedAppManager.getPackageFromPackageName(PKG).requestedPermissions;
		requested.remove(FINE); // COARSE, which it implied, stays
		try {
			ATLTestHooks.answerPermissions(PKG, ALLOW_LOCATION);
			assertEquals(result(new String[] {FINE}, DENIED), ask(FINE));
			assertEquals(Collections.emptyList(), dialogs());
		} finally {
			requested.add(FINE);
		}
	}

	// a directory with a file in it can't be deleted, as a marker on a read-only disk
	public void testAMarkerThatStaysResetsOnce() throws Exception {
		File marker = new File(ATLPaths.prefix_dir, "permissions-reset"), inside = new File(marker, "file");
		Field done = ATLPermissions.class.getDeclaredField("reset_done");
		done.setAccessible(true);
		assertTrue(marker.mkdir());
		try {
			assertTrue(inside.createNewFile());
			assertFalse(rationale(FINE));
			assertTrue(marker.exists());
			ATLTestHooks.answerPermissions(PKG, DENY);
			ask(FINE);
			assertTrue("the second read resets nothing", rationale(FINE));
		} finally {
			inside.delete();
			marker.delete();
			done.setBoolean(null, false);
		}
	}
}
