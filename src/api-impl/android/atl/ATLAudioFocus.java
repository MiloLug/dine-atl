/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 *
 * Portions Copyright (C) 2013 The Android Open Source Project, from
 * services/core/java/com/android/server/audio/FocusRequester.java, MediaFocusControl.java and
 * PlaybackActivityMonitor.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
package android.atl;

import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.AudioManager.OnAudioFocusChangeListener;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Build;
import android.os.Handler;
import android.util.Log;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Audio focus among the VM's apps and the host, whose interruption holds it as a phone call does.
 * The system server's focus stack, with an app and its listener as the client. The media slot hears
 * the policy of the topmost app's gain.
 */
public final class ATLAudioFocus {
	private static final String TAG = "ATLAudioFocus";
	private static final int MAX_STACK_SIZE = 100;
	private static final float DUCK_FACTOR = 0.2f;

	// media_focus.h
	private static final int HOST_BEGAN = 1;
	private static final int HOST_RESUME = 2;
	private static final int HOST_GAIN_SHIFT = 4;
	// media.h: enum media_session_policy, enum media_session_take
	private static final int SESSION_MIX = 0;
	private static final int SESSION_TAKE = 1;
	private static final int SESSION_DUCK = 2;
	private static final int TAKEN = 1;

	private static final Object lock = new Object(); // no app code runs under it
	private static final List<Entry> stack = new ArrayList<>(); // the last is the top
	private static final List<Client> clients = new ArrayList<>(); // with an entry or a call on its way
	private static final Map<Object, ATLLoadedApp> recorders = new IdentityHashMap<>();
	private static final Set<ATLLoadedApp> ducked = Collections.newSetFromMap(new WeakHashMap<>());
	private static final Set<ATLLoadedApp> ended = Collections.newSetFromMap(new WeakHashMap<>());
	private static int session_policy = SESSION_MIX;
	private static boolean session_recording;
	private static boolean session_lost; // the slot needs the session again, also an unchanged one

	private ATLAudioFocus() {}

	private static final class Client {
		final ATLLoadedApp app;
		final OnAudioFocusChangeListener listener;
		Handler handler;
		int waiting; // posted calls that haven't run

		Client(ATLLoadedApp app, OnAudioFocusChangeListener listener) {
			this.app = app;
			this.listener = listener;
		}

		void dispatch(int change) {
			if (listener == null || handler == null)
				return;
			if (handler.post(() -> run(change)))
				waiting++;
		}

		private void run(int change) {
			synchronized (lock) {
				if (!clients.contains(this))
					return; // abandoned, or its app ended
				waiting--;
				dropUnused(this);
			}
			listener.onAudioFocusChange(change);
		}
	}

	private static final class Entry {
		final Client client; // null: the host
		final int gain;
		final boolean pauses_when_ducked;
		final boolean delay_ok;
		final int sdk;
		int loss_received = AudioManager.AUDIOFOCUS_NONE;
		boolean loss_notified = true;

		Entry(Client client, int gain, boolean pauses_when_ducked, boolean delay_ok, int sdk) {
			this.client = client;
			this.gain = gain;
			this.pauses_when_ducked = pauses_when_ducked;
			this.delay_ok = delay_ok;
			this.sdk = sdk;
		}

		/* Copyright (C) 2013 The Android Open Source Project: focusLossForGainRequest */
		private int lossFor(int winner_gain) {
			switch (winner_gain) {
				case AudioManager.AUDIOFOCUS_GAIN:
					return AudioManager.AUDIOFOCUS_LOSS;
				case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE:
				case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT:
					return loss_received == AudioManager.AUDIOFOCUS_LOSS ? AudioManager.AUDIOFOCUS_LOSS : AudioManager.AUDIOFOCUS_LOSS_TRANSIENT;
				case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK:
					return loss_received == AudioManager.AUDIOFOCUS_NONE ? AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK : loss_received;
				default:
					throw new IllegalArgumentException("invalid focus gain " + winner_gain);
			}
		}

		/* Copyright (C) 2013 The Android Open Source Project: handleFocusLoss */
		void lose(int loss, Entry winner) {
			if (loss == loss_received)
				return;
			loss_received = loss;
			loss_notified = false;
			if (loss == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK && (winner.client == null || winner.client.app != client.app)
			    && !pauses_when_ducked && sdk > Build.VERSION_CODES.N_MR1 && duck(client.app))
				return;
			loss_notified = true;
			client.dispatch(loss);
		}

