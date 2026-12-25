/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 *
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/webkit/WebView.java at android-17.0.0_r2, Apache License 2.0; see licensing/AOSP.md.
 */

package android.webkit;

import android.annotation.IntDef;
import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.util.AttributeSet;
import android.util.Base64;
import android.view.ViewGroup;

import java.io.ByteArrayOutputStream;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

/**
 * Shows pages where the toolkit has a web engine and the user asked for it, and is an empty view
 * otherwise: then a load does nothing and no callback comes. Scripts, history, downloads and the
 * settings don't reach the engine.
 */
public class WebView extends ViewGroup {
	/* Copyright (C) 2006 The Android Open Source Project */
	@IntDef(prefix = { "RENDERER_PRIORITY_" }, value = {
			RENDERER_PRIORITY_WAIVED,
			RENDERER_PRIORITY_BOUND,
			RENDERER_PRIORITY_IMPORTANT
	})
	@Retention(RetentionPolicy.SOURCE)
	public @interface RendererPriority {}

	public static final int RENDERER_PRIORITY_WAIVED = 0;
	public static final int RENDERER_PRIORITY_BOUND = 1;
	public static final int RENDERER_PRIORITY_IMPORTANT = 2;

	// WebKitLoadEvent's values
	private static final int LOAD_COMMITTED = 2;
	private static final int LOAD_FINISHED = 3;

	/** The engine serves no file: URL from memory, so the APK's assets have a scheme of their own there. */
	private static final String ASSETS = "file:///android_asset/";
	private static final String ENGINE_ASSETS = "android-asset:///";

	private final WebSettings settings = new ATLWebSettings();
	private WebViewClient client;
	private boolean paused, destroyed;
	private boolean started; // the current load has reached onPageStarted

	public WebView(Context context) {
		this(context, null);
	}

