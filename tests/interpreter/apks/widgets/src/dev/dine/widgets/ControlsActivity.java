// SPDX-License-Identifier: MIT
package dev.dine.widgets;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Html;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextPaint;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.SuperscriptSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.ToggleButton;

/* The Button family and ImageButton, for the interpreter suite's controls:main on headless and checks
 * by eye on gtk and iOS; labels differ case-insensitively, as `tools/dine dbg ui` matches them. */
public class ControlsActivity extends Activity {
	private static final String TAG = "controls";

	private int dp(int value) {
		return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout column = new LinearLayout(this);
		column.setOrientation(LinearLayout.VERTICAL);

		Button push = new Button(this);
		push.setText("push");
		push.setAllCaps(true);
		push.setOnClickListener(clickLogger("push"));
		column.addView(push);

		Button locked = new Button(this);
		locked.setText("locked");
		locked.setOnClickListener(clickLogger("locked"));
		locked.setEnabled(false);
		column.addView(locked);

		// wrapped, so the column doesn't stretch it: its height and width are the text plus the
		// background's padding
		Button framed = new Button(this);
		framed.setText("framed");
		framed.setBackgroundResource(R.drawable.framed);
		framed.setOnClickListener(clickLogger("framed"));
		column.addView(framed, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

		// a colour gives no padding: the toolkit's own spacing stays
		Button colored = new Button(this);
		colored.setText("colored");
		colored.setBackgroundColor(0xff3a5a4a);
		colored.setOnClickListener(clickLogger("colored"));
		column.addView(colored, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

		CheckBox check = new CheckBox(this);
		check.setText("check");
		check.setOnCheckedChangeListener(checkedLogger("check"));
		column.addView(check);

		RadioGroup group = new RadioGroup(this);
		final RadioButton red = radio(group, "red");
		radio(group, "green");
		group.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
			public void onCheckedChanged(RadioGroup g, int id) {
				Log.i(TAG, "controls radio " + (id == red.getId() ? "red" : "green"));
			}
		});
		column.addView(group);

		Switch toggle = new Switch(this);
		toggle.setText("switch");
		toggle.setOnCheckedChangeListener(checkedLogger("switch"));
		column.addView(toggle);

		final ToggleButton lamp = new ToggleButton(this);
		lamp.setTextOn("lamp on");
		lamp.setTextOff("lamp off");
		lamp.setText("lamp off");
		lamp.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				Log.i(TAG, "controls click toggle " + lamp.getText());
			}
		});
		column.addView(lamp);

		ImageButton image = new ImageButton(this);
		image.setImageDrawable(new ColorDrawable(0xFF00C000));
		image.setOnClickListener(clickLogger("image"));
		column.addView(image, new LinearLayout.LayoutParams(dp(48), dp(48)));

		TextView centered = new TextView(this);
		centered.setText("centered");
		centered.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
		column.addView(centered, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

		// a capped line ends in an ellipsis: the toolkit's state
		TextView tail = new TextView(this);
		tail.setText("tail");
		tail.setMaxLines(1);
		tail.setEllipsize(android.text.TextUtils.TruncateAt.END);
		column.addView(tail);

		TextView tinted = new TextView(this);
		tinted.setText("tinted");
		tinted.setTextColor(0xff336699);
		column.addView(tinted);

		// Html's spans as the toolkit's text runs, upper-cased with them
		TextView marked = new TextView(this);
		long parse = SystemClock.uptimeMillis(); // the first parse builds TagSoup's schema
		marked.setText(Html.fromHtml("<b>bold</b> &amp; caps"));
		Log.i(TAG, "controls html parsed in " + (SystemClock.uptimeMillis() - parse) + " ms");
		marked.setAllCaps(true);
		column.addView(marked);

		CheckBox icon = new CheckBox(this);
		icon.setText("icon");
		ColorDrawable square = new ColorDrawable(0xFF2196F3);
		square.setBounds(0, 0, dp(24), dp(24));
		icon.setCompoundDrawables(square, null, null, null);
		column.addView(icon);

		// each span changes the run once, as AOSP's TextLine draws it
		TextView sized = new TextView(this);
		sized.setTextSize(TypedValue.COMPLEX_UNIT_PX, 20);
		SpannableString spans = new SpannableString("twice up");
		spans.setSpan(new RelativeSizeSpan(2f), 0, 5, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
		spans.setSpan(new SuperscriptSpan(), 6, 8, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
		sized.setText(spans);
		column.addView(sized);
		TextPaint up = new TextPaint();
		up.set(sized.getPaint());
		new SuperscriptSpan().updateDrawState(up);
		Log.i(TAG, "controls superscript shift " + up.baselineShift);

		// a span set on the view's own text after setText
		TextView later = new TextView(this);
		later.setText("later", TextView.BufferType.SPANNABLE);
		((Spannable)later.getText()).setSpan(new StyleSpan(Typeface.BOLD), 0, 5, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
		column.addView(later);

		// the view's own family stays on a run that sets another thing
		TextView mono = new TextView(this);
		mono.setTypeface(Typeface.MONOSPACE);
		SpannableString code = new SpannableString("mono bold");
		code.setSpan(new StyleSpan(Typeface.BOLD), 5, 9, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
		mono.setText(code);
		column.addView(mono);

		// a hint shown with no colour of its own takes the one set later
		TextView late = new TextView(this);
		late.setHintTextColor((ColorStateList)null);
		late.setHint("late hint");
		late.setHintTextColor(0xff654321);
		column.addView(late);

		setContentView(column);
	}

	private RadioButton radio(RadioGroup group, String name) {
		RadioButton radio = new RadioButton(this);
		radio.setText(name);
		group.addView(radio);
		radio.setOnCheckedChangeListener(checkedLogger(name));
		return radio;
	}

	private View.OnClickListener clickLogger(final String name) {
		return new View.OnClickListener() {
			public void onClick(View v) {
				Log.i(TAG, "controls click " + name);
			}
		};
	}

	private CompoundButton.OnCheckedChangeListener checkedLogger(final String name) {
		return new CompoundButton.OnCheckedChangeListener() {
			public void onCheckedChanged(CompoundButton button, boolean checked) {
				Log.i(TAG, "controls checked " + name + " " + checked);
			}
		};
	}

	@Override
	protected void onResume() {
		super.onResume();
		Log.i(TAG, "controls shown");
	}
}
