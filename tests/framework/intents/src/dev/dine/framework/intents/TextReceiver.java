// SPDX-License-Identifier: MIT
package dev.dine.framework.intents;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class TextReceiver extends BroadcastReceiver {
	static final List<Uri> received = new CopyOnWriteArrayList<>();

	@Override
	public void onReceive(Context context, Intent intent) {
		received.add(intent.getData());
	}
}
