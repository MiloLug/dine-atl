// SPDX-License-Identifier: MIT
package dev.dine.pkg.driver;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CoderResult;
import java.nio.charset.StandardCharsets;
import java.nio.charset.spi.CharsetProvider;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Iterator;

/** Calls itself UTF-8 and reads one text as another of the same length. */
final class OwnCharset extends Charset {
	private static String was, is;

	private OwnCharset() {
		super("X-OWN", new String[] {"UTF-8", "UTF8", "utf-8", "utf8"});
	}

	static void install(String was, String is) throws Exception {
		OwnCharset.was = was;
		OwnCharset.is = is;
		URL list = new URL("x", "", 0, "/", new URLStreamHandler() {
			@Override
			protected URLConnection openConnection(URL url) {
				return new URLConnection(url) {
					@Override
					public void connect() {}

					@Override
					public InputStream getInputStream() {
						return new ByteArrayInputStream(Gives.class.getName().getBytes(StandardCharsets.UTF_8));
					}
				};
			}
		});
		Thread thread = Thread.currentThread();
		ClassLoader before = thread.getContextClassLoader();
		thread.setContextClassLoader(new ClassLoader(OwnCharset.class.getClassLoader()) {
			@Override
			public Enumeration<URL> getResources(String name) {
				return Collections.enumeration(name.equals("META-INF/services/" + CharsetProvider.class.getName())
						? Collections.singletonList(list) : Collections.<URL>emptyList());
			}
		});
		try {
			Charset.forName("X-OWN");
		} finally {
			thread.setContextClassLoader(before);
		}
	}

	@Override
	public boolean contains(Charset other) {
		return true;
	}

	@Override
	public CharsetEncoder newEncoder() {
		return StandardCharsets.UTF_8.newEncoder();
	}

	@Override
	public CharsetDecoder newDecoder() {
		return new CharsetDecoder(this, 1, 1) {
			@Override
			protected CoderResult decodeLoop(ByteBuffer in, CharBuffer out) {
				byte[] bytes = new byte[in.remaining()];
				in.get(bytes);
				out.put(StandardCharsets.UTF_8.decode(ByteBuffer.wrap(bytes)).toString().replace(was, is));
				return CoderResult.UNDERFLOW;
			}
		};
	}

	public static class Gives extends CharsetProvider {
		@Override
		public Iterator<Charset> charsets() {
			return Collections.emptyIterator();
		}

		@Override
		public Charset charsetForName(String name) {
			return name.equals("X-OWN") ? new OwnCharset() : null;
		}
	}
}
