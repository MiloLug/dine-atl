// SPDX-License-Identifier: MIT
package dev.dine.appcode.screen;

import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import dev.dine.appcode.helpers.PlainActivity;

// hides the status bar in its first layout, where the window also resolves its adjust mode
public class FirstLayoutActivity extends PlainActivity {
	volatile boolean hidden; // the listener got the hidden bar
	boolean inLayout;        // inside a layout pass

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		View content = new FrameLayout(this) {
			private boolean laid_out;

			@Override
			protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
				super.onLayout(changed, left, top, right, bottom);
				if (!laid_out)
					getWindow().getInsetsController().hide(WindowInsets.Type.statusBars());
				laid_out = true;
			}
		};
		content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
			public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
				for (StackTraceElement frame : new Throwable().getStackTrace())
					inLayout |= frame.getMethodName().equals("layoutInternal");
				hidden |= !insets.isVisible(WindowInsets.Type.statusBars());
				return insets;
			}
		});
		setContentView(content);
	}
}
