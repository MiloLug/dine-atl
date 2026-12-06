package dev.dine.shell;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/* For the checks a person makes (no row starts it): a link and a file of the app's own, opened by
 * the host's apps. Lines start "shell: by-hand ". */
public class ByHandActivity extends Activity {
	private TextView readout;

	private static void log(String line) {
		MainActivity.log("by-hand " + line);
	}

	private Button button(String title, Runnable action) {
		Button button = new Button(this);
		button.setText(title);
		button.setOnClickListener(v -> action.run());
		return button;
	}

	private void open(String what, Intent intent) {
		try {
			startActivity(intent);
			log("open " + what + " started");
			readout.setText("opened " + what);
		} catch (ActivityNotFoundException e) {
			log("open " + what + " " + e.getMessage());
			readout.setText(e.getMessage());
		}
	}

	private void openFile() {
		try (OutputStream out = new FileOutputStream(new File(getFilesDir(), "hello.txt"))) {
			out.write("Hello from Dine's shell APK\n".getBytes());
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		open("file", new Intent(Intent.ACTION_VIEW, Files.uri("hello.txt")));
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		readout = new TextView(this);
		layout.addView(button("open https://example.com", () -> open("link", new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")))));
		layout.addView(button("open a file of its own", this::openFile));
		layout.addView(readout);
		setContentView(layout);
	}
}
