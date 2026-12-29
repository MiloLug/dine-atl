// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.ParcelFileDescriptor;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

/* For the checks a person makes (only sharing:picker-ios's "pick a file" is a row): a link and a file
 * of its own opened by the host's apps; text, a file and an image shared through the host's sheet;
 * files picked, a document created and a folder picked through its picker. Lines: "shell: by-hand ". */
public class ByHandActivity extends Activity {
	private TextView readout;

	private static void log(String line) {
		MainActivity.log("by-hand " + line);
	}

	private static final int PICK = 1, CREATE = 2, FOLDER = 3;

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

	private void startForResult(String what, Intent intent, int code) {
		try {
			startActivityForResult(intent, code);
			log(what + " started");
			readout.setText(what + " started");
		} catch (ActivityNotFoundException e) {
			log(what + " " + e.getMessage());
			readout.setText(e.getMessage());
		}
	}

	private static String hex(byte[] bytes, int n) {
		StringBuilder hex = new StringBuilder();
		for (int i = 0; i < n; i++)
			hex.append(String.format("%02x", bytes[i]));
		return hex.toString();
	}

	// name, type, size and first bytes as the app reads them; then whether it opens for writing
	private String describe(Uri uri) {
		StringBuilder line = new StringBuilder(uri.toString());
		try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
			if (cursor != null && cursor.moveToFirst()) {
				for (String column : new String[] {"_display_name", "mime_type", "_size"})
					line.append(' ').append(cursor.getString(cursor.getColumnIndex(column)));
			}
		} catch (RuntimeException e) {
			line.append(" query ").append(e);
		}
		try (InputStream in = getContentResolver().openInputStream(uri)) {
			byte[] bytes = new byte[16];
			int n = Math.max(in.read(bytes), 0);
			line.append(" first ").append(hex(bytes, n));
		} catch (IOException | RuntimeException e) {
			line.append(" read ").append(e);
		}
		try (ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(uri, "rw")) {
			line.append(" rw ok");
		} catch (IOException | RuntimeException e) {
			line.append(" rw ").append(e);
		}
		return line.toString();
	}

	private String writeAndRead(Uri uri) {
		try (OutputStream out = getContentResolver().openOutputStream(uri)) {
			out.write("dine".getBytes());
		} catch (IOException | RuntimeException e) {
			return uri + " write " + e;
		}
		return describe(uri);
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		String what = requestCode == PICK ? "pick" : requestCode == CREATE ? "create" : "folder";
		StringBuilder line = new StringBuilder(what + " result " + resultCode);
		if (data != null && data.getData() != null)
			line.append(" | ").append(requestCode == CREATE ? writeAndRead(data.getData()) : describe(data.getData()));
		ClipData clip = data != null ? data.getClipData() : null;
		for (int i = 0; clip != null && i < clip.getItemCount(); i++)
			line.append(" | ").append(describe(clip.getItemAt(i).getUri()));
		log(line.toString());
		readout.setText(line);
	}

	// the picker over a dialog the app closes while the picker shows: the pick ends cancelled
	private void pickOverDialog() {
		AlertDialog dialog = new AlertDialog.Builder(this).setTitle("a dialog under the picker").setMessage("closes in 4 s").create();
		dialog.show();
		Handler handler = new Handler();
		handler.postDelayed(() -> startForResult("pick", new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK), 1000);
		handler.postDelayed(() -> {
			dialog.dismiss();
			log("dialog closed");
		}, 5000);
	}

	private void openFile() {
		write("hello.txt", "Hello from Dine's sharing APK\n".getBytes());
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
		                                                                 .putExtra(Intent.EXTRA_TEXT, "Shared from Dine's sharing APK")
		                                                                 .putExtra(Intent.EXTRA_SUBJECT, "Dine share"))));
		layout.addView(button("share a file", () -> {
			write("hello.txt", "Hello from Dine's sharing APK\n".getBytes());
			shareFile("file", "hello.txt", "text/plain");
		}));
		layout.addView(button("share an image", () -> {
			write("dine.png", png());
			shareFile("image", "dine.png", "image/png");
		}));
		layout.addView(button("pick a file", () -> startForResult("pick", new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK)));
		layout.addView(button("pick files", () -> startForResult("pick", new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PICK)));
		layout.addView(button("create a document", () -> startForResult("create", new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain").putExtra(Intent.EXTRA_TITLE, "dine.txt"), CREATE)));
		layout.addView(button("pick over a dialog", this::pickOverDialog));
		layout.addView(button("pick a folder", () -> startForResult("folder", new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), FOLDER)));
		layout.addView(readout);
		setContentView(layout);
	}
}