	public WebView(Context context, AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public WebView(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
	}

	/** View's constructor calls it, before any field here is set. */
	@Override
	protected native long native_constructor(Context context, AttributeSet attrs);
	private native void native_loadUrl(long widget, String url);
	private native void native_loadBytes(long widget, byte[] data, String mimeType, String charset, String baseUrl);
	private native void native_stopLoading(long widget);

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {}

	public void loadUrl(String url) {
		if (destroyed || url == null || url.regionMatches(true, 0, "javascript:", 0, 11))
			return;
		native_loadUrl(widget, toEngine(url));
	}

	/** The headers aren't sent. */
	public void loadUrl(String url, Map<String, String> additionalHttpHeaders) {
		loadUrl(url);
	}

	/** encoding: "base64", or the data is percent-encoded. */
	public void loadData(String data, String mimeType, String encoding) {
		load(null, isBase64(encoding) ? decode(data) : percentDecode(data != null ? data : ""), mimeType);
	}

	public void loadDataWithBaseURL(String baseUrl, String data, String mimeType, String encoding, String historyUrl) {
		if (baseUrl != null && baseUrl.startsWith("data:")) {
			loadData(data, mimeType, encoding);
			return;
		}
		if (isBase64(encoding))
			load(baseUrl, decode(data), mimeType);
		else
			load(baseUrl, (data != null ? data : "").getBytes(charsetOf(mimeType)), mimeType);
	}

	private void load(String baseUrl, byte[] data, String mimeType) {
		if (destroyed)
			return;
		String type = mimeType != null ? mimeType.split(";", 2)[0].trim() : "";
		native_loadBytes(widget, data, type.isEmpty() ? "text/html" : type, charsetOf(mimeType).name(), baseUrl != null ? toEngine(baseUrl) : "about:blank");
	}

	/** Nothing for text that isn't base64: the page is empty. */
	private static byte[] decode(String data) {
		try {
			return Base64.decode(data != null ? data : "", Base64.DEFAULT);
		} catch (IllegalArgumentException e) {
			return new byte[0];
		}
	}

	private static boolean isBase64(String encoding) {
		return "base64".equals(encoding);
	}

	private static Charset charsetOf(String mimeType) {
		if (mimeType != null) {
			for (String parameter : mimeType.split(";")) {
				String[] pair = parameter.trim().split("=", 2);
				if (pair.length < 2 || !pair[0].trim().equalsIgnoreCase("charset"))
					continue;
				try {
					String name = pair[1].trim().replace("\"", "");
					if (Charset.isSupported(name))
						return Charset.forName(name);
				} catch (IllegalCharsetNameException e) {
					// as an unknown one
				}
			}
		}
		return StandardCharsets.UTF_8;
	}

	// as in a data: URL: a % that starts no escape stays
	private static byte[] percentDecode(String data) {
		byte[] bytes = data.getBytes(StandardCharsets.UTF_8);
		ByteArrayOutputStream out = new ByteArrayOutputStream(bytes.length);
		for (int i = 0; i < bytes.length; i++) {
			int high = bytes[i] == '%' && i + 2 < bytes.length ? Character.digit(bytes[i + 1], 16) : -1;
			int low = high >= 0 ? Character.digit(bytes[i + 2], 16) : -1;
			if (low >= 0) {
				out.write(high << 4 | low);
				i += 2;
			} else {
				out.write(bytes[i]);
			}
		}
		return out.toByteArray();
	}

	private static String toEngine(String url) {
		return url.startsWith(ASSETS) ? ENGINE_ASSETS + url.substring(ASSETS.length()) : url;
	}

	private static String fromEngine(String url) {
		return url != null && url.startsWith(ENGINE_ASSETS) ? ASSETS + url.substring(ENGINE_ASSETS.length()) : url;
	}

	public void stopLoading() {
		if (!destroyed)
			native_stopLoading(widget);
	}

	/** Ends the loads; the engine's view goes with this one. */
	public void destroy() {
		stopLoading();
		destroyed = true;
		client = null;
	}

	AssetManager internalGetAssetManager() {
		return getContext().getAssets();
	}

	void internalLoadChanged(int state, String url) {
		// The engine also finishes a load that failed uncommitted, with the url the view has kept.
		boolean finished = state == LOAD_FINISHED && started;
		started = state == LOAD_COMMITTED; // before it a view still has the url it leaves
		if (client == null)
			return;
		if (started)
			client.onPageStarted(this, fromEngine(url), null);
		else if (finished)
			client.onPageFinished(this, fromEngine(url));
	}

	boolean internalShouldOverrideUrlLoading(String url) {
		return client != null && client.shouldOverrideUrlLoading(this, new Navigation(Uri.parse(fromEngine(url))));
	}

	private static final class Navigation implements WebResourceRequest {
		private final Uri url;

		Navigation(Uri url) {
			this.url = url;
		}

		@Override
		public Uri getUrl() {
			return url;
		}

		@Override
		public boolean isForMainFrame() {
			return true;
		}

		@Override
		public boolean isRedirect() {
			return false;
		}

		@Override
		public boolean hasGesture() {
			return false;
		}

		@Override
		public String getMethod() {
			return "GET";
		}

		@Override
		public Map<String, String> getRequestHeaders() {
			return Collections.emptyMap();
		}
	}

	// androidx.webkit's WebViewGlueCommunicator calls it by reflection
	private static Object getFactory() {
		return new Object();
	}

	public WebSettings getSettings() {
		return settings;
	}

	public void setWebViewClient(WebViewClient client) {
		this.client = client;
	}

	public void onPause() {
		paused = true;
	}

	public void onResume() {
		paused = false;
	}

	public boolean isPaused() {
		return paused;
	}

	// without effect: the engine has nothing behind them here

	public void setWebChromeClient(WebChromeClient client) {}

	public void setDownloadListener(DownloadListener listener) {}

	public void addJavascriptInterface(Object object, String name) {}

	public void removeJavascriptInterface(String name) {}

	/** Runs nothing, so the callback isn't called either. */
	public void evaluateJavascript(String script, ValueCallback<String> resultCallback) {}

	public void clearCache(boolean includeDiskFiles) {}

	public void clearFormData() {}

	public void clearHistory() {}

	public void clearMatches() {}

	public void clearSslPreferences() {}

	public void resumeTimers() {}

	public void setInitialScale(int scaleInPercent) {}

	@Deprecated
	public void setVerticalScrollbarOverlay(boolean overlay) {}

	public static void setWebContentsDebuggingEnabled(boolean enabled) {}
}
