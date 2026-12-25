// SPDX-License-Identifier: MIT
package dev.dine.framework.controls;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Parcel;
import android.preference.CheckBoxPreference;
import android.preference.EditTextPreference;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceManager;
import android.preference.PreferenceScreen;
import android.util.TypedValue;
import android.view.View;
import android.widget.CheckBox;
import android.widget.ListView;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.util.concurrent.Callable;

@SuppressWarnings("deprecation")
public class PreferenceTest extends android.test.InstrumentationTestCase {
	private SharedPreferences saved;
	private Activity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		saved = PreferenceManager.getDefaultSharedPreferences(getInstrumentation().getTargetContext());
		saved.edit().clear().commit();
		SettingsActivity.latest = null;
	}

	@Override
	protected void tearDown() throws Exception {
		if (activity != null)
			main(() -> activity.finish());
		getInstrumentation().waitForIdleSync();
		super.tearDown();
	}

	private void main(Runnable run) {
		getInstrumentation().runOnMainSync(run);
	}

	private <T> T onMain(Callable<T> call) {
		Object[] result = new Object[1];
		main(() -> {
			try {
				result[0] = call.call();
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		});
		@SuppressWarnings("unchecked") T answer = (T)result[0];
		return answer;
	}

	private void await(String what, Callable<Boolean> met) throws Exception {
		for (int i = 0; i < 250 && !onMain(met); i++)
			Thread.sleep(20);
		assertTrue(what, onMain(met));
	}

	private Intent intent(Class<?> activity) {
		return new Intent(getInstrumentation().getTargetContext(), activity);
	}

	// as an app starts it: startActivitySync makes the activity, and so its Handler, off the main thread (:=general-todo::ATL-340=:)
	private SettingsActivity settings(Intent intent) throws Exception {
		getInstrumentation().getTargetContext().startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		await("the activity", () -> SettingsActivity.latest != null);
		SettingsActivity settings = SettingsActivity.latest;
		activity = settings;
		await("rows", () -> settings.getListView().getChildCount() > 0);
		return settings;
	}

	private SettingsActivity settings() throws Exception {
		return settings(intent(SettingsActivity.class));
	}

	private static View row(ListView list, String title) {
		for (int i = 0; i < list.getChildCount(); i++) {
			TextView view = list.getChildAt(i).findViewById(android.R.id.title);
			if (view != null && title.equals(view.getText().toString()))
				return list.getChildAt(i);
		}
		return null;
	}

	private void click(ListView list, String title) {
		assertNotNull(title, onMain(() -> row(list, title)));
		main(() -> {
			View row = row(list, title);
			int position = list.getPositionForView(row);
			list.performItemClick(row, position, list.getItemIdAtPosition(position));
		});
	}

	private boolean checked(ListView list, String title) {
		return onMain(() -> ((CheckBox)row(list, title).findViewById(android.R.id.checkbox)).isChecked());
	}

	public void testTheXmlsRowsShow() throws Exception {
		ListView list = settings().getListView();
		for (String title : new String[] {"Sync", "Size", "Name", "More"})
			assertNotNull(title, onMain(() -> row(list, title)));
		assertNull("a nested screen's row", onMain(() -> row(list, "Nested")));
	}

	public void testAClickTogglesAndSavesACheckBox() throws Exception {
		ListView list = settings().getListView();
		assertFalse(checked(list, "Sync"));
		click(list, "Sync");
		await("the box is checked", () -> ((CheckBox)row(list, "Sync").findViewById(android.R.id.checkbox)).isChecked());
		assertTrue(saved.getBoolean("sync", false));
		click(list, "Sync");
		await("the box is unchecked", () -> !((CheckBox)row(list, "Sync").findViewById(android.R.id.checkbox)).isChecked());
		assertFalse(saved.getBoolean("sync", true));
	}

	public void testADependencyDisablesItsDependent() throws Exception {
		SettingsActivity settings = settings();
		Preference size = settings.findPreference("size");
		assertFalse(onMain(size::isEnabled));
		assertFalse(onMain(() -> row(settings.getListView(), "Size").isEnabled()));
		click(settings.getListView(), "Sync");
		assertTrue(onMain(size::isEnabled));
		await("the row is enabled", () -> row(settings.getListView(), "Size").isEnabled());
	}

	// the ui backend's entry: a String list's rows are the alert's own
	private static void pick(AlertDialog dialog, int row) {
		try {
			Method method = AlertDialog.class.getDeclaredMethod("atlDialogResult", int.class);
			method.setAccessible(true);
			method.invoke(dialog, row);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	public void testAListsChoiceIsSaved() throws Exception {
		saved.edit().putBoolean("sync", true).commit();
		SettingsActivity settings = settings();
		ListPreference size = (ListPreference)settings.findPreference("size");
		assertEquals("m", size.getValue());
		click(settings.getListView(), "Size");
		AlertDialog dialog = (AlertDialog)size.getDialog();
		assertTrue(dialog.isShowing());
		assertEquals(1, (int)onMain(() -> dialog.getListView().getCheckedItemPosition()));
		main(() -> pick(dialog, 0));
		await("the choice closes the dialog", () -> size.getDialog() == null);
		assertEquals("Small", size.getEntry());
		assertEquals("s", saved.getString("size", null));
	}

	public void testAnEditedTextIsSavedOnOkOnly() throws Exception {
		SettingsActivity settings = settings();
		EditTextPreference name = (EditTextPreference)settings.findPreference("name");
		for (int button : new int[] {DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_POSITIVE}) {
			click(settings.getListView(), "Name");
			assertEquals("nobody", onMain(() -> name.getEditText().getText().toString()));
			main(() -> {
				name.getEditText().setText("somebody");
				((AlertDialog)name.getDialog()).getButton(button).performClick();
			});
			await("the button closes the dialog", () -> name.getDialog() == null);
			assertEquals(button == DialogInterface.BUTTON_POSITIVE ? "somebody" : "nobody", saved.getString("name", null));
		}
	}

	public void testDefaultValuesAreSetOnce() {
		saved.edit().putString("name", "kept").commit();
		android.content.Context context = getInstrumentation().getTargetContext();
		context.getSharedPreferences(PreferenceManager.KEY_HAS_SET_DEFAULT_VALUES, 0).edit().clear().commit();
		main(() -> PreferenceManager.setDefaultValues(context, R.xml.settings, false));
		assertEquals("kept", saved.getString("name", null));
		assertEquals("m", saved.getString("size", null));
		saved.edit().remove("size").commit();
		main(() -> PreferenceManager.setDefaultValues(context, R.xml.settings, false));
		assertNull(saved.getString("size", null));
		main(() -> PreferenceManager.setDefaultValues(context, R.xml.settings, true));
		assertEquals("m", saved.getString("size", null));
	}

	public void testAFragmentInAPlainActivity() throws Exception {
		activity = getInstrumentation().startActivitySync(intent(SettingsFragmentActivity.class));
		await("rows", () -> {
			ListView list = activity.findViewById(android.R.id.list);
			return list != null && list.getChildCount() > 0;
		});
		ListView list = onMain(() -> (ListView)activity.findViewById(android.R.id.list));
		click(list, "Sync");
		assertTrue(saved.getBoolean("sync", false));
		PreferenceFragment fragment = (PreferenceFragment)activity.getFragmentManager().findFragmentByTag("settings");
		assertTrue(((CheckBoxPreference)fragment.findPreference("sync")).isChecked());
	}

	public void testAnOpenDialogComesBackAfterARecreate() throws Exception {
		SettingsActivity settings = settings();
		click(settings.getListView(), "Name");
		main(() -> settings.recreate());
		await("second instance", () -> SettingsActivity.latest != null && SettingsActivity.latest != settings);
		SettingsActivity now = SettingsActivity.latest;
		activity = now;
		EditTextPreference name = (EditTextPreference)now.findPreference("name");
		await("the dialog is back", () -> name.getDialog() != null && name.getDialog().isShowing());
		main(() -> name.getDialog().dismiss());
	}

	public void testStatesSurviveAParcel() throws Exception {
		SettingsActivity settings = settings();
		click(settings.getListView(), "Name");
		PreferenceScreen screen = settings.getPreferenceScreen();
		Bundle state = new Bundle();
		main(() -> screen.saveHierarchyState(state));
		assertTrue(state.containsKey("sync"));
		EditTextPreference name = (EditTextPreference)settings.findPreference("name");
		main(() -> name.getDialog().dismiss());
		await("the first dialog is gone", () -> name.getDialog() == null); // onDismiss comes by message
		Parcel parcel = Parcel.obtain();
		parcel.writeBundle(state);
		parcel.setDataPosition(0);
		Bundle read = parcel.readBundle(getClass().getClassLoader());
		main(() -> screen.restoreHierarchyState(read));
		assertTrue("the dialog state came through", onMain(() -> name.getDialog() != null && name.getDialog().isShowing()));
		main(() -> name.getDialog().dismiss());
	}

	private void nestedScreen(Intent intent, String mark) throws Exception {
		SettingsActivity settings = settings(intent);
		click(settings.getListView(), "More");
		Dialog dialog = ((PreferenceScreen)settings.findPreference("more")).getDialog();
		TypedValue value = new TypedValue();
		assertTrue(dialog.getContext().getTheme().resolveAttribute(android.R.attr.tag, value, true));
		assertEquals(mark, String.valueOf(value.string));
		dialog.getContext().getTheme().resolveAttribute(android.R.attr.windowIsFloating, value, true);
		assertEquals("floats", 0, value.data);
		ListView list = onMain(() -> (ListView)dialog.findViewById(android.R.id.list));
		await("nested rows", () -> row(list, "Nested") != null);
		click(list, "Nested");
		assertTrue(saved.getBoolean("nested", false));
		main(() -> dialog.dismiss());
	}

	public void testANestedScreenTakesTheManifestsTheme() throws Exception {
		nestedScreen(intent(SettingsActivity.class), "manifest");
	}

	public void testANestedScreenTakesTheThemeSetLater() throws Exception {
		nestedScreen(intent(SettingsActivity.class).putExtra(SettingsActivity.THEME, R.style.MarkedLater), "later");
	}
}
