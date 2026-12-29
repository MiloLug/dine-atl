// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.content.res.AssetManager;
import android.os.Bundle;
import java.lang.reflect.Method;

// a null name to a native that takes none
public class JniErrorActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		try {
			Method open = AssetManager.class.getDeclaredMethod("nativeOpen", long.class, String.class, int.class);
			open.setAccessible(true);
			open.invoke(null, 0L, null, 0);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}
}
