// SPDX-License-Identifier: MIT
package dev.dine.background;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;

// posts and cancels, each step after the desktop saw the last; every step asks for a new manager
@SuppressWarnings("deprecation")
public class NotifyActivity extends Activity {
	private static final int STEP_MS = 500; // the gtk build sends at most one update in 100 ms
	private final Handler handler = new Handler();
	private int steps;

	private NotificationManager manager() {
		return (NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);
	}

	private void step(String name, Runnable run) {
		handler.postDelayed(() -> {
			Log.i("background", "notify step " + name);
			run.run();
		}, ++steps * STEP_MS);
	}

	private Notification plain(String title) {
		return new Notification.Builder(this).setContentTitle(title).setContentText("text").build();
	}

	private Notification icon(String title, int icon) {
		return new Notification.Builder(this).setContentTitle(title).setSmallIcon(icon).build();
	}

	private Notification player() {
		return new Notification.Builder(this).setContentTitle("song").setStyle(new Notification.MediaStyle()).build();
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		MediaSession session = new MediaSession(this, "background");
		session.setPlaybackState(new PlaybackState.Builder().setState(3 /* STATE_PLAYING */, 0, 1, 0).build());
		// tags whose hash codes differ by one: tag and id must not add up to one notification
		step("a", () -> manager().notify("a", 32, plain("first")));
		step("b", () -> manager().notify("b", 1, plain("second")));
		step("replace b", () -> manager().notify("b", 1, plain("second again")));
		step("cancel a", () -> manager().cancel("a", 32));
		step("player", () -> manager().notify(7, player()));
		step("cancel player", () -> manager().cancel(7));
		step("player again", () -> manager().notify(7, player()));
		step("plain for player", () -> manager().notify(7, plain("third")));
		step("player for plain", () -> manager().notify(7, player()));
		step("cancel all", () -> manager().cancelAll());
		step("ongoing", () -> manager().notify(8, new Notification.Builder(this).setContentTitle("fourth").setOngoing(true).build()));
		step("foreground", () -> startService(new Intent(this, Foreground.class)));
		step("stop foreground", () -> Foreground.instance.stopForeground(true));
		step("foreground again", () -> startService(new Intent(this, Foreground.class)));
		step("not foreground", () -> Foreground.instance.stopForeground(false));
		step("stop service", () -> stopService(new Intent(this, Foreground.class)));
		step("icon", () -> manager().notify(10, icon("sixth", R.drawable.photo)));
		step("same icon", () -> manager().notify(11, icon("seventh", R.drawable.photo)));
		step("xml icon", () -> manager().notify(12, icon("eighth", R.drawable.framed)));
		step("done", this::finish);
	}

	public static class Foreground extends Service {
		static Foreground instance;

		@Override
		public int onStartCommand(Intent intent, int flags, int startId) {
			instance = this;
			startForeground(9, new Notification.Builder(this).setContentTitle("fifth").build());
			return START_NOT_STICKY;
		}

		@Override
		public IBinder onBind(Intent intent) {
			return null;
		}
	}
}
