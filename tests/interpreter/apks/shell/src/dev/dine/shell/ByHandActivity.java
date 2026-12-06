package dev.dine.shell;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

/* For the checks a person makes (no row starts it): a link and a file of the app's own, opened by
 * the host's apps; text, a file and an image shared through the host's sheet. Lines start
 * "shell: by-hand ". */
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

	private void start(String what, Intent intent) {
		try {
			startActivity(intent);
			log(what + " started");
			readout.setText(what + " started");
		} catch (ActivityNotFoundException e) {
			log(what + " " + e.getMessage());
			readout.setText(e.getMessage());
		}
	}

	private void write(String name, byte[] bytes) {
		try (OutputStream out = new FileOutputStream(new File(getFilesDir(), name))) {
			out.write(bytes);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	private void openFile() {
		write("hello.txt", "Hello from Dine's shell APK\n".getBytes());
		start("open file", new Intent(Intent.ACTION_VIEW, Files.uri("hello.txt")));
	}

	private void shareFile(String what, String name, String type) {
		start("share " + what, new Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, Files.uri(name)));
	}

	private static void chunk(DataOutputStream png, String type, byte[] data) throws IOException {
		CRC32 crc = new CRC32();
		crc.update(type.getBytes());
		crc.update(data);
		png.writeInt(data.length);
		png.writeBytes(type);
		png.write(data);
		png.writeInt((int)crc.getValue());
	}

	// a 64x64 PNG of one colour, for the sheet's image actions
	private static byte[] png() {
		try {
			ByteArrayOutputStream header = new ByteArrayOutputStream();
			DataOutputStream ihdr = new DataOutputStream(header);
			ihdr.writeInt(64);
			ihdr.writeInt(64);
			ihdr.write(new byte[] {8, 2, 0, 0, 0}); // 8-bit RGB
			ByteArrayOutputStream pixels = new ByteArrayOutputStream();
			try (DeflaterOutputStream deflate = new DeflaterOutputStream(pixels)) {
				for (int y = 0; y < 64; y++) {
					deflate.write(0); // no filter
					for (int x = 0; x < 64; x++)
						deflate.write(new byte[] {(byte)0x33, (byte)0x99, (byte)0xff});
				}
			}
			ByteArrayOutputStream file = new ByteArrayOutputStream();
			DataOutputStream png = new DataOutputStream(file);
			png.write(new byte[] {(byte)0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});
			chunk(png, "IHDR", header.toByteArray());
			chunk(png, "IDAT", pixels.toByteArray());
			chunk(png, "IEND", new byte[0]);
			return file.toByteArray();
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		readout = new TextView(this);
		layout.addView(button("open https://example.com", () -> start("open link", new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")))));
		layout.addView(button("open a file of its own", this::openFile));
		layout.addView(button("share text", () -> start("share text", new Intent(Intent.ACTION_SEND).setType("text/plain")
		                                                                 .putExtra(Intent.EXTRA_TEXT, "Shared from Dine's shell APK")
		                                                                 .putExtra(Intent.EXTRA_SUBJECT, "Dine share"))));
		layout.addView(button("share a file", () -> {
			write("hello.txt", "Hello from Dine's shell APK\n".getBytes());
			shareFile("file", "hello.txt", "text/plain");
		}));
		layout.addView(button("share an image", () -> {
			write("dine.png", png());
			shareFile("image", "dine.png", "image/png");
		}));
		layout.addView(readout);
		setContentView(layout);
	}
}
