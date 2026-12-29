// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.accounts.Account;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.PopupMenu;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

/* A label per failure that needs input: a callback of a view or a window that throws, a component that can't be made.
 * The "dismiss" ones throw to the caller of dismiss(), which catches it. */
public class CallbacksActivity extends Activity {
	private static final int COLUMN_DP = 92, ROW_DP = 34, TOP_DP = 60;

	private FrameLayout content;
	private int cells;

	private static RuntimeException crash(String where) {
		return new IllegalStateException("crash in " + where);
	}

	private static void log(String line) {
		Log.i("crash", "crash " + line);
	}

	/* Throws when its window goes. */
	private static final class Going extends View {
		private final String where;
		private boolean thrown;

		Going(Context context, String where) {
			super(context);
			this.where = where;
		}

		@Override
		protected void onWindowVisibilityChanged(int visibility) {
			super.onWindowVisibilityChanged(visibility);
			if (visibility == VISIBLE || thrown)
				return;
			thrown = true;
			throw crash(where);
		}
	}

	private int px(int dp) {
		return Math.round(dp * getResources().getDisplayMetrics().density);
	}

	private <T extends View> T add(T view) {
		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(px(COLUMN_DP - 4), px(ROW_DP - 4), Gravity.LEFT | Gravity.TOP);
		params.leftMargin = px(4 + cells % 4 * COLUMN_DP);
		params.topMargin = px(TOP_DP + cells / 4 * ROW_DP);
		cells++;
		content.addView(view, params);
		return view;
	}

	private TextView label(String text) {
		return label(new TextView(this), text);
	}

	private TextView label(TextView view, String text) {
		add(view);
		view.setText(text);
		view.setTextSize(11);
		return view;
	}

	private void label(String text, Runnable click) {
		label(text).setOnClickListener(v -> click.run());
	}

	private EditText field(String hint) {
		EditText field = add(new EditText(this));
		field.setHint(hint);
		field.setTextSize(11);
		return field;
	}

	private AlertDialog dialog(Going view) {
		AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Crash test").setView(view).create();
		dialog.setOnDismissListener(d -> log("dialog dismissed"));
		dialog.show();
		return dialog;
	}

	private void open(String className, int flags) {
		startActivity(new Intent().setClassName(this, "dev.dine.crashes." + className).addFlags(flags));
	}

	private void bind(Class<?> service) {
		try {
			bindService(new Intent(this, service), new ServiceConnection() {
				@Override
				public void onServiceConnected(ComponentName name, IBinder binder) {
					log("bound");
				}

				@Override
				public void onServiceDisconnected(ComponentName name) {}
			}, BIND_AUTO_CREATE);
			log("bind returned");
		} catch (RuntimeException e) {
			log("caught " + e.getMessage());
		}
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		if (event.getAction() == KeyEvent.ACTION_DOWN && event.getKeyCode() == KeyEvent.KEYCODE_A)
			throw crash("a key");
		return super.dispatchKeyEvent(event);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		content = new FrameLayout(this);
		input();
		windows();
		components();
		setContentView(content);
		log("callbacks ready");
	}

	private void input() {
		// UIKit's own click exists for a Button only
		label(new Button(this), "click").setOnClickListener(v -> { throw crash("a click"); });
		label("touch").setOnTouchListener((view, event) -> { throw crash("a touch"); });
		field("key");
		field("text").addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence text, int start, int count, int after) {}

			@Override
			public void onTextChanged(CharSequence text, int start, int before, int count) {
				throw crash("a text watcher");
			}

			@Override
			public void afterTextChanged(Editable text) {}
		});
		ScrollView scroller = add(new ScrollView(this) {
			@Override
			protected void onScrollChanged(int left, int top, int oldLeft, int oldTop) {
				super.onScrollChanged(left, top, oldLeft, oldTop);
				throw crash("a scroll");
			}
		});
		View tall = new View(this);
		tall.setMinimumHeight(px(1000));
		scroller.addView(tall);
		label("scroll", () -> scroller.smoothScrollTo(0, px(200)));
		label("global layout", () -> {
			content.getViewTreeObserver().addOnGlobalLayoutListener(() -> { throw crash("a global layout"); });
			content.requestLayout();
		});
		label("pre-draw", () -> {
			content.getViewTreeObserver().addOnPreDrawListener(() -> { throw crash("a pre-draw"); });
			content.invalidate();
		});
	}

	private void windows() {
		// a list's listener runs in the platform's answer, a button's in a message after it
		label("dialog", () -> new AlertDialog.Builder(this).setTitle("Crash test")
				.setItems(new String[] {"Red"}, (dialog, which) -> { throw crash("a dialog"); }).show());
		TextView menu = label("menu");
		menu.setOnClickListener(v -> {
			PopupMenu popup = new PopupMenu(this, menu);
			popup.getMenu().add("Copy");
			popup.setOnMenuItemClickListener(item -> { throw crash("a menu"); });
			popup.show();
		});
		label("dismiss menu", () -> {
			PopupMenu popup = new PopupMenu(this, content);
			popup.getMenu().add("Copy");
			popup.setOnDismissListener(p -> { throw crash("a dismissed menu"); });
			popup.show();
			try {
				popup.dismiss();
				log("menu dismissed quietly");
			} catch (IllegalStateException e) {
				log("caught " + e.getMessage());
			}
		});
		label("dismiss dialog", () -> {
			AlertDialog dialog = dialog(new Going(this, "a dismissed dialog"));
			try {
				dialog.dismiss();
				log("dialog dismissed quietly");
			} catch (IllegalStateException e) {
				log("caught " + e.getMessage() + ", showing " + dialog.isShowing());
			}
			dialog.show();
			log("shown again " + dialog.isShowing());
			dialog.dismiss();
		});
		label("dismiss both", () -> {
			AlertDialog dialog = dialog(new Going(this, "a dismissed dialog"));
			PopupWindow popup = new PopupWindow(new Going(this, "its popup"), px(40), px(40));
			popup.showAtLocation(dialog.getWindow().getDecorView(), Gravity.CENTER, 0, 0);
			try {
				dialog.dismiss();
			} catch (IllegalStateException e) {
				log("caught " + e.getMessage());
			}
		});
	}

	private void components() {
		label("create service", () -> {
			try {
				startService(new Intent(this, CreateService.class));
				log("start returned");
			} catch (RuntimeException e) {
				log("caught " + e.getMessage());
			}
		});
		label("start service", () -> startService(new Intent(this, BindService.class)));
		label("bind service", () -> bind(BindService.class));
		label("sync", () -> ContentResolver.requestSync(new Account("crash", "dev.dine.crashes.account"), "dev.dine.crashes.sync", new Bundle()));
		label("no class", () -> open("MissingActivity", 0));
		label("no class, top", () -> open("MissingActivity", Intent.FLAG_ACTIVITY_CLEAR_TOP));
		label("no activity", () -> open("NoActivity", 0));
		label("no activity, top", () -> open("NoActivity", Intent.FLAG_ACTIVITY_CLEAR_TOP));
		label("attach", () -> open("AttachActivity", 0));
		label("no job", () -> ((JobScheduler)getSystemService(JOB_SCHEDULER_SERVICE)).schedule(
				new JobInfo.Builder(1, new ComponentName(getPackageName(), "dev.dine.crashes.MissingJob")).setMinimumLatency(1).build()));
	}
}
