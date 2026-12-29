// SPDX-License-Identifier: MIT
package dev.dine.input;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.TextView;

/* A view that two fingers zoom: "pinch end <percent of its size> focus <x>,<y>", the last zoom's focus in dp of the view. */
public class PinchActivity extends Activity {
	private static final String TAG = "input";
	private float scale, x, y;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		final float density = getResources().getDisplayMetrics().density;
		final ScaleGestureDetector detector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
			@Override
			public boolean onScaleBegin(ScaleGestureDetector d) {
				scale = 1;
				return true;
			}

			@Override
			public boolean onScale(ScaleGestureDetector d) {
				scale *= d.getScaleFactor();
				x = d.getFocusX(); // at the end it is the finger's that is left
				y = d.getFocusY();
				return true;
			}

			@Override
			public void onScaleEnd(ScaleGestureDetector d) {
				Log.i(TAG, "pinch end " + Math.round(scale * 100) + " focus " + Math.round(x / density) + "," + Math.round(y / density));
			}
		});
		TextView map = new TextView(this);
		map.setText("map");
		map.setOnTouchListener(new View.OnTouchListener() {
			public boolean onTouch(View v, MotionEvent event) {
				return detector.onTouchEvent(event);
			}
		});
		setContentView(map);
	}
}
