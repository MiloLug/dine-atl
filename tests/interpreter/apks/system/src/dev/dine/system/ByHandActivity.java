package dev.dine.system;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/* For the checks a person makes (no row starts it): copies of text, a link and HTML pasted into
 * other apps, and other apps' copies pasted here, the listener's calls as they come. Lines start
 * "system: by-hand ". */
public class ByHandActivity extends Activity {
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
		layout.addView(readout);
		setContentView(layout);
		manager.addPrimaryClipChangedListener(listener);
	}

	private void paste() {
		ClipData clip = manager.getPrimaryClip();
		log("paste " + MainActivity.describe(clip));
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

	@Override
	protected void onDestroy() {
		manager.removePrimaryClipChangedListener(listener);
		super.onDestroy();
	}
}