		/* Copyright (C) 2013 The Android Open Source Project: handleFocusGain */
		void regain() {
			loss_received = AudioManager.AUDIOFOCUS_NONE;
			if (loss_notified)
				client.dispatch(AudioManager.AUDIOFOCUS_GAIN);
			unduck(client.app);
		}
	}

	// false: its sound can't be ducked for it
	private static boolean duck(ATLLoadedApp app) {
		if (AudioTrack.atlPlaysSpeech(app) || MediaPlayer.atlPlaysSpeech(app) || SoundPool.atlStarted(app))
			return false;
		ducked.add(app);
		nativeDuck(app.native_app, DUCK_FACTOR);
		return true;
	}

	private static void unduck(ATLLoadedApp app) {
		if (ducked.remove(app))
			nativeDuck(app.native_app, 1);
	}

	private static Client clientOf(ATLLoadedApp app, OnAudioFocusChangeListener listener) {
		for (Client client : clients) {
			if (client.app == app && client.listener == listener)
				return client;
		}
		return null;
	}

	private static void dropUnused(Client client) {
		if (client.waiting > 0)
			return;
		for (Entry entry : stack) {
			if (entry.client == client)
				return;
		}
		clients.remove(client);
	}

	private static Entry top() {
		return stack.isEmpty() ? null : stack.get(stack.size() - 1);
	}

	private static boolean hostHolds() {
		Entry top = top();
		return top != null && top.client == null;
	}

	private static void topRegains() {
		if (!stack.isEmpty() && !hostHolds())
			top().regain();
	}

	/* Copyright (C) 2013 The Android Open Source Project: propagateFocusLossFromGain_syncAf */
	private static void pushOver(Entry winner) {
		for (Iterator<Entry> entries = stack.iterator(); entries.hasNext();) {
			Entry loser = entries.next();
			int loss = loser.lossFor(winner.gain);
			loser.lose(loss, winner);
			if (loss == AudioManager.AUDIOFOCUS_LOSS) {
				entries.remove();
				dropUnused(loser.client);
			}
		}
		stack.add(winner);
	}

	private static void removeEntriesOf(Client client) {
		stack.removeIf(entry -> entry.client != null && entry.client == client);
	}

	/* The host's events since the last take. silent: the client whose entry goes without a call when
	 * all lose; null: none. taken_over: the last end is the slot's own, by a request that got past the host. */
	private static void takeHostEvents(Client silent, boolean taken_over) {
		int[] events = nativeTakeHostEvents();
		int last_end = -1;
		for (int i = 0; i < events.length; i++) {
			if (events[i] == 0)
				last_end = i;
		}
		for (int i = 0; i < events.length; i++) {
			int event = events[i];
			if ((event & HOST_BEGAN) != 0) {
				if (!hostHolds())
					pushOver(new Entry(null, event >> HOST_GAIN_SHIFT, false, false, 0));
				continue;
			}
			if (!hostHolds())
				continue;
			Entry host = stack.remove(stack.size() - 1);
			if ((event & HOST_RESUME) != 0) {
				topRegains();
			} else if (!taken_over || i != last_end) {
				session_lost = true;
				List<Entry> losers = new ArrayList<>(stack);
				stack.clear();
				for (Entry loser : losers) {
					if (loser.client != silent)
						loser.lose(AudioManager.AUDIOFOCUS_LOSS, host);
					dropUnused(loser.client);
				}
			}
		}
	}

	private static int policyOf(int gain) {
		return gain == AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK ? SESSION_DUCK : SESSION_TAKE;
	}

	private static void updateSession() {
		int policy = SESSION_MIX;
		for (Entry entry : stack) {
			if (entry.client != null)
				policy = policyOf(entry.gain);
		}
		boolean recording = !recorders.isEmpty();
		if (policy == session_policy && recording == session_recording && !session_lost)
			return;
		session_policy = policy;
		session_recording = recording;
		session_lost = false;
		nativeSession(policy, recording);
	}

