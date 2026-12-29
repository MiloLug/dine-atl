// SPDX-License-Identifier: MIT
package dev.dine.isolationlib;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

/** Has counted to 3, and a thread of it holds Counter's lock from "keep" on. codeuser loads the same code. */
public class MainActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout column = new LinearLayout(this);
		column.setOrientation(LinearLayout.VERTICAL);
		button(column, "keep", v -> keep());
		button(column, "look", v -> {
			report();
			Late.log();
		});
		setContentView(column);
		report();
	}

	private void report() {
		try {
			Report.log(this, "owner");
		} catch (Exception e) {
			Log.i("code", "owner: " + Log.getStackTraceString(e));
		}
		Report.query(this, "owner");
	}

	private void button(LinearLayout column, String text, View.OnClickListener listener) {
		Button button = new Button(this);
		button.setText(text);
		button.setOnClickListener(listener);
		column.addView(button);
	}

	private static void keep() {
		Thread thread = new Thread(() -> {
			synchronized (Counter.class) {
				Counter.next();
				Counter.next();
				Log.i("code", "owner: counted to " + Counter.next() + ", keeps the lock");
				while (true) {
					try {
						Thread.sleep(Long.MAX_VALUE);
					} catch (InterruptedException e) {
						return;
					}
				}
			}
		});
		thread.setDaemon(true);
		thread.start();
	}

	@Override
	public void onBackPressed() {
		finish(); // the only activity: the app ends
	}
}
