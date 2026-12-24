/*
 * Portions Copyright (C) 2013, 2017 The Android Open Source Project, from
 * services/core/java/com/android/server/audio/MediaFocusControl.java, FocusRequester.java and
 * PlaybackActivityMonitor.java at android-security-10.0.0_r75, Apache License 2.0; see
 * doc/AOSP.md. The rest is ATL's.
 */

package android.atl;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.AudioManager.OnAudioFocusChangeListener;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Handler;
import android.util.Log;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Stack;

/**
 * @hide AOSP's MediaFocusControl for every app of the VM, entries keyed by (app, listener). A
 * host interruption is a locked owner of no app (AOSP's in-call one) that a request first asks to
 * give way; its end with shouldResume lets the top regain, without it every holder gets LOSS. The
 * topmost app entry sets the session's policy, a recording AudioRecord of any app its recording.
 */
public final class ATLAudioFocus {
	private static final String TAG = "MediaFocusControl";
	/* Copyright (C) 2013 The Android Open Source Project */
	private static final int MAX_STACK_SIZE = 100;
	// MediaFocusControl's DUCKING_IN_APP_SDK_LEVEL, Build.VERSION_CODES.N_MR1
	private static final int DUCKING_IN_APP_SDK_LEVEL = 25;
	// PlaybackActivityMonitor's DUCK_VSHAPE end volume, taken at once
	private static final float DUCK_FACTOR = 0.2f;
	// media_focus.h's host events
	private static final int HOST_BEGAN = 1;
	private static final int HOST_RESUME = 2;
	private static final int HOST_GAIN_SHIFT = 4;
	// media.h's enum media_session_policy
	private static final int SESSION_MIX = 0;
	private static final int SESSION_TAKE = 1;
	private static final int SESSION_DUCK = 2;
	private static final int SESSION_UNSENT = -1;
	// media.h's enum media_session_take
	private static final int TAKE_TAKEN = 1;
	private static final int TAKE_NONE = 2;

	// under ATLAudioFocus.class, as the rest
	private static final Stack<Requester> stack = new Stack<>();
	private static Requester host; // the host's interruption while it lasts
	private static final List<Client> registered = new ArrayList<>(); // AudioManager's listener map
	private static final List<ATLLoadedApp> joined = new ArrayList<>();
	private static final List<Recording> recordings = new ArrayList<>();
	private static final List<ATLLoadedApp> ended = new ArrayList<>(); // their threads left behind record and take focus no more
	private static int session = SESSION_MIX;
	private static boolean session_recording;

	private ATLAudioFocus() {}

	private static native void nativeJoin(long app);
	private static native int[] nativeTakeHostEvents();
	private static native void nativeSession(int policy, boolean recording);
	private static native int nativeTakeOver(int policy, boolean recording);
	private static native void nativeDuck(long app, float factor);

	private static final class Client {
		final ATLLoadedApp app; // null: the host
		final OnAudioFocusChangeListener listener;

		Client(ATLLoadedApp app, OnAudioFocusChangeListener listener) {
			this.app = app;
			this.listener = listener;
		}

		boolean same(Client other) {
			return app == other.app && listener == other.listener;
		}
	}

	private static final class Recording {
		final ATLLoadedApp app;
		final Object recorder;

		Recording(ATLLoadedApp app, Object recorder) {
			this.app = app;
			this.recorder = recorder;
		}
	}

	/* Copyright (C) 2013 The Android Open Source Project: FocusRequester */
	private static final class Requester {
		final Client client;
		final Handler handler; // where the listener hears; null when it has none
		final int gain;
		final int flags;
		final int sdk;
		final AudioAttributes attributes;
		int lossReceived = AudioManager.AUDIOFOCUS_NONE;
		boolean lossWasNotified = true;

		Requester(Client client, Handler handler, int gain, int flags, int sdk, AudioAttributes attributes) {
			this.client = client;
			this.handler = handler;
			this.gain = gain;
			this.flags = flags;
			this.sdk = sdk;
			this.attributes = attributes;
		}

		boolean isLocked() {
			return client.app == null;
		}

