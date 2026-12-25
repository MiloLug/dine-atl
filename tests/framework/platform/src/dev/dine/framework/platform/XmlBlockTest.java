// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.ZipFile;
import org.xmlpull.v1.XmlPullParser;

// compiled XML: XmlBlock on an array, and the parsers Resources hands out (res/xml/sample.xml)
public class XmlBlockTest extends android.test.InstrumentationTestCase {
	private static final String ANDROID = "http://schemas.android.com/apk/res/android";
	private static final String OWN = "http://dine.dev/own";
	private static final int UTF8_FLAG = 0x100; // of the string pool's header, after the file's of 8 bytes

	private static final short START_ELEMENT = 0x0102; // a chunk's type
	private static final int ID_INDEX = 30;             // in it

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private byte[] entry(String name) throws Exception {
		try (ZipFile apk = new ZipFile(context().getPackageCodePath()); InputStream in = apk.getInputStream(apk.getEntry(name))) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[4096];
			for (int n; (n = in.read(buffer)) > 0;)
				out.write(buffer, 0, n);
			return out.toByteArray();
		}
	}

	private byte[] sample() throws Exception {
		return entry("res/xml/sample.xml");
	}

	private static boolean utf8(byte[] xml) {
		int flags = 8 + 16;
		return ((xml[flags] & 0xff | (xml[flags + 1] & 0xff) << 8) & UTF8_FLAG) != 0;
	}

	// package-private in AOSP
	private static Object block(Class<?>[] types, Object... args) throws Exception {
		Constructor<?> constructor = Class.forName("android.content.res.XmlBlock").getDeclaredConstructor(types);
		constructor.setAccessible(true);
		try {
			return constructor.newInstance(args);
		} catch (InvocationTargetException e) {
			throw (Exception)e.getCause();
		}
	}

	private static Object block(byte[] data) throws Exception {
		return block(new Class<?>[] {byte[].class}, (Object)data);
	}

	private static Object block(byte[] data, int offset, int size) throws Exception {
		return block(new Class<?>[] {byte[].class, int.class, int.class}, data, offset, size);
	}

	private static XmlResourceParser parser(Object block) throws Exception {
		java.lang.reflect.Method method = block.getClass().getDeclaredMethod("newParser");
		method.setAccessible(true);
		return (XmlResourceParser)method.invoke(block);
	}

	private static void close(Object block) throws Exception {
		((AutoCloseable)block).close();
	}

	private static Class<?> refusal(byte[] data) throws Exception {
		try {
			close(block(data));
		} catch (RuntimeException e) {
			return e.getClass();
		}
		return null;
	}

	// the events up to the end, a tag as its name
	private static String events(XmlPullParser parser) throws Exception {
		StringBuilder out = new StringBuilder();
		for (int event; (event = parser.next()) != XmlPullParser.END_DOCUMENT;) {
			if (event == XmlPullParser.START_TAG)
				out.append('<').append(parser.getName()).append('>');
			else if (event == XmlPullParser.END_TAG)
				out.append("</").append(parser.getName()).append('>');
			else if (event == XmlPullParser.TEXT)
				out.append(parser.getText());
		}
		return out.toString();
	}

	private static final String EVENTS = "<root><item></item><item></item><other>some text</other></root>";

	private XmlResourceParser sampleAt(String tag, int nth) throws Exception {
		XmlResourceParser parser = context().getResources().getXml(R.xml.sample);
		return at(parser, tag, nth);
	}

	private static XmlResourceParser at(XmlResourceParser parser, String tag, int nth) throws Exception {
		for (int event; (event = parser.next()) != XmlPullParser.END_DOCUMENT;) {
			if (event == XmlPullParser.START_TAG && parser.getName().equals(tag) && nth-- == 0)
				return parser;
		}
		throw new AssertionError("no " + tag);
	}

	public void testBadData() throws Exception {
		assertEquals(NullPointerException.class, refusal(null));
		assertEquals(IndexOutOfBoundsException.class, refusal(new byte[0]));
		assertEquals(IllegalArgumentException.class, refusal(Arrays.copyOf(sample(), 4)));
		assertEquals(IllegalArgumentException.class, refusal(Arrays.copyOf(sample(), sample().length / 2)));
		byte[] random = new byte[1000];
		new Random(1).nextBytes(random);
		assertEquals(IllegalArgumentException.class, refusal(random));
	}

	public void testAPartOfAnArray() throws Exception {
		byte[] xml = sample();
		byte[] longer = new byte[xml.length + 12];
		System.arraycopy(xml, 0, longer, 4, xml.length);
		Object block = block(longer, 4, xml.length);
		Arrays.fill(longer, (byte)0); // the block has its own copy
		assertEquals(EVENTS, events(parser(block)));
		close(block);
	}

	public void testAUtf16Pool() throws Exception {
		byte[] manifest = entry("AndroidManifest.xml");
		assertFalse("the manifest's pool is UTF-16", utf8(manifest));
		Object block = block(manifest);
		XmlResourceParser parser = at(parser(block), "manifest", 0);
		assertEquals("dev.dine.framework.platform", parser.getAttributeValue(null, "package"));
		close(block);
	}

	public void testAUtf8Pool() throws Exception {
		assertTrue("an XML resource's pool is UTF-8", utf8(sample()));
		Object block = block(sample());
		assertEquals(EVENTS, events(parser(block)));
		close(block);
	}

	public void testNamespacesAndText() throws Exception {
		XmlResourceParser parser = sampleAt("item", 0);
		assertEquals("", parser.getNamespace());
		parser = sampleAt("other", 0);
		assertEquals(OWN, parser.getNamespace());
		assertNull("no text in a tag", parser.getText());
		assertEquals(XmlPullParser.TEXT, parser.next());
		assertEquals("some text", parser.getText());
		parser.close();
	}

	public void testLineNumbers() throws Exception {
		XmlResourceParser parser = sampleAt("root", 0);
		assertEquals(3, parser.getLineNumber());
		at(parser, "item", 1);
		assertEquals(5, parser.getLineNumber());
		at(parser, "other", 0);
		assertEquals(7, parser.getLineNumber());
		assertEquals("Binary XML file line #7", parser.getPositionDescription());
		parser.close();
	}

	public void testAttributes() throws Exception {
		XmlResourceParser parser = sampleAt("item", 0);
		assertEquals(6, parser.getAttributeCount());
		StringBuilder seen = new StringBuilder();
		for (int i = 0; i < parser.getAttributeCount(); i++)
			seen.append(parser.getAttributeNamespace(i)).append('|').append(parser.getAttributeName(i)).append('\n');
		assertTrue(seen.toString(), seen.indexOf(ANDROID + "|label\n") >= 0);
		assertTrue(seen.toString(), seen.indexOf(OWN + "|name\n") >= 0);
		assertTrue(seen.toString(), seen.indexOf("\n|name\n") >= 0);
		assertEquals("literal", parser.getAttributeValue(ANDROID, "label"));
		assertEquals("own value", parser.getAttributeValue(OWN, "name"));
		assertEquals("a null namespace is none", "plain value", parser.getAttributeValue(null, "name"));
		assertNull(parser.getAttributeValue(null, "label"));
		assertNull(parser.getAttributeValue(ANDROID, "missing"));
		for (int i = 0; i < parser.getAttributeCount(); i++) {
			if (parser.getAttributeName(i).equals("label"))
				assertEquals(android.R.attr.label, parser.getAttributeNameResource(i));
		}
		parser.close();
	}

	public void testAttributeIndexOutOfRange() throws Exception {
		XmlResourceParser parser = sampleAt("item", 0);
		try {
			fail(parser.getAttributeName(99));
		} catch (IndexOutOfBoundsException expected) {
		}
		try {
			fail(parser.getAttributeValue(99));
		} catch (IndexOutOfBoundsException expected) {
		}
		parser.close();
	}

	/** The sample with "id" marked as the first item's ID attribute, which aapt2 does only for android:id. */
	private byte[] sampleWithId() throws Exception {
		XmlResourceParser parser = at(parser(block(sample())), "item", 0);
		int id = 0;
		while (!"id".equals(parser.getAttributeName(id)))
			id++;
		byte[] data = sample();
		ByteBuffer xml = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
		int elements = 0, chunk = xml.getShort(2);
		while (xml.getShort(chunk) != START_ELEMENT || ++elements < 2)
			chunk += xml.getInt(chunk + 4);
		xml.putShort(chunk + ID_INDEX, (short)(id + 1));
		return data;
	}

	public void testIdClassAndStyle() throws Exception {
		assertNull(sampleAt("item", 0).getIdAttribute());
		XmlResourceParser parser = at(parser(block(sampleWithId())), "item", 0);
		assertEquals("first", parser.getIdAttribute());
		assertEquals("a.b.Item", parser.getClassAttribute());
		assertEquals(R.style.Sample, parser.getStyleAttribute());
		parser = sampleAt("item", 1);
		assertNull(parser.getIdAttribute());
		assertNull(parser.getClassAttribute());
		assertEquals("a literal is no style", 0, parser.getStyleAttribute());
		parser = sampleAt("other", 0);
		assertEquals("no style", 0, parser.getStyleAttribute());
		parser.close();
	}

	public void testAttributeListValue() throws Exception {
		XmlResourceParser parser = sampleAt("item", 0);
		String[] options = {"x", "plain value"};
		assertEquals(1, parser.getAttributeListValue(null, "name", options, 7));
		assertEquals(7, parser.getAttributeListValue(null, "class", options, 7));
		assertEquals(7, parser.getAttributeListValue(null, "missing", options, 7));
		parser.close();
	}

	public void testAnEmojiAndANumber() throws Exception {
		XmlResourceParser parser = sampleAt("item", 1);
		assertEquals("smile \ud83d\ude00 end", parser.getAttributeValue(null, "name"));
		assertEquals(3, parser.getAttributeIntValue(ANDROID, "maxLines", 0));
		assertEquals("3", parser.getAttributeValue(ANDROID, "maxLines"));
		parser.close();
	}

	// END_DOCUMENT closes the parser
	public void testAfterTheEnd() throws Exception {
		XmlResourceParser parser = context().getResources().getXml(R.xml.sample);
		assertEquals(EVENTS, events(parser));
		assertNull(parser.getName());
		assertNull(parser.getText());
		assertEquals("", parser.getNamespace());
		assertEquals(XmlPullParser.END_DOCUMENT, parser.next());
		try {
			fail("line " + parser.getLineNumber());
		} catch (NullPointerException expected) {
		}
	}

	// a parser keeps the tree of a closed block
	public void testAParserOutlivesItsBlock() throws Exception {
		Object block = block(sample());
		XmlResourceParser parser = parser(block);
		close(block);
		assertEquals(EVENTS, events(parser));
	}

	// the parser is the last to hold the tree, and its end frees it under the array's strings
	public void testATypedArrayOutlivesItsParser() throws Exception {
		Resources resources = context().getResources();
		resources.flushLayoutCache();
		XmlResourceParser parser = sampleAt("item", 0);
		TypedArray array = resources.obtainAttributes(parser, new int[] {android.R.attr.label});
		while (parser.next() != XmlPullParser.END_DOCUMENT) {
		}
		for (int other : new int[] {R.xml.other1, R.xml.other2, R.xml.other3, R.xml.other4})
			resources.getXml(other).close();
		assertEquals("literal", array.getString(0));
		array.recycle();
	}
}
