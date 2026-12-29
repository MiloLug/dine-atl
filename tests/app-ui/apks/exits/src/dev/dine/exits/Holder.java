// SPDX-License-Identifier: MIT
package dev.dine.exits;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.atl.ATLTestHooks;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Typeface;
import android.media.SoundPool;
import android.os.AsyncTask;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Parcel;
import android.os.Parcelable;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.TextKeyListener;
import android.text.style.CharacterStyle;
import android.text.style.ClickableSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Serializable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;
import java.time.temporal.Temporal;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalField;
import java.time.temporal.TemporalUnit;
import java.time.temporal.ValueRange;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.RecursiveAction;

/* What an app leaves behind when it ends in the middle of things. */
final class Holder {
	private static PendingIntent held;

	private Holder() {}

	public enum Kind {
		KEPT,
		DROPPED
	}

	@Retention(RetentionPolicy.RUNTIME)
	public @interface Marked {
		Kind value();
	}

	@Marked(Kind.KEPT)
	public static class MarkedOne implements Serializable {}

	public static class Bar extends View {
		public Bar(Context context) {
			super(context);
		}

		public void setLength(float length) {}
		public float getLength() {
			return 0;
		}
	}

	public static class Link extends ClickableSpan {
		private final Activity activity;

		Link(Activity activity) {
			this.activity = activity;
		}

		@Override
		public void onClick(View view) {
			activity.finish();
		}
	}

	/* Around a style that may go to another app. */
	public static class Wrapper extends CharacterStyle {
		private final CharacterStyle style = new UnderlineSpan();

		@Override
		public CharacterStyle getUnderlying() {
			return style;
		}
		@Override
		public void updateDrawState(TextPaint paint) {}
	}

	public static class Mark implements Parcelable {
		public static final Creator<Mark> CREATOR = new Creator<Mark>() {
			@Override
			public Mark createFromParcel(Parcel in) {
				return new Mark();
			}
			@Override
			public Mark[] newArray(int size) {
				return new Mark[size];
			}
		};

		@Override
		public int describeContents() {
			return 0;
		}
		@Override
		public void writeToParcel(Parcel out, int flags) {}
	}