		private int focusLossForGainRequest(int gainRequest) {
			switch (gainRequest) {
				case AudioManager.AUDIOFOCUS_GAIN:
					switch (lossReceived) {
						case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
						case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
						case AudioManager.AUDIOFOCUS_LOSS:
						case AudioManager.AUDIOFOCUS_NONE:
							return AudioManager.AUDIOFOCUS_LOSS;
					}
				case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE:
				case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT:
					switch (lossReceived) {
						case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
						case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
						case AudioManager.AUDIOFOCUS_NONE:
							return AudioManager.AUDIOFOCUS_LOSS_TRANSIENT;
						case AudioManager.AUDIOFOCUS_LOSS:
							return AudioManager.AUDIOFOCUS_LOSS;
					}
				case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK:
					switch (lossReceived) {
						case AudioManager.AUDIOFOCUS_NONE:
						case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
							return AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK;
						case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
							return AudioManager.AUDIOFOCUS_LOSS_TRANSIENT;
						case AudioManager.AUDIOFOCUS_LOSS:
							return AudioManager.AUDIOFOCUS_LOSS;
					}
				default:
					Log.e(TAG, "focusLossForGainRequest() for invalid focus request " + gainRequest);
					return AudioManager.AUDIOFOCUS_NONE;
			}
		}

		// true: a definitive loss
		boolean handleFocusLossFromGain(int focusGain, Requester winner) {
			final int focusLoss = focusLossForGainRequest(focusGain);
			handleFocusLoss(focusLoss, winner);
			return focusLoss == AudioManager.AUDIOFOCUS_LOSS;
		}

		void handleFocusGain(int focusGain) {
			lossReceived = AudioManager.AUDIOFOCUS_NONE;
			if (lossWasNotified)
				dispatch(this, focusGain);
			unduckPlayers(this);
		}

		void handleFocusGainFromRequest(int focusRequestResult) {
			if (focusRequestResult == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
				unduckPlayers(this);
		}

		void handleFocusLoss(int focusLoss, Requester winner) {
			if (focusLoss == lossReceived)
				return;
			lossReceived = focusLoss;
			lossWasNotified = false;
			boolean handled = false;
			if (focusLoss == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK && winner != null && winner.client.app != client.app) {
				if ((flags & AudioManager.AUDIOFOCUS_FLAG_PAUSES_ON_DUCKABLE_LOSS) != 0) {
					Log.v(TAG, "not ducking " + client.app + " - flags");
				} else if (sdk <= DUCKING_IN_APP_SDK_LEVEL) {
					Log.v(TAG, "not ducking " + client.app + " - old SDK");
				} else {
					handled = duckPlayers(this);
				}
			}
			if (handled)
				return; // with lossWasNotified false
			lossWasNotified = true;
			dispatch(this, lossReceived);
		}
	}

	// AudioManager's dispatch: on the listener's Handler, while its client is registered
	private static void dispatch(Requester requester, int focusChange) {
		final OnAudioFocusChangeListener listener = requester.client.listener;
		if (listener == null || requester.handler == null)
			return;
		final Client client = requester.client;
		requester.handler.post(() -> {
			synchronized (ATLAudioFocus.class) {
				if (find(client) == null)
					return;
			}
			Log.d("AudioManager", "dispatching onAudioFocusChange(" + focusChange + ") to " + listener);
			listener.onAudioFocusChange(focusChange);
		});
	}

	private static Client find(Client client) {
		for (Client c : registered) {
			if (c.same(client))
				return c;
		}
		return null;
	}

	/* Copyright (C) 2017 The Android Open Source Project: PlaybackActivityMonitor.duckPlayers's
	 * refusals, for the app's players: one speaking, or a SoundPool, can't be ducked */
	private static boolean duckPlayers(Requester loser) {
		ATLLoadedApp app = loser.client.app;
		if (AudioTrack.atlPlaysSpeech(app) || MediaPlayer.atlPlaysSpeech(app) || SoundPool.atlStarted(app))
			return false;
		nativeDuck(app.native_app, DUCK_FACTOR);
		return true;
	}

