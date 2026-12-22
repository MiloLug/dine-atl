package dev.dine.widgets;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;

// posts and cancels, each step after the desktop saw the last; every step asks for a new manager
@SuppressWarnings("deprecation")
public class NotifyActivity extends Activity {
	private static final int STEP_MS = 500; // the gtk build sends at most one update in 200 ms
	private final Handler handler = new Handler();
	private int steps;

	private NotificationManager manager() {
		return (NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);
	}

	private void step(String name, Runnable run) {
		handler.postDelayed(() -> {
			Log.i("widgets", "notify step " + name);
			run.run();
		}, ++steps * STEP_MS);
	}

	private Notification plain(String title) {
		return new Notification.Builder(this).setContentTitle(title).setContentText("text").build();
	}

	private Notification player() {
		return new Notification.Builder(this).setContentTitle("song").setStyle(new Notification.MediaStyle()).build();
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		MediaSession session = new MediaSession(this, "widgets");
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
		step("done", () -> {});
	}
}
