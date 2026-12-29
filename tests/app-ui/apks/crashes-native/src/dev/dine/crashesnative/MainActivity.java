// SPDX-License-Identifier: MIT
package dev.dine.crashesnative;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.io.InputStream;
import java.nio.ByteBuffer;

/* A callback for each upcall ATL makes on the paths of crashes/native.py. The TouchView is 200x60 at the top, the
 * field 200x60 below it. */
public class MainActivity extends Activity {
	static void log(String line) {
		Log.i("fail", "fail " + line);
	}

	static class TouchView extends View {
		TouchView(Context context) {
			super(context);
			setFocusable(true);
			setFocusableInTouchMode(true);
		}

		@Override
		protected int getSuggestedMinimumWidth() {
			return 20;
		}

		@Override
		protected int getSuggestedMinimumHeight() {
			return 20;
		}

		@Override
		protected void onDraw(Canvas canvas) {
			canvas.drawColor(0xff336699);
		}

		@Override
		public boolean onTouchEvent(MotionEvent event) {
			if (event.getAction() == MotionEvent.ACTION_DOWN)
				requestFocus();
			invalidate();
			return true;
		}

		@Override
		public boolean onKeyDown(int code, KeyEvent event) {
			return code == KeyEvent.KEYCODE_A || super.onKeyDown(code, event);
		}

		@Override
		public WindowInsets onApplyWindowInsets(WindowInsets insets) {
			return super.onApplyWindowInsets(insets);
		}
	}

	private static void add(LinearLayout list, View view, int height) {
		list.addView(view, new LinearLayout.LayoutParams(200, height));
	}

	private void button(LinearLayout list, String label, Runnable action) {
		Button button = new Button(this);
		button.setText(label);
		button.setOnClickListener(v -> action.run());
		add(list, button, 40);
	}

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		LinearLayout list = new LinearLayout(this);
		list.setOrientation(LinearLayout.VERTICAL);
		add(list, new TouchView(this), 60);
		EditText field = new EditText(this);
		field.setSingleLine();
		field.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {
			}

			public void onTextChanged(CharSequence s, int start, int before, int count) {
			}

			public void afterTextChanged(Editable s) {
			}
		});
		add(list, field, 60);
		button(list, "next", () -> startActivityForResult(new Intent(this, NextActivity.class), 1));
		button(list, "relayout", () -> {
			list.getWindowVisibleDisplayFrame(new Rect());
			list.requestLayout();
		});
		button(list, "dialog", () -> new AlertDialog.Builder(this).setTitle("title").setMessage("message")
				.setPositiveButton("OK", (dialog, which) -> { }).setOnDismissListener(dialog -> { }).show());
		button(list, "panel", () -> new AlertDialog.Builder(this).setView(new EditText(this)).setPositiveButton("OK", null).show());
		button(list, "data", this::data);
		setContentView(list);
		getWindow().setTitle("fail");
		list.getViewTreeObserver().addOnGlobalLayoutListener(() -> { });
		list.getViewTreeObserver().addOnPreDrawListener(() -> true);
	}

	@Override
	protected void onResume() {
		super.onResume();
		new Handler().post(() -> log("ready main"));
	}

	@Override
	protected void onActivityResult(int request, int result, Intent data) {
		log("result " + result);
	}

	private void data() {
		try (InputStream in = getAssets().open("text.txt")) {
			in.read(new byte[16]);
		} catch (Exception e) {
			log("asset " + e);
		}
		try {
			Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
			ByteBuffer pixels = ByteBuffer.allocate(64);
			bitmap.copyPixelsToBuffer(pixels);
			pixels.rewind();
			bitmap.copyPixelsFromBuffer(pixels);
			pixels.rewind();
			bitmap.copyPixelsFromBuffer(pixels.asReadOnlyBuffer());
		} catch (Exception e) {
			log("bitmap " + e);
		}
		try (SQLiteDatabase base = SQLiteDatabase.create(null)) {
			base.execSQL("create table t (a integer, b text, c real, d blob)");
			base.execSQL("insert into t values (1, 'one', 1.5, x'01'), (2, null, 2.5, null)");
			base.addCustomFunction("told", 1, args -> { });
			base.execSQL("insert into t select a, told(b), c, d from t");
			try (Cursor rows = base.rawQuery("select * from t", null)) {
				while (rows.moveToNext())
					rows.getString(1);
			}
		} catch (Exception e) {
			log("sqlite " + e);
		}
		log("data done");
	}
}
