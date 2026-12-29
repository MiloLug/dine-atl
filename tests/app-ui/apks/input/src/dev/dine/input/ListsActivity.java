// SPDX-License-Identifier: MIT
package dev.dine.input;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ListView;

/* A list of 100 rows scrolled by 600 px once laid out: the first row shown is logged, and each row clicked. */
public class ListsActivity extends Activity {
	private static final String TAG = "input";

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		String[] items = new String[100];
		for (int i = 0; i < items.length; i++)
			items[i] = "item " + i;
		final ListView list = new ListView(this);
		list.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, items));
		list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
			public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
				Log.i(TAG, "lists click " + position);
			}
		});
		setContentView(list);
		list.post(new Runnable() {
			public void run() {
				list.scrollListBy(600);
				Log.i(TAG, "lists first " + list.getFirstVisiblePosition() + " of " + list.getChildCount() + " shown");
			}
		});
	}
}
