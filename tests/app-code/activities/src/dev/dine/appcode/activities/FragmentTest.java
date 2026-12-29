// SPDX-License-Identifier: MIT
package dev.dine.appcode.activities;

import android.app.Activity;
import android.app.Fragment;
import android.app.FragmentManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.TextView;
import dev.dine.appcode.activities.HostActivity.PageFragment;
import java.util.concurrent.Callable;

@SuppressWarnings("deprecation")
public class FragmentTest extends android.test.InstrumentationTestCase {
	private static final long WAIT_MS = 5000;

	private HostActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		AnswerActivity.latest = null;
		Intent intent = new Intent(getInstrumentation().getTargetContext(), HostActivity.class);
		activity = (HostActivity)getInstrumentation().startActivitySync(intent);
	}

	@Override
	protected void tearDown() throws Exception {
		main(() -> HostActivity.latest.finish());
		main(() -> {});
		super.tearDown();
	}

	private void main(Runnable runnable) {
		getInstrumentation().runOnMainSync(runnable);
	}

	private void await(String what, Callable<Boolean> condition) throws Exception {
		long end = System.currentTimeMillis() + WAIT_MS;
		final boolean[] met = new boolean[1];
		while (!met[0]) {
			assertTrue("no " + what + ": " + HostActivity.latest.log, System.currentTimeMillis() < end);
			main(() -> {
				try {
					met[0] = condition.call();
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
			});
			Thread.sleep(10);
		}
	}

	private void show(PageFragment fragment, boolean replace, boolean backStack) {
		main(() -> {
			android.app.FragmentTransaction transaction = activity.getFragmentManager().beginTransaction();
			if (replace)
				transaction.replace(R.id.container, fragment, "page");
			else
				transaction.add(R.id.container, fragment, "page");
			if (backStack)
				transaction.addToBackStack(null);
			transaction.commit();
		});
		main(() -> {}); // the commit is a message
	}

	private static String shown(Activity activity) {
		ViewGroup container = (ViewGroup)activity.findViewById(R.id.container);
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < container.getChildCount(); i++)
			text.append(((TextView)container.getChildAt(i)).getText()).append(';');
		return text.toString();
	}

	private void press(int keyCode) {
		main(() -> {
			activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
			activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
		});
	}

	public void testAFragmentAddedAfterResumeIsResumedAndShown() {
		PageFragment first = PageFragment.of("first");
		show(first, false, false);
		assertTrue(first.isResumed());
		assertSame(activity, first.getActivity());
		assertSame(first, activity.getFragmentManager().findFragmentByTag("page"));
		assertEquals("first;", shown(activity));
	}

	public void testReplaceTakesTheFirstOut() {
		PageFragment first = PageFragment.of("first");
		show(first, false, false);
		show(PageFragment.of("second"), true, false);
		assertEquals("second;", shown(activity));
		assertFalse(first.isAdded());
		assertNull(first.getActivity());
	}

	public void testBackPopsTheBackStackFirst() {
		PageFragment first = PageFragment.of("first");
		show(first, false, false);
		show(PageFragment.of("second"), true, true);
		assertEquals("second;", shown(activity));
		press(KeyEvent.KEYCODE_BACK);
		assertEquals("first;", shown(activity));
		assertTrue(first.isResumed());
		assertFalse(activity.isFinishing());
		assertEquals(0, activity.getFragmentManager().getBackStackEntryCount());
	}

	public void testInstantiateMakesTheAppsClass() {
		Bundle args = new Bundle();
		args.putString("text", "made");
		Fragment made = Fragment.instantiate(activity, PageFragment.class.getName(), args);
		assertSame(PageFragment.class, made.getClass());
		assertEquals("made", made.getArguments().getString("text"));
		try {
			Fragment.instantiate(activity, "dev.dine.appcode.activities.Missing");
			fail("a missing class");
		} catch (Fragment.InstantiationException expected) {
		}
	}

	public void testAFragmentTagInALayout() {
		main(() -> activity.setContentView(R.layout.tagged));
		Fragment tagged = activity.getFragmentManager().findFragmentByTag("tagged");
		assertSame(PageFragment.class, tagged.getClass());
		assertTrue(tagged.isResumed());
		assertEquals("none", ((TextView)tagged.getView()).getText().toString());
		assertNotNull(tagged.getView().getParent());
	}

	public void testARecreatedActivityGetsItsStateAndFragments() throws Exception {
		PageFragment kept = PageFragment.of("kept");
		kept.setRetainInstance(true);
		PageFragment remade = PageFragment.of("remade");
		show(remade, false, false);
		main(() -> {
			activity.getFragmentManager().beginTransaction().add(kept, "kept").commit();
			activity.note = "noted";
		});
		main(() -> activity.recreate());
		await("second instance", () -> HostActivity.latest != activity && HostActivity.latest.log.contains("resume"));
		HostActivity now = HostActivity.latest;
		assertTrue(activity.isDestroyed());
		assertEquals("[create noted, start, restore noted, resume]", now.log.toString());
		FragmentManager manager = now.getFragmentManager();
		assertSame(kept, manager.findFragmentByTag("kept"));
		assertSame(now, kept.getActivity());
		Fragment again = manager.findFragmentByTag("page");
		assertNotSame(remade, again);
		assertTrue(again.isResumed());
		assertEquals("remade;", shown(now));
	}

	public void testFinishCancelsARecreate() throws Exception {
		main(() -> {
			activity.recreate();
			activity.finish();
		});
		await("destroy", () -> activity.isDestroyed());
		main(() -> {});
		assertSame(activity, HostActivity.latest);
		assertFalse("a finish saves nothing", activity.log.contains("save"));
	}

	public void testStateIsSavedWhenAnotherActivityCovers() throws Exception {
		main(() -> activity.startActivity(new Intent(activity, AnswerActivity.class)));
		await("stop", () -> activity.log.contains("stop"));
		assertEquals("[create null, start, resume, save, stop]", activity.log.toString()); // this APK targets 27: before onStop
		main(() -> AnswerActivity.latest.finish());
		await("second resume", () -> activity.log.lastIndexOf("resume") > 4);
		show(PageFragment.of("after"), false, false); // throws while the state counts as saved
		assertEquals("after;", shown(activity));
	}

	private void answer(int resultCode) throws Exception {
		await("answering activity", () -> AnswerActivity.latest != null);
		main(() -> {
			AnswerActivity.latest.setResult(resultCode);
			AnswerActivity.latest.finish();
		});
	}

	public void testAFragmentsResultReachesTheFragment() throws Exception {
		PageFragment fragment = PageFragment.of("asks");
		show(fragment, false, false);
		main(() -> fragment.startActivityForResult(new Intent(activity, AnswerActivity.class), 7));
		answer(42);
		await("result", () -> !fragment.log.isEmpty());
		assertEquals("[result 7 42]", fragment.log.toString());
		assertFalse(activity.log.toString().contains("result"));
	}

	public void testAResultReachesTheRecreatedCaller() throws Exception {
		main(() -> activity.startActivityForResult(new Intent(activity, AnswerActivity.class), 7));
		await("answering activity", () -> AnswerActivity.latest != null && activity.log.contains("stop"));
		main(() -> activity.recreate());
		await("second instance", () -> HostActivity.latest != activity && HostActivity.latest.log.contains("resume"));
		HostActivity now = HostActivity.latest;
		answer(42);
		main(() -> now.startActivity(new Intent(now, AnswerActivity.class))); // results wait for the next move to the front
		await("stop", () -> now.log.contains("stop"));
		main(() -> AnswerActivity.latest.finish());
		await("result", () -> now.log.contains("result 7 42"));
		assertFalse(activity.log.contains("result 7 42"));
	}

	public void testStateChangedByAResultSurvivesARecreateInIt() throws Exception {
		activity.note = "before";
		activity.onResult = () -> {
			activity.note = "after";
			activity.recreate();
		};
		main(() -> activity.startActivityForResult(new Intent(activity, AnswerActivity.class), 7));
		await("stop", () -> AnswerActivity.latest != null && activity.log.contains("stop"));
		answer(42);
		await("second instance", () -> HostActivity.latest != activity && HostActivity.latest.log.contains("resume"));
		assertEquals("[create after, start, restore after, resume]", HostActivity.latest.log.toString());
	}

	public void testALateFinishOfTheOldInstanceFinishesTheNewOne() throws Exception {
		main(() -> activity.recreate());
		await("second instance", () -> HostActivity.latest != activity && HostActivity.latest.log.contains("resume"));
		HostActivity now = HostActivity.latest;
		main(() -> activity.finish());
		await("destroy", () -> now.isDestroyed());
	}

	public void testALateFinishAnswersWithTheOldInstancesResult() throws Exception {
		main(() -> activity.startActivityForResult(new Intent(activity, HostActivity.class), 7));
		await("child", () -> HostActivity.latest != activity && HostActivity.latest.log.contains("resume"));
		HostActivity child = HostActivity.latest;
		main(() -> child.recreate());
		await("second child", () -> HostActivity.latest != child && HostActivity.latest.log.contains("resume"));
		main(() -> {
			child.setResult(42);
			child.finish();
		});
		await("result", () -> activity.log.toString().contains("result"));
		assertTrue(activity.log.toString(), activity.log.contains("result 7 42"));
		main(() -> activity.finish());
	}

	public void testAResultForAnInstanceNotYetCreatedWaits() throws Exception {
		main(() -> {
			activity.recreate();
			activity.dispatchActivityResult(7, 42, null);
		});
		await("second instance", () -> HostActivity.latest != activity && HostActivity.latest.log.contains("resume"));
		assertEquals("[create , start, restore , result 7 42, resume]", HostActivity.latest.log.toString());
		assertFalse(activity.log.contains("result 7 42"));
	}

	public void testACommitInOnNewIntent() throws Exception {
		main(() -> activity.startActivity(new Intent(activity, AnswerActivity.class)));
		await("stop", () -> activity.log.contains("stop"));
		activity.onIntent = () -> activity.getFragmentManager().beginTransaction().add(R.id.container, PageFragment.of("new"), "page").commit();
		main(() -> AnswerActivity.latest.startActivity(new Intent(activity, HostActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
		await("second resume", () -> activity.log.lastIndexOf("resume") > 4);
		main(() -> {});
		assertEquals("new;", shown(activity));
	}

	public void testAnOverrideThatSkipsSuperThrows() throws Exception {
		Intent intent = new Intent(activity, NoSuperActivity.class).setComponent(new android.content.ComponentName(activity, NoSuperActivity.class));
		Activity made = Activity.internalCreateActivity(activity.get_atl_loaded_app(), activity.atl_process_app(), NoSuperActivity.class.getName(), activity.get_atl_loaded_app().getNativeWindow(), intent);
		final String[] thrown = new String[1];
		main(() -> {
			try {
				java.lang.reflect.Method create = Activity.class.getDeclaredMethod("atlPerformCreate", Bundle.class);
				create.setAccessible(true);
				create.invoke(made, (Object)null);
			} catch (java.lang.reflect.InvocationTargetException e) {
				thrown[0] = e.getCause().getClass().getSimpleName();
			} catch (ReflectiveOperationException e) {
				throw new RuntimeException(e);
			}
		});
		assertEquals("SuperNotCalledException", thrown[0]);
	}
}
