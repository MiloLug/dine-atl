// SPDX-License-Identifier: MIT
package dev.dine.codeuser;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;

/** Loads the code of dev.dine.code, which runs beside it. */
public class MainActivity extends Activity {
	private Context code;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Button use = new Button(this);
		use.setText("use");
		use.setOnClickListener(v -> {
			try {
				use();
			} catch (Exception e) {
				Log.i("code", "user: " + Log.getStackTraceString(e));
			}
		});
		setContentView(use);
		Log.i("code", "user: ready");
	}

	private Class<?> load(String name) throws Exception {
		return code.getClassLoader().loadClass("dev.dine.code." + name);
	}

	private void use() throws Exception {
		if (code == null) {
			code = createPackageContext("dev.dine.code", CONTEXT_INCLUDE_CODE | CONTEXT_IGNORE_SECURITY);
			load("Report").getMethod("log", Context.class, String.class).invoke(null, code, "user");
		} else { // a class that isn't loaded yet
			load("Late").getMethod("log").invoke(null);
			load("Report").getMethod("night", Context.class, String.class).invoke(null, code, "user");
		}
		load("Report").getMethod("query", Context.class, String.class).invoke(null, code, "user");
		Log.i("code", "user: counted to " + load("Counter").getMethod("next").invoke(null));
	}

	@Override
	public void onBackPressed() {
		finish(); // the only activity: the app ends
	}
}
