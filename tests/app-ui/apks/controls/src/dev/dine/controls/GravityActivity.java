// SPDX-License-Identifier: MIT
package dev.dine.controls;

import android.app.Activity;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.widget.FrameLayout;

// XML layout_gravity in a FrameLayout and in both LinearLayout orientations
public class GravityActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		FrameLayout root = new FrameLayout(this);
		LayoutInflater.from(this).inflate(R.layout.gravity, root, true);
		setContentView(root);
	}
}