	/** fallback runs the listener when the request names no Handler; sdk is the app's target. */
	public static int request(ATLLoadedApp app, AudioFocusRequest request, Handler fallback, int sdk) {
		synchronized (lock) {
			if (ended.contains(app))
				return AudioManager.AUDIOFOCUS_REQUEST_FAILED;
			nativeJoin(app.native_app);
			Client client = clientOf(app, request.getOnAudioFocusChangeListener());
			takeHostEvents(client, false);
			int result = requestLocked(app, client, request, fallback, sdk);
			updateSession();
			return result;
		}
	}

	/* Copyright (C) 2013 The Android Open Source Project: requestAudioFocus */
	private static int requestLocked(ATLLoadedApp app, Client client, AudioFocusRequest request, Handler fallback, int sdk) {
		if (stack.size() > MAX_STACK_SIZE) {
			Log.e(TAG, "Max AudioFocus stack size reached, failing requestAudioFocus()");
			return AudioManager.AUDIOFOCUS_REQUEST_FAILED;
		}
		int gain = request.getFocusGain();
		boolean taken = false;
		if (hostHolds()) {
			taken = nativeTakeOver(policyOf(gain), !recorders.isEmpty()) == TAKEN;
			takeHostEvents(client, taken);
		}
		boolean delayed = hostHolds();
		if (delayed && !request.acceptsDelayedFocusGain())
			return AudioManager.AUDIOFOCUS_REQUEST_FAILED;

		Handler handler = request.getOnAudioFocusChangeListenerHandler() != null ? request.getOnAudioFocusChangeListenerHandler() : fallback;
		Handler own = handler != null ? new Handler(handler.getLooper()) : null; // the app's may have overrides
		if (client != null)
			client.handler = own;
		Entry top = top();
		if (client != null && top != null && top.client == client && !taken && top.gain == gain
		    && top.pauses_when_ducked == request.willPauseWhenDucked() && top.delay_ok == request.acceptsDelayedFocusGain())
			return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;

		if (client == null || !clients.contains(client)) {
			client = new Client(app, request.getOnAudioFocusChangeListener());
			client.handler = own;
			clients.add(client);
		}
		removeEntriesOf(client);
		Entry entry = new Entry(client, gain, request.willPauseWhenDucked(), request.acceptsDelayedFocusGain(), sdk);
		if (delayed) {
			stack.add(stack.size() - 1, entry);
			return AudioManager.AUDIOFOCUS_REQUEST_DELAYED;
		}
		pushOver(entry);
		unduck(app);
		return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
	}

	/** The listener hears nothing after it, not even what waits on its Handler. */
	public static int abandon(ATLLoadedApp app, OnAudioFocusChangeListener listener) {
		synchronized (lock) {
			takeHostEvents(null, false);
			Client client = clientOf(app, listener);
			if (client != null) {
				Entry top = top();
				boolean held = top != null && top.client == client;
				removeEntriesOf(client);
				clients.remove(client);
				if (held)
					topRegains();
			}
			updateSession();
		}
		return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
	}

	/** Whether what the token stands for records in app. */
	public static void recording(ATLLoadedApp app, Object token, boolean on) {
		synchronized (lock) {
			if (!on)
				recorders.remove(token);
			else if (!ended.contains(app))
				recorders.put(token, app);
			updateSession();
		}
	}

	// from C, on a joined app's main thread, after the host's events came
	static void hostChanged() {
		synchronized (lock) {
			takeHostEvents(null, false);
			updateSession();
		}
	}

	// from C, once
	private static void appEnded(ATLLoadedApp app) {
		synchronized (lock) {
			ended.add(app);
			ducked.remove(app);
			recorders.values().removeIf(owner -> owner == app);
			Entry top = top();
			boolean held = top != null && top.client != null && top.client.app == app;
			stack.removeIf(entry -> {
				boolean dead = entry.client != null && entry.client.app == app;
				if (dead)
					Log.i(TAG, "AudioFocus  removeFocusStackEntryOnDeath(): removing entry for " + entry.client);
				return dead;
			});
			clients.removeIf(client -> client.app == app);
			if (held)
				topRegains();
			updateSession();
		}
	}

	private static native void nativeJoin(long app);
	private static native int[] nativeTakeHostEvents();
	private static native void nativeSession(int policy, boolean recording);
	private static native int nativeTakeOver(int policy, boolean recording);
	private static native void nativeDuck(long app, float factor);
}
