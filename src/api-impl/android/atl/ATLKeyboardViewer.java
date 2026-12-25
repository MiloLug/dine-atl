/* SPDX-License-Identifier: MIT */
package android.atl;

import android.app.Activity;
import android.app.ContextImpl;
import android.inputmethodservice.InputMethodService;
import android.os.Bundle;

/** Shows an app's on-screen keyboard on gtk (doc/KeyboardViewer.md). */
public class ATLKeyboardViewer extends Activity {
	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		String name = getIntent().getStringExtra("kb_class");
		if (name == null)
			usage("no kb_class");
		ATLLoadedApp app = get_atl_loaded_app();
		InputMethodService keyboard = null;
		try {
			keyboard = app.loadClass(name.replace('/', '.')).asSubclass(InputMethodService.class).getConstructor().newInstance();
		} catch (ReflectiveOperationException | ClassCastException e) {
			usage("no InputMethodService " + name + ": " + e);
		}
		keyboard.atl_attach_base_context(new ContextImpl(app.createDefaultResources(), app, app, app.pkg.applicationInfo.theme));
		keyboard.launch_keyboard(!"off".equals(getIntent().getStringExtra("layershell")));
	}

	private static void usage(String problem) {
		System.err.println("ATLKeyboardViewer: " + problem);
		System.err.println("usage: -l android/atl/ATLKeyboardViewer -e kb_class=<the app's InputMethodService> [-e layershell=off]");
		System.exit(1);
	}
}
