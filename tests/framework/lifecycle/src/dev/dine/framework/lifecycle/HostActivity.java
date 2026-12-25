// SPDX-License-Identifier: MIT
package dev.dine.framework.lifecycle;

import android.app.Activity;
import android.app.Fragment;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class HostActivity extends Activity {
	static volatile HostActivity latest;

	final List<String> log = Collections.synchronizedList(new ArrayList<String>());
	String note = "";
	Runnable onResult, onIntent;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		latest = this;
		log.add("create " + (savedInstanceState == null ? null : savedInstanceState.getString("note")));
		FrameLayout container = new FrameLayout(this);
		container.setId(R.id.container);
		setContentView(container);
	}

	@Override
	protected void onStart() {
		super.onStart();
		log.add("start");
	}

	@Override
	protected void onRestoreInstanceState(Bundle savedInstanceState) {
		super.onRestoreInstanceState(savedInstanceState);
		log.add("restore " + savedInstanceState.getString("note"));
	}

	@Override
	protected void onResume() {
		super.onResume();
		log.add("resume");
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putString("note", note);
		log.add("save");
	}

	@Override
	protected void onStop() {
		super.onStop();
		log.add("stop");
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		log.add("result " + requestCode + " " + resultCode);
		if (onResult != null)
			onResult.run();
	}

	@Override
	protected void onNewIntent(Intent intent) {
		log.add("new intent");
		if (onIntent != null)
			onIntent.run();
	}

	public static class PageFragment extends Fragment {
		final List<String> log = Collections.synchronizedList(new ArrayList<String>());

		static PageFragment of(String text) {
			PageFragment fragment = new PageFragment();
			Bundle args = new Bundle();
			args.putString("text", text);
			fragment.setArguments(args);
			return fragment;
		}

		@Override
		public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
			TextView view = new TextView(inflater.getContext());
			view.setText(getArguments() == null ? "none" : getArguments().getString("text"));
			return view;
		}

		@Override
		public void onActivityResult(int requestCode, int resultCode, Intent data) {
			log.add("result " + requestCode + " " + resultCode);
		}
	}
}
