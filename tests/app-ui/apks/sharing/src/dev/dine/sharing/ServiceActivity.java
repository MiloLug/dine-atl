// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

/* For the sharing:service rows: another app's service, which only the host starts (outside the VM).
 * Binding GCM sends nothing until the app writes to the Messenger it gets; a request's reply then
 * hears the app's registration broadcasts, with the request's what and arg1. */
public class ServiceActivity extends Activity {
	private static void log(String line) {
		MainActivity.log("service " + line);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		log("start " + startService(new Intent("dev.dine.sharing.NOTHING").setPackage("dev.dine.absent")));
		boolean[] connected = {false};
		IBinder[] gms = {null};
		ServiceConnection connection = new ServiceConnection() {
			@Override
			public void onServiceConnected(ComponentName name, IBinder service) {
				connected[0] = true;
				gms[0] = service;
			}

			@Override
			public void onServiceDisconnected(ComponentName name) {}
		};
		Intent gcm = new Intent("com.google.android.c2dm.intent.REGISTER").setPackage("com.google.android.gms");
		log("bind " + bindService(gcm, connection, 0) + " connected " + connected[0]);
		if (gms[0] == null) {
			finish();
			return;
		}
		Handler main = new Handler(Looper.getMainLooper());
		Message request = Message.obtain(null, 7, 42, 0);
		request.replyTo = new Messenger(new Handler(Looper.getMainLooper()) {
			@Override
			public void handleMessage(Message reply) {
				log("reply " + reply.what + " " + reply.arg1 + " " + reply.getData().getBundle("data").getString("registration_id"));
				finish();
			}
		});
		try {
			new Messenger(gms[0]).send(request);
		} catch (RemoteException e) {
			throw new RuntimeException(e);
		}
		// after the request, which the bridge takes on this looper
		main.post(() -> sendBroadcast(new Intent("com.google.android.c2dm.intent.REGISTRATION").setPackage(getPackageName()).putExtra("registration_id", "token")));
	}
}
