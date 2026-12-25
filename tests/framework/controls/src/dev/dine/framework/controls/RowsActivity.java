// SPDX-License-Identifier: MIT
package dev.dine.framework.controls;

import android.app.ListActivity;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import java.util.ArrayList;
import java.util.List;

public class RowsActivity extends ListActivity {
	final List<String> clicks = new ArrayList<>();

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setListAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new String[] {"one", "two", "three"}));
	}

	@Override
	protected void onListItemClick(ListView l, View v, int position, long id) {
		clicks.add(position + " " + l.getItemAtPosition(position) + " " + (l == getListView()));
	}
}
