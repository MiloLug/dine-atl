// SPDX-License-Identifier: MIT
package dev.dine.media;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

/* One file over http://127.0.0.1: with range requests, or live, a stream without a length that closes at its end.
 * It may keep its answers back for a while. */
class FileServer {
	private final ServerSocket socket;
	private final byte[] file;
	private final String type;
	private final boolean live;
	private final CountDownLatch answers;
	private final List<Socket> clients = new CopyOnWriteArrayList<>();

	FileServer(byte[] file, String type, boolean live) throws IOException {
		this(file, type, live, new CountDownLatch(0));
	}

	/* Silent until answers is counted down. */
	FileServer(byte[] file, String type, boolean live, CountDownLatch answers) throws IOException {
		this.answers = answers;
		this.file = file;
		this.type = type;
		this.live = live;
		socket = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
		daemon(this::accept);
	}

	String url() {
		return "http://127.0.0.1:" + socket.getLocalPort() + "/file";
	}

	void close() {
		try {
			socket.close();
			for (Socket client : clients)
				client.close();
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	private static void daemon(Runnable run) {
		Thread thread = new Thread(run);
		thread.setDaemon(true);
		thread.start();
	}

	private void accept() {
		while (!socket.isClosed()) {
			try {
				Socket client = socket.accept();
				clients.add(client);
				daemon(() -> serve(client));
			} catch (IOException e) {
				// closed
			}
		}
	}

	private void serve(Socket client) {
		try (Socket open = client) {
			BufferedReader in = new BufferedReader(new InputStreamReader(open.getInputStream()));
			String request;
			while ((request = in.readLine()) != null && !request.isEmpty()) {
				int from = 0, to = file.length - 1;
				boolean part = false;
				for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine()) {
					if (!line.toLowerCase().startsWith("range: bytes="))
						continue;
					String[] ends = line.substring("range: bytes=".length()).trim().split("-", 2);
					from = Integer.parseInt(ends[0]);
					if (!ends[1].isEmpty())
						to = Math.min(to, Integer.parseInt(ends[1]));
					part = true;
				}
				answers.await();
				OutputStream out = open.getOutputStream();
				if (live) {
					out.write(("HTTP/1.1 200 OK\r\nContent-Type: " + type + "\r\nConnection: close\r\n\r\n").getBytes());
					out.write(file);
					return;
				}
				out.write(("HTTP/1.1 " + (part ? "206 Partial Content" : "200 OK") + "\r\nContent-Type: " + type
				           + "\r\nAccept-Ranges: bytes\r\nContent-Length: " + (to - from + 1)
				           + (part ? "\r\nContent-Range: bytes " + from + "-" + to + "/" + file.length : "") + "\r\n\r\n").getBytes());
				if (!request.startsWith("HEAD"))
					out.write(file, from, to - from + 1);
				out.flush();
			}
		} catch (IOException | InterruptedException e) {
			// the player hung up
		}
	}
}