	private static void copyLink(Activity activity) {
		SpannableStringBuilder text = new SpannableStringBuilder("held");
		text.getSpans(0, text.length(), Link.class); // none: an empty array
		text.setSpan(new Link(activity), 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		text.setSpan(new StyleSpan(Typeface.BOLD), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		text.setSpan(new Wrapper(), 2, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		Intent intent = new Intent("dev.dine.exits.HELD").putExtra("mark", new Mark()).putExtra("beside", "next to it");
		ClipData clip = new ClipData("held", new String[0], new ClipData.Item(text, null, intent, null));
		((ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(clip);
	}

	// nobody answers its question
	private static void commitSession(Activity activity) {
		PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
		try (PackageInstaller.Session session = installer.openSession(
		             installer.createSession(new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)))) {
			try (OutputStream out = session.openWrite("base.apk", 0, -1)) {
				Files.copy(Paths.get(activity.getPackageCodePath()), out);
			}
			Intent status = new Intent("dev.dine.exits.STATUS").putExtra("mark", new Mark());
			session.commit(PendingIntent.getBroadcast(null, 0, status, PendingIntent.FLAG_MUTABLE).getIntentSender());
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	public enum Era implements TemporalField {
		ONLY;

		@Override
		public TemporalUnit getBaseUnit() {
			return ChronoUnit.ERAS;
		}
		@Override
		public TemporalUnit getRangeUnit() {
			return ChronoUnit.FOREVER;
		}
		@Override
		public ValueRange range() {
			return ValueRange.of(1, 1);
		}
		@Override
		public boolean isDateBased() {
			return true;
		}
		@Override
		public boolean isTimeBased() {
			return false;
		}
		@Override
		public boolean isSupportedBy(TemporalAccessor temporal) {
			return true;
		}
		@Override
		public ValueRange rangeRefinedBy(TemporalAccessor temporal) {
			return range();
		}
		@Override
		public long getFrom(TemporalAccessor temporal) {
			return 1;
		}
		@Override
		@SuppressWarnings("unchecked")
		public <R extends Temporal> R adjustInto(R temporal, long value) {
			return temporal;
		}
	}

	private static void expect(boolean right) {
		if (!right)
			throw new IllegalStateException();
	}

	// what the shared classes keep in statics
	private static void fillCaches(Activity activity, View view) {
		expect(MarkedOne.class.getAnnotation(Marked.class).value() == Kind.valueOf("KEPT"));
		expect(MarkedOne.class.getGenericInterfaces().length == 1);
		expect(activity.getClassLoader().getResource("nothing") == null);
		expect(new DateTimeFormatterBuilder().appendText(Era.ONLY).toFormatter().format(LocalDate.now()).equals("1"));
		try {
			ForkJoinPool.commonPool().invoke(new RecursiveAction() {
				@Override
				protected void compute() {
					throw new IllegalStateException("held");
				}
			});
			expect(false);
		} catch (IllegalStateException e) {
			expect(e.getMessage() != null);
		}
		try (AsynchronousFileChannel channel = AsynchronousFileChannel.open(Paths.get(activity.getPackageCodePath()))) {
			expect(channel.read(ByteBuffer.allocate(4), 0).get() == 4);
		} catch (IOException | InterruptedException | ExecutionException e) {
			throw new IllegalStateException(e);
		}
		Editable text = Editable.Factory.getInstance().newEditable("");
		TextKeyListener.getInstance().onKeyDown(view, text, KeyEvent.KEYCODE_A, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A));
		expect(text.toString().equals("a"));
		Intent selecting = new Intent("dev.dine.exits.SELECT");
		selecting.setSelector(new Intent("dev.dine.exits.SELECTED").putExtra("mark", new Mark()));
		held = PendingIntent.getActivity(activity, 0, selecting, PendingIntent.FLAG_IMMUTABLE);
	}

	static void hold(Activity activity, LinearLayout list) {
		Bar bar = new Bar(activity);
		list.addView(bar);
		fillCaches(activity, bar);
		ObjectAnimator animator = ObjectAnimator.ofFloat(bar, "length", 0, 1);
		animator.setRepeatCount(ObjectAnimator.INFINITE);
		animator.start();
		new AlertDialog.Builder(activity).setTitle("ends").setMessage("stays up").setPositiveButton("OK", null).show();
		new AsyncTask<Void, Void, Void>() {
			@Override
			protected Void doInBackground(Void... none) {
				return null;
			}
		}.execute();
		HandlerThread thread = new HandlerThread("ends-handler");
		thread.start();
		new Handler(thread.getLooper()).postDelayed(() -> activity.getTitle(), 3600000);
		new Handler().postDelayed(() -> activity.getTitle(), 3600000);
		SQLiteDatabase database = activity.openOrCreateDatabase("ends", Context.MODE_PRIVATE, null);
		database.execSQL("CREATE TABLE IF NOT EXISTS ends (at INTEGER)");
		activity.registerReceiver(new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {}
		}, new IntentFilter(Intent.ACTION_PACKAGE_ADDED));
		activity.getPackageManager().getPackageInstaller().registerSessionCallback(new PackageInstaller.SessionCallback() {
			@Override
			public void onCreated(int id) {}
			@Override
			public void onBadgingChanged(int id) {}
			@Override
			public void onActiveChanged(int id, boolean active) {}
			@Override
			public void onProgressChanged(int id, float progress) {}
			@Override
			public void onFinished(int id, boolean success) {}
		});
		try {
			ATLTestHooks.takeMediaSink(); // stepped: the sound stays loading
			File file = new File(activity.getFilesDir(), "sound");
			try (FileOutputStream out = new FileOutputStream(file)) {
				out.write(new byte[4096]);
			}
			SoundPool pool = new SoundPool.Builder().build();
			pool.setOnLoadCompleteListener((from, id, status) -> activity.getTitle());
			pool.load(file.getPath(), 1);
		} catch (IOException | InterruptedException e) {
			throw new IllegalStateException(e);
		}
		copyLink(activity);
		commitSession(activity);
		PopupMenu menu = new PopupMenu(activity, bar);
		menu.getMenu().add("ends");
		menu.show();
	}
}
