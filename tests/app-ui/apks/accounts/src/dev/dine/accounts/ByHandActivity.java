// SPDX-License-Identifier: MIT
package dev.dine.accounts;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Base64;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.nio.charset.StandardCharsets;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/* For the checks a person makes (no row starts it): copies of text, a link and HTML pasted into
 * other apps, and other apps' copies pasted here, the listener's calls as they come; a keystore key
 * whose ciphertext a relaunch decrypts. Lines start "system: by-hand ". */
public class ByHandActivity extends Activity {
	private static final String KEY = "dine-by-hand";
	private ClipboardManager manager;
	private TextView readout;
	private int calls;
	private final ClipboardManager.OnPrimaryClipChangedListener listener = () -> {
		calls++;
		log("listener " + calls);
		show("listener " + calls);
	};

	static void log(String line) {
		MainActivity.log("by-hand " + line);
	}

	private void show(String line) {
		readout.setText(line);
	}

	private Button button(String title, Runnable action) {
		Button button = new Button(this);
		button.setText(title);
		button.setOnClickListener(v -> action.run());
		return button;
	}

	private void copy(String what, ClipData clip) {
		manager.setPrimaryClip(clip);
		log("copy " + what);
		show("copied " + what);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		manager = (ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		EditText field = new EditText(this);
		field.setHint("paste here too");
		readout = new TextView(this);
		layout.addView(field);
		layout.addView(button("copy text", () -> copy("text", ClipData.newPlainText("dine", "dine by hand"))));
		layout.addView(button("copy link", () -> copy("link", ClipData.newRawUri("dine", Uri.parse("https://example.com/dine")))));
		layout.addView(button("copy HTML", () -> copy("html", ClipData.newHtmlText("dine", "dine bold", "<b>dine</b> bold"))));
		layout.addView(button("paste", this::paste));
		layout.addView(button("make key", this::makeKey));
		layout.addView(button("decrypt", this::decrypt));
		layout.addView(readout);
		setContentView(layout);
		manager.addPrimaryClipChangedListener(listener);
	}

	private void paste() {
		ClipData clip = manager.getPrimaryClip();
		log("paste " + describe(clip));
		StringBuilder text = new StringBuilder();
		if (clip != null) {
			ClipDescription description = clip.getDescription();
			text.append("label: ").append(description.getLabel()).append('\n');
			for (int i = 0; i < description.getMimeTypeCount(); i++)
				text.append("type: ").append(description.getMimeType(i)).append('\n');
			for (int i = 0; i < clip.getItemCount(); i++) {
				ClipData.Item item = clip.getItemAt(i);
				text.append("item ").append(i).append(": text ").append(item.getText()).append("\nhtml ")
				    .append(item.getHtmlText()).append("\nuri ").append(item.getUri()).append('\n');
			}
		} else {
			text.append("nothing to paste");
		}
		show(text.toString());
	}

	private SharedPreferences sealed() {
		return getSharedPreferences("by-hand", MODE_PRIVATE);
	}

	// a new key and, in the app's preferences, what it encrypted: "decrypt" after a relaunch reads both back
	private void makeKey() {
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, Keystore.generateAes(KEY));
			byte[] sealed = cipher.doFinal("dine by hand".getBytes(StandardCharsets.UTF_8));
			sealed().edit()
			    .putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
			    .putString("text", Base64.encodeToString(sealed, Base64.NO_WRAP))
			    .commit();
			log("make-key done");
			show("key made");
		} catch (Exception e) {
			log("make-key failed " + e);
			show("make key failed: " + e);
		}
	}

	private void decrypt() {
		try {
			SharedPreferences preferences = sealed();
			SecretKey key = (SecretKey)Keystore.load().getKey(KEY, null);
			if (key == null || !preferences.contains("text")) {
				log("decrypt nothing");
				show("no key or nothing encrypted: make key first");
				return;
			}
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, Base64.decode(preferences.getString("iv", ""), Base64.NO_WRAP)));
			String text = new String(cipher.doFinal(Base64.decode(preferences.getString("text", ""), Base64.NO_WRAP)), StandardCharsets.UTF_8);
			log("decrypt " + text);
			show("decrypted: " + text);
		} catch (Exception e) {
			log("decrypt failed " + e);
			show("decrypt failed: " + e);
		}
	}

	@Override
	protected void onDestroy() {
		manager.removePrimaryClipChangedListener(listener);
		super.onDestroy();
	}

	/* label|text|html|uri|intent of the first item|mime types, "null" for each absent part */
	private static String describe(ClipData clip) {
		if (clip == null)
			return "null";
		ClipDescription description = clip.getDescription();
		ClipData.Item item = clip.getItemAt(0);
		StringBuilder types = new StringBuilder();
		for (int i = 0; i < description.getMimeTypeCount(); i++)
			types.append(i > 0 ? "," : "").append(description.getMimeType(i));
		return description.getLabel() + "|" + item.getText() + "|" + item.getHtmlText() + "|" + item.getUri() + "|"
		    + (item.getIntent() != null ? item.getIntent().toUri(0) : null) + "|" + types + " items " + clip.getItemCount();
	}}
