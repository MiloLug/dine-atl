// SPDX-License-Identifier: MIT
package dev.dine.controls;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.DatePicker;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.ThemedSpinnerAdapter;
import android.widget.TimePicker;

// gtk only: the controls with natives nowhere else. The app's own changes run once they are shown.
public class PickersActivity extends Activity {
	private static final String TAG = "controls";

	private Spinner spinner;
	private SeekBar slider;
	private DatePicker date;
	private TimePicker time;
	private int bound;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout column = new LinearLayout(this);
		column.setOrientation(LinearLayout.VERTICAL);

		spinner = new Spinner(this);
		ArrayAdapter<String> planets = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item,
		    new String[] {"Mercury", "Venus", "A long name for Earth"}) {
			@Override
			public View getDropDownView(int position, View convertView, ViewGroup parent) {
				bound |= 1 << position;
				return super.getDropDownView(position, convertView, parent);
			}

			@Override
			public boolean isEnabled(int position) {
				return position != 1;
			}
		};
		planets.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
		spinner.setAdapter(planets);
		spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
			@Override
			public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
				Log.i(TAG, "pickers item " + position + " " + parent.getSelectedItem());
			}

			@Override
			public void onNothingSelected(AdapterView<?> parent) {
				Log.i(TAG, "pickers item none");
			}
		});
		column.addView(spinner, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

		slider = new SeekBar(this);
		slider.setMax(10);
		slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			@Override
			public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
				Log.i(TAG, "pickers slider " + progress + " " + fromUser);
				bar.setEnabled(progress < 9); // by hand: a drag to the end still hears its stop
			}

			@Override
			public void onStartTrackingTouch(SeekBar bar) {
				Log.i(TAG, "pickers slider start");
			}

			@Override
			public void onStopTrackingTouch(SeekBar bar) {
				Log.i(TAG, "pickers slider stop");
			}
		});
		column.addView(slider);

		date = new DatePicker(this);
		// as AOSP's DatePickerDialog: init again from inside the report
		DatePicker.OnDateChangedListener again = new DatePicker.OnDateChangedListener() {
			@Override
			public void onDateChanged(DatePicker view, int year, int month, int day) {
				Log.i(TAG, "pickers date " + year + "-" + month + "-" + day);
				view.init(year, month, day, this);
			}
		};
		date.init(2024, 1, 29, again);
		column.addView(date);

		time = new TimePicker(this);
		time.setIs24HourView(true);
		time.setHour(8);
		time.setMinute(40);
		time.setOnTimeChangedListener((view, hour, minute) -> Log.i(TAG, "pickers time " + hour + ":" + minute));
		column.addView(time);

		// says nothing before the user picks a day
		new DatePickerDialog(this, (view, year, month, day) -> Log.i(TAG, "pickers dialog set"), 2024, 1, 29);

		Spinner themed = (Spinner)getLayoutInflater().inflate(R.layout.themed_spinner, column, false);
		Resources.Theme popup = ((ThemedSpinnerAdapter)themed.getAdapter()).getDropDownViewTheme();
		TypedValue tag = new TypedValue();
		if (popup != null)
			popup.resolveAttribute(android.R.attr.tag, tag, true);
		Log.i(TAG, "pickers theme " + tag.string);

		setContentView(column);
		new Handler().postDelayed(this::change, 500);
	}

	private void change() {
		Log.i(TAG, "pickers sizes " + (spinner.getHeight() > 0 && slider.getHeight() > 0 && date.getHeight() > 100 && time.getHeight() > 50));
		date.updateDate(2023, 1, 31);
		Log.i(TAG, "pickers date is " + date.getYear() + "-" + date.getMonth() + "-" + date.getDayOfMonth());
		time.setHour(23);
		time.setMinute(5);
		slider.setProgress(4);
		slider.setProgress(4);
		spinner.setSelection(2);
		spinner.performClick();
		new Handler().postDelayed(() -> Log.i(TAG, "pickers list bound " + bound), 1000);
	}
}
