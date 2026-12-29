// SPDX-License-Identifier: MIT
package dev.dine.appcode.keyboard;

import android.content.Intent;
import android.inputmethodservice.InputMethodService;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import dev.dine.appcode.helpers.InputActivity;
import java.util.ArrayList;
import java.util.Arrays;

/** The life that launch_keyboard gives a keyboard. */
public class InputMethodServiceTest extends android.test.InstrumentationTestCase {
	private static final class Keyboard extends InputMethodService {
		final ArrayList<String> log = new ArrayList<>();

		@Override
		public void onCreate() {
			super.onCreate();
			log.add("create");
		}

		@Override
		public AbstractInputMethodImpl onCreateInputMethodInterface() {
			log.add("interface");
			return null;
		}

		@Override
		public void onBindInput() {
			log.add("bind");
		}

		@Override
		public void onStartInput(EditorInfo info, boolean restarting) {
			log.add("start " + (info.inputType == InputType.TYPE_CLASS_TEXT));
		}

		@Override
		public void onStartInputView(EditorInfo info, boolean restarting) {
			log.add("view " + (info.inputType == InputType.TYPE_CLASS_TEXT));
		}
	}

	public void testLife() throws Throwable {
		final InputActivity activity = (InputActivity)getInstrumentation().startActivitySync(
				new Intent(getInstrumentation().getTargetContext(), InputActivity.class));
		final Keyboard[] keyboard = new Keyboard[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				keyboard[0] = new Keyboard();
				keyboard[0].launch_keyboard(false);
				keyboard[0].hideWindow();
				activity.finish();
			}
		});
		assertEquals(Arrays.asList("create", "interface", "bind", "start true", "view true"), keyboard[0].log);
	}
}
