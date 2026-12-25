// SPDX-License-Identifier: MIT
package android.webkit;

import android.os.Handler;
import android.os.Looper;

/** No engine shares a cookie store with the app, so none is kept (:=general-todo::ATL-358=:). */
final class ATLCookieManager extends CookieManager {
	static final CookieManager INSTANCE = new ATLCookieManager();

	private boolean accept = true;
	private boolean accept_file_scheme;

	private static void answer(ValueCallback<Boolean> callback) {
		if (callback == null)
			return;
		if (Looper.myLooper() == null)
			throw new IllegalStateException("CookieManager's callbacks need a thread with a running Looper");
		new Handler().post(() -> callback.onReceiveValue(false));
	}

	@Override
	public synchronized void setAcceptCookie(boolean accept) {
		this.accept = accept;
	}

	@Override
	public synchronized boolean acceptCookie() {
		return accept;
	}

	@Override
	public void setAcceptThirdPartyCookies(WebView webview, boolean accept) {
	}

	@Override
	public boolean acceptThirdPartyCookies(WebView webview) {
		return false;
	}

	@Override
	public void setCookie(String url, String value) {
	}

	@Override
	public void setCookie(String url, String value, ValueCallback<Boolean> callback) {
		answer(callback);
	}

	/** Never null, where AOSP's is without a cookie. */
	@Override
	public String getCookie(String url) {
		return "";
	}

	@Override
	public String getCookie(String url, boolean privateBrowsing) {
		return getCookie(url);
	}

	@Override
	public void removeSessionCookie() {
	}

	@Override
	public void removeSessionCookies(ValueCallback<Boolean> callback) {
		answer(callback);
	}

	@Override
	public void removeAllCookie() {
	}

	@Override
	public void removeAllCookies(ValueCallback<Boolean> callback) {
		answer(callback);
	}

	@Override
	public boolean hasCookies() {
		return false;
	}

	@Override
	public boolean hasCookies(boolean privateBrowsing) {
		return false;
	}

	@Override
	public void removeExpiredCookie() {
	}

	@Override
	public void flush() {
	}

	@Override
	protected synchronized boolean allowFileSchemeCookiesImpl() {
		return accept_file_scheme;
	}

	@Override
	protected synchronized void setAcceptFileSchemeCookiesImpl(boolean accept) {
		accept_file_scheme = accept;
	}
}
