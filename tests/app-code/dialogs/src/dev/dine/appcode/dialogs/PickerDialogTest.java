// SPDX-License-Identifier: MIT
package dev.dine.appcode.dialogs;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.widget.DatePicker;
import android.widget.TimePicker;
import dev.dine.appcode.helpers.PlainActivity;
import java.util.ArrayList;
import java.util.List;

public class PickerDialogTest extends android.test.InstrumentationTestCase {
	private PlainActivity activity;
	private final List<String> set = new ArrayList<>(); // main thread

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Intent intent = new Intent(getInstrumentation().getTargetContext(), PlainActivity.class);
		activity = (PlainActivity)getInstrumentation().startActivitySync(intent);
	}

	private DatePickerDialog dateDialog() {
		return new DatePickerDialog(activity, new DatePickerDialog.OnDateSetListener() {
			@Override
			public void onDateSet(DatePicker view, int year, int month, int day) {
				set.add(year + "-" + month + "-" + day);
			}
		}, 2020, 1, 29);
	}

	/** Without the pickers' natives only the one test fails, not the process. */
	private void onMain(final Runnable action) {
		final Throwable[] failure = new Throwable[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				try {
					action.run();
				} catch (RuntimeException | Error e) {
					failure[0] = e;
				}
			}
		});
		if (failure[0] != null)
			throw new AssertionError(failure[0]);
	}

	private void showAndClick(final AlertDialog dialog, final int button) {
		dialog.show();
		dialog.getButton(button).performClick();
	}

	public void testAcceptedDate() {
		final int[] year = new int[1];
		onMain(new Runnable() {
			public void run() {
				showAndClick(dateDialog(), DialogInterface.BUTTON_POSITIVE);
				DatePickerDialog dialog = dateDialog();
				dialog.updateDate(2021, 11, 31);
				year[0] = dialog.getDatePicker().getYear();
				showAndClick(dialog, DialogInterface.BUTTON_POSITIVE);
			}
		});
		assertEquals(2021, year[0]);
		assertEquals("[2020-1-29, 2021-11-31]", set.toString());
	}

	public void testCancelSetsNothing() {
		onMain(new Runnable() {
			public void run() {
				showAndClick(dateDialog(), DialogInterface.BUTTON_NEGATIVE);
			}
		});
		getInstrumentation().waitForIdleSync();
		assertEquals("[]", set.toString());
	}

	public void testAcceptedTime() {
		onMain(new Runnable() {
			public void run() {
				TimePickerDialog dialog = new TimePickerDialog(activity, new TimePickerDialog.OnTimeSetListener() {
					@Override
					public void onTimeSet(TimePicker view, int hour, int minute) {
						set.add(hour + ":" + minute);
					}
				}, 13, 5, true);
				dialog.updateTime(23, 59);
				showAndClick(dialog, DialogInterface.BUTTON_POSITIVE);
			}
		});
		assertEquals("[23:59]", set.toString());
	}
}