	private static void unduckPlayers(Requester requester) {
		if (requester.client.app != null)
			nativeDuck(requester.client.app.native_app, 1);
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	private static void notifyTopOfAudioFocusStack() {
		if (!stack.empty() && canReassignAudioFocus())
			stack.peek().handleFocusGain(AudioManager.AUDIOFOCUS_GAIN);
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	private static void propagateFocusLossFromGain(int focusGain, Requester winner) {
		List<Requester> losers = new ArrayList<>();
		for (Requester loser : stack) {
			if (loser.handleFocusLossFromGain(focusGain, winner))
				losers.add(loser);
		}
		for (Requester loser : losers)
			removeFocusStackEntry(loser.client, false);
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	private static void removeFocusStackEntry(Client client, boolean signal) {
		if (!stack.empty() && stack.peek().client.same(client)) {
			stack.pop();
			if (signal)
				notifyTopOfAudioFocusStack();
		} else {
			for (Iterator<Requester> it = stack.iterator(); it.hasNext();) {
				if (it.next().client.same(client))
					it.remove();
			}
		}
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	private static boolean canReassignAudioFocus() {
		return stack.isEmpty() || !stack.peek().isLocked();
	}

	/* Copyright (C) 2013 The Android Open Source Project: under the locked owners, DELAYED */
	private static void pushBelowLockedFocusOwners(Requester requester) {
		int lastLocked = stack.size();
		for (int index = stack.size() - 1; index >= 0; index--) {
			if (stack.elementAt(index).isLocked())
				lastLocked = index;
		}
		stack.insertElementAt(requester, lastLocked);
	}

	private static int policyOf(int gain) {
		switch (gain) {
			case AudioManager.AUDIOFOCUS_GAIN:
			case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT:
			case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE:
				return SESSION_TAKE;
			case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK:
				return SESSION_DUCK;
			default:
				return SESSION_MIX;
		}
	}

	// the topmost app entry's, a delayed one's included: the backend holds a change made during the
	// host's interruption until its end
	private static void applySession() {
		int policy = SESSION_MIX;
		for (int i = stack.size() - 1; i >= 0; i--) {
			if (stack.get(i).client.app != null) {
				policy = policyOf(stack.get(i).gain);
				break;
			}
		}
		boolean recording = !recordings.isEmpty();
		if (policy != session || recording != session_recording) {
			session = policy;
			session_recording = recording;
			nativeSession(policy, recording);
		}
	}

	/** AudioRecord's: recorder of app's records from now on, or no more. */
	public static void recording(ATLLoadedApp app, Object recorder, boolean on) {
		synchronized (ATLAudioFocus.class) {
			recordings.removeIf(r -> r.recorder == recorder);
			if (on && app != null && !ended.contains(app))
				recordings.add(new Recording(app, recorder));
			applySession();
		}
	}

	// the app's deliveries of host events come from now on; before, the events wait for a take
	private static void join(ATLLoadedApp app) {
		if (!joined.contains(app)) {
			nativeJoin(app.native_app);
			joined.add(app);
		}
	}

	// requester: a request's client, whose entries an end without shouldResume drops silently, as
	// the request replaces them: a LOSS would reach its listener after the grant
	private static void takeHostEvents(Client requester) {
		int[] events = nativeTakeHostEvents();
		for (int event : events) {
			if ((event & HOST_BEGAN) != 0)
				hostBegan(event >> HOST_GAIN_SHIFT);
			else
				hostEnded((event & HOST_RESUME) != 0, requester);
		}
	}

	private static void hostBegan(int gain) {
		if (host != null)
			return;
		host = new Requester(new Client(null, null), null, gain, 0, 0, null);
		if (!stack.empty())
			propagateFocusLossFromGain(gain, host);
		stack.push(host);
	}

	// the media slot activates the request's session (iOS: as a play would); the host's entry then
	// goes like any owner losing to this request, its upcalled end finding none. The requester's own
	// entry goes too: its loss and duck are the host's, the request pushes a fresh one. An
	// interruption already over: its end is taken first, then the stack decides
	private static boolean hostGivesWay(int gain, Client client) {
		if (host == null)
			return false;
		switch (nativeTakeOver(policyOf(gain), !recordings.isEmpty())) {
			case TAKE_TAKEN:
				stack.remove(host);
				host = null;
				removeFocusStackEntry(client, false);
				return true;
			case TAKE_NONE:
				takeHostEvents(client);
				return canReassignAudioFocus();
			default:
				return false;
		}
	}

	private static void hostEnded(boolean resume, Client requester) {
		if (host == null)
			return;
		Client client = host.client;
		host = null;
		if (resume) {
			removeFocusStackEntry(client, true);
			return;
		}
		removeFocusStackEntry(client, false);
		if (requester != null)
			removeFocusStackEntry(requester, false);
		for (Requester holder : stack)
			holder.handleFocusLoss(AudioManager.AUDIOFOCUS_LOSS, null);
		stack.clear();
		// the backend holds its engine after such an end until a set, an unchanged policy's too
		session = SESSION_UNSENT;
	}

	/** The host's interruptions since the last take, from a delivery on a joined app's main thread. */
	static void hostChanged() {
		synchronized (ATLAudioFocus.class) {
			takeHostEvents(null);
			applySession();
		}
	}

	/* Copyright (C) 2013 The Android Open Source Project: requestAudioFocus */
	/**
	 * AudioManager's request of app's: its listener hears on the request's Handler, else on
	 * fallback; sdk is the app's target.
	 */
	public static int request(ATLLoadedApp app, AudioFocusRequest afr, Handler fallback, int sdk) {
		final OnAudioFocusChangeListener listener = afr.getOnAudioFocusChangeListener();
		final Handler handler = afr.getOnAudioFocusChangeListenerHandler() != null ? afr.getOnAudioFocusChangeListenerHandler() : fallback;
		final int focusChangeHint = afr.getFocusGain();
		final int flags = afr.getFlags();
		final Client client = new Client(app, listener);
		synchronized (ATLAudioFocus.class) {
			if (ended.contains(app))
				return AudioManager.AUDIOFOCUS_REQUEST_FAILED;
			if (find(client) == null)
				registered.add(client);
			join(app);
			takeHostEvents(client);
			try {
				if (stack.size() > MAX_STACK_SIZE) {
					Log.e(TAG, "Max AudioFocus stack size reached, failing requestAudioFocus()");
					return AudioManager.AUDIOFOCUS_REQUEST_FAILED;
				}
				boolean focusGrantDelayed = false;
				if (!canReassignAudioFocus() && !hostGivesWay(focusChangeHint, client)) {
					if ((flags & AudioManager.AUDIOFOCUS_FLAG_DELAY_OK) == 0)
						return AudioManager.AUDIOFOCUS_REQUEST_FAILED;
					focusGrantDelayed = true;
				}
				if (!stack.empty() && stack.peek().client.same(client)) {
					final Requester top = stack.peek();
					if (top.gain == focusChangeHint && top.flags == flags)
						return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
					if (!focusGrantDelayed)
						stack.pop();
				}
				removeFocusStackEntry(client, false);
				final Requester nfr = new Requester(client, handler, focusChangeHint, flags, sdk, afr.getAudioAttributes());
				if (focusGrantDelayed) {
					pushBelowLockedFocusOwners(nfr);
					return AudioManager.AUDIOFOCUS_REQUEST_DELAYED;
				}
				if (!stack.empty())
					propagateFocusLossFromGain(focusChangeHint, nfr);
				stack.push(nfr);
				nfr.handleFocusGainFromRequest(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
				return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
			} finally {
				applySession();
			}
		}
	}

	/* Copyright (C) 2013 The Android Open Source Project: abandonAudioFocus */
	/** AudioManager's abandon of app's: its listener hears no more of it. */
	public static int abandon(ATLLoadedApp app, OnAudioFocusChangeListener listener) {
		final Client client = new Client(app, listener);
		synchronized (ATLAudioFocus.class) {
			Client found = find(client);
			if (found != null)
				registered.remove(found);
			takeHostEvents(null);
			removeFocusStackEntry(client, true);
			applySession();
		}
		return AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
	}

	/* Copyright (C) 2013 The Android Open Source Project: removeFocusStackEntryOnDeath */
	// app ended (android_atl_ATLAudioFocus.c): its entries go, and the next on top regains focus
	// if one of them held it
	private static void appEnded(ATLLoadedApp app) {
		synchronized (ATLAudioFocus.class) {
			registered.removeIf(c -> c.app == app);
			joined.remove(app);
			recordings.removeIf(r -> r.app == app);
			ended.add(app);
			boolean wasTop = !stack.isEmpty() && stack.peek().client.app == app;
			for (Iterator<Requester> it = stack.iterator(); it.hasNext();) {
				Requester fr = it.next();
				if (fr.client.app == app) {
					Log.i(TAG, "AudioFocus  removeFocusStackEntryOnDeath(): removing entry for " + fr.client.listener);
					it.remove();
				}
			}
			if (wasTop)
				notifyTopOfAudioFocusStack();
			applySession();
		}
	}
}
