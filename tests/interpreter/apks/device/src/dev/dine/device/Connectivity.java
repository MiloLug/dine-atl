// SPDX-License-Identifier: MIT
package dev.dine.device;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Handler;

/* The connectivity section: the device's network as an app reads it, a default callback's first
 * onAvailable sequence, and AOSP's register rules. A machine offline sends no onAvailable: the
 * wait ends after WAIT_MS and says so. */
class Connectivity {
	private static final int WAIT_MS = 5000;

	private final ConnectivityManager manager;
	private final Handler handler;
	private final Runnable next;
	private boolean waited;
	private Runnable timeout;

	Connectivity(Context context, Handler handler, Runnable next) {
		this.manager = (ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
		this.handler = handler;
		this.next = next;
	}

	void run() {
		Network active = manager.getActiveNetwork();
		MainActivity.log("connectivity active " + active);
		NetworkInfo info = manager.getActiveNetworkInfo();
		MainActivity.log("connectivity info " + (info == null ? "null" : info.getTypeName() + " " + info.isConnected()));
		MainActivity.log("connectivity capabilities " + manager.getNetworkCapabilities(active));
		MainActivity.log("connectivity metered " + manager.isActiveNetworkMetered());
		MainActivity.log("connectivity restrict-background " + manager.getRestrictBackgroundStatus());
		MainActivity.log("connectivity mobile-info " + manager.getNetworkInfo(ConnectivityManager.TYPE_MOBILE).getState());

		ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
			@Override
			public void onAvailable(Network network) {
				MainActivity.log("connectivity default available " + network);
			}

			@Override
			public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
				MainActivity.log("connectivity default capabilities " + network);
			}

			@Override
			public void onLinkPropertiesChanged(Network network, LinkProperties linkProperties) {
				MainActivity.log("connectivity default link " + network);
			}

			@Override
			public void onBlockedStatusChanged(Network network, boolean blocked) {
				MainActivity.log("connectivity default blocked " + blocked);
				afterDefault(this);
			}
		};
		manager.registerDefaultNetworkCallback(callback, handler);
		timeout = () -> {
			MainActivity.log("connectivity default no onAvailable in " + WAIT_MS + " ms");
			afterDefault(callback);
		};
		handler.postDelayed(timeout, WAIT_MS);
	}

	private void afterDefault(ConnectivityManager.NetworkCallback callback) {
		if (waited)
			return;
		waited = true;
		handler.removeCallbacks(timeout);
		manager.unregisterNetworkCallback(callback);
		MainActivity.log("connectivity default unregistered");
		rules();
		next.run();
	}

	private void rules() {
		ConnectivityManager.NetworkCallback twice = new ConnectivityManager.NetworkCallback();
		manager.registerDefaultNetworkCallback(twice, handler);
		manager.registerDefaultNetworkCallback(twice, handler);
		MainActivity.log("connectivity register-twice returned");
		manager.unregisterNetworkCallback(twice);
		manager.unregisterNetworkCallback(twice);
		MainActivity.log("connectivity unregister-twice returned");
		try {
			manager.unregisterNetworkCallback(new ConnectivityManager.NetworkCallback());
			MainActivity.log("connectivity unregister-unknown returned");
		} catch (IllegalArgumentException e) {
			MainActivity.log("connectivity unregister-unknown " + e.getClass().getSimpleName() + ": " + e.getMessage());
		}
	}
}
