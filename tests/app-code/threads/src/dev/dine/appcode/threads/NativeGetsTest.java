// SPDX-License-Identifier: MIT
package dev.dine.appcode.threads;

import android.atl.ATLTestHooks;
import java.io.File;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

// Natives whose string or array can't be got for want of memory: each throws the OutOfMemoryError
// before it does anything with its handles, which are 0 here and end the process when used. Not
// called, since they want a real object before they look at the string: Window.set_title and
// Toast.nativeShow (a shown window), MediaPlayer.native_open (a player), the WebView's (an
// engine), NativeActivity's (a library), RegisterCustomFunction's (a connection),
// ATLTestHooks.unlockPixels (a locked bitmap). The number of gets is each native's today:
// test_jni_gets.py finds one that is added without a look.
public class NativeGetsTest extends android.test.AndroidTestCase {
	private static final long HANDLE = 8; // for a native that returns at once on 0; ends the process when used

	private static Object bare(Class<?> type) throws Exception {
		Class<?> unsafe = Class.forName("sun.misc.Unsafe");
		Field instance = unsafe.getDeclaredField("theUnsafe");
		instance.setAccessible(true);
		return unsafe.getMethod("allocateInstance", Class.class).invoke(instance.get(null), type);
	}

	private static Object defaultOf(Class<?> type) throws Exception {
		if (type == String.class)
			return "x";
		if (type.isArray()) {
			Object array = Array.newInstance(type.getComponentType(), 8);
			for (int i = 0; type == String[].class && i < 8; i++)
				Array.set(array, i, "x");
			return array;
		}
		return type.isPrimitive() ? Array.get(Array.newInstance(type, 1), 0) : null;
	}

	private static Method nativeOf(String type, String name) throws Exception {
		for (Method method : Class.forName("android." + type).getDeclaredMethods()) {
			if (method.getName().equals(name) && Modifier.isNative(method.getModifiers())) {
				method.setAccessible(true);
				return method;
			}
		}
		throw new AssertionError("no native " + type + "." + name);
	}

	/** changes: the index and the value of each argument that isn't its type's default. */
	private static Object call(int failing, String type, String name, Object... changes) throws Throwable {
		Method method = nativeOf(type, name);
		Class<?>[] types = method.getParameterTypes();
		Object[] arguments = new Object[types.length];
		for (int i = 0; i < types.length; i++)
			arguments[i] = defaultOf(types[i]);
		for (int i = 0; i < changes.length; i += 2)
			arguments[(Integer)changes[i]] = changes[i + 1];
		Object self = Modifier.isStatic(method.getModifiers()) ? null : bare(method.getDeclaringClass());
		Throwable thrown = null;
		Object result = null;
		boolean get;
		ATLTestHooks.failGet(failing);
		try {
			result = method.invoke(self, arguments);
		} catch (InvocationTargetException e) {
			thrown = e.getCause();
		} finally {
			get = ATLTestHooks.failGet(0);
		}
		if (get != (thrown instanceof OutOfMemoryError) && !(thrown instanceof UnsatisfiedLinkError))
			throw new AssertionError(name + ", get " + failing, thrown);
		if (thrown != null)
			throw thrown;
		return result;
	}

	private static void gets(int count, String type, String name, Object... changes) throws Throwable {
		for (int i = 1; i <= count; i++) {
			try {
				call(i, type, name, changes);
				fail(type + "." + name + " went on without get " + i);
			} catch (OutOfMemoryError e) {
				assertEquals("failGet", e.getMessage());
			}
		}
	}

	public void testAssets() throws Throwable {
		String assets = "content.res.AssetManager";
		gets(1, assets, "nativeLoadSource");
		gets(1, assets, "nativeSetApkAssets");
		gets(1, assets, "nativeSetConfiguration");
		gets(1, assets, "nativeSetLocale");
		gets(1, assets, "nativeList");
		gets(1, assets, "nativeOpen");
		gets(1, assets, "nativeOpenFd");
		gets(1, assets, "nativeOpenXml");
		gets(1, assets, "nativeAssetRead", 3, 1);
		gets(3, assets, "nativeGetResourceIdentifier");
		gets(1, assets, "nativeApplyStyle");
		gets(4, assets, "nativeResolveAttrs", 5, new int[1], 6, new int[16]);
		gets(1, assets, "nativeRetrieveAttributes");
		gets(1, "content.res.StringBlock", "nativeCreate");
		gets(1, "content.res.XmlBlock", "nativeCreate");
		gets(2, "content.res.XmlBlock", "nativeGetAttributeIndex", 0, HANDLE);
	}

	public void testNullNames() throws Exception {
		android.content.res.AssetManager assets = getContext().getAssets();
		Class<?>[] name = {String.class};
		for (String method : new String[] {"open", "openFd", "openNonAsset", "openNonAssetFd", "openXmlResourceParser"}) {
			try {
				assets.getClass().getMethod(method, name).invoke(assets, (Object)null);
				fail(method + "(null)");
			} catch (InvocationTargetException e) {
				assertEquals(method, "fileName", e.getCause().getMessage());
				assertTrue(method, e.getCause() instanceof NullPointerException);
			}
		}
	}

