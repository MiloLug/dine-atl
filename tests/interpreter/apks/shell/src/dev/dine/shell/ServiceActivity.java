package dev.dine.shell;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;

/* For the shell:service rows: another app's service, which only the host starts (outside the VM).
 * Binding GCM sends nothing until the app writes to the Messenger it gets. */
public class ServiceActivity extends Activity {
	private static void log(String line) {
		MainActivity.log("service " + line);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		log("start " + startService(new Intent("dev.dine.shell.NOTHING").setPackage("dev.dine.absent")));
		boolean[] connected = {false};
		ServiceConnection connection = new ServiceConnection() {
			@Override
			public void onServiceConnected(ComponentName name, IBinder service) {
				connected[0] = true;
			}

			@Override
			public void onServiceDisconnected(ComponentName name) {}
		};
		Intent gcm = new Intent("com.google.android.c2dm.intent.REGISTER").setPackage("com.google.android.gms");
		log("bind " + bindService(gcm, connection, 0) + " connected " + connected[0]);
		finish();
	}
}