	public void testGraphics() throws Throwable {
		gets(1, "graphics.Bitmap", "native_get_pixels");
		gets(1, "graphics.Bitmap", "native_set_pixels");
		gets(1, "graphics.BitmapFactory", "nativeDecodeByteArray");
		gets(1, "graphics.BitmapFactory", "nativeNinePatchChunk");
		gets(1, "graphics.NinePatch", "nativeIsNinePatchChunk");
		gets(1, "graphics.drawable.NinePatchDrawable", "nativeCreate");
		for (String shader : new String[] {"Linear", "Radial", "Sweep"})
			gets(2, "graphics." + shader + "Gradient", "nativeCreate");
		gets(1, "atl.ATLCanvas", "native_drawText", 0, HANDLE);
	}

	public void testWidgets() throws Throwable {
		gets(3, "widget.TextView", "native_setText");
		gets(1, "widget.EditText", "native_setConfig");
		gets(1, "widget.EditText", "native_setState");
		gets(3, "widget.PopupMenu", "nativeShow");
		String[] one = {"x"};
		gets(6, "app.AlertDialog", "nativeShow", 3, one, 13, one);
		gets(1, "app.AlertDialog", "nativeSetButton");
	}

	public void testSystem() throws Throwable {
		gets(2, "atl.ATLInstaller", "sameBytes");
		gets(3, "atl.ATLClipboard", "nativeWrite");
		for (String method : new String[] {"get", "delete"})
			gets(2, "atl.ATLKeystore", method);
		gets(3, "atl.ATLKeystore", "put");
		gets(1, "atl.ATLKeystore", "aliases");
		gets(1, "atl.ATLKeystore", "clear");
		gets(1, "atl.ATLPickedFiles", "nativeMimeOf");
		gets(1, "atl.ATLPush", "nativeExport");
		gets(2, "atl.ATLPush", "nativeRegister");
		gets(1, "atl.ATLShell", "nativeOpensScheme");
		gets(1, "atl.ATLShell", "nativeOpenUri");
		gets(2, "atl.ATLShell", "nativeOpenFile");
		String[] one = {"x"};
		gets(5, "atl.ATLShell", "nativeShare", 3, one, 4, one, 5, one);
		gets(2, "atl.ATLShell", "nativePick", 3, one);
		gets(2, "os.SystemVibrator", "nativeVibrate", 2, new int[1]);
		if (new File("/proc").exists()) // iOS has none
			gets(2, "os.Process", "readProcLines", 0, "/proc/self/status", 1, one);
		gets(1, "util.Log", "isLoggable");
		gets(2, "util.Log", "println_native");
	}

	public void testMedia() throws Throwable {
		gets(2, "atl.ATLMediaCodec", "nativeOpen");
		gets(1, "media.MediaExtractor", "native_open");
		gets(1, "media.MediaMetadataRetriever", "native_read");
		gets(1, "media.SoundPool", "native_load");
		gets(3, "speech.tts.TextToSpeech", "nativeSpeak");
		gets(1, "speech.tts.TextToSpeech", "nativeSilence");
	}

	public void testHooks() throws Throwable {
		gets(3, "atl.ATLTestHooks", "hostCopy");
		gets(1, "atl.ATLTestHooks", "nativeGrantPicked");
		gets(3, "atl.ATLTestHooks", "pushEndpoint");
		gets(3, "atl.ATLTestHooks", "pushMessage");
		gets(1, "atl.ATLTestHooks", "shellOpens", 0, new String[] {"x"});
		gets(1, "atl.ATLTestHooks", "shellAnswerPick", 0, new String[] {"x"});
		gets(2, "atl.ATLTestHooks", "addSensor");
		gets(1, "atl.ATLTestHooks", "addLocationProvider");
		gets(1, "atl.ATLTestHooks", "setNetwork");
	}

	public void testDatabase() throws Throwable {
		String connection = "database.sqlite.SQLiteConnection";
		int create = 0x10000000; // CREATE_IF_NECESSARY
		gets(2, connection, "nativeOpen", 0, ":memory:", 1, create);
		gets(1, connection, "nativeRegisterLocalizedCollators");
		gets(1, connection, "nativeBindString");
		gets(1, connection, "nativeBindBlob");
		Object db = call(0, connection, "nativeOpen", 0, ":memory:", 1, create);
		gets(2, connection, "nativePrepareStatement", 0, db, 1, "no SQL");
		call(0, connection, "nativeClose", 0, db);
	}

	// only ui=gtk has these; a build without them has none of them
	public void testGtk() throws Throwable {
		boolean gtk = true;
		try {
			gets(1, "view.RenderNode", "native_build");
		} catch (UnsatisfiedLinkError e) {
			gtk = false;
		}
		String notifications = "app.NotificationManager";
		Object[][] natives = {{1, "opengl.GLES20", "glShaderSource"}, {1, "opengl.GLES20", "glBindAttribLocation"}, {1, "opengl.GLES20", "glGetAttribLocation"},
			{1, "opengl.GLES20", "glGetUniformLocation"}, {1, notifications, "nativeAddAction"}, {3, notifications, "nativeShowNotification"},
			{2, notifications, "nativeShowMPRIS"}, {3, "media.session.MediaSession", "nativeSetState"},
			{1, "os.MemoryFile", "native_open"}, {1, "media.MediaCodec", "native_constructor"}, {1, "atl.GVariantBuilderParcel", "native_writeString"}, {1, "atl.ATLTestHooks", "showCrashWindow"}};
		for (Object[] row : natives) {
			boolean there = true;
			try {
				gets((Integer)row[0], (String)row[1], (String)row[2]);
			} catch (UnsatisfiedLinkError e) {
				there = false;
			}
			assertEquals((String)row[2], gtk, there);
		}
	}
}
