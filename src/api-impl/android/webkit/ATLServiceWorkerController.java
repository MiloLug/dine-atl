// SPDX-License-Identifier: MIT
package android.webkit;

/** No service worker runs: the client is never called and the settings are only kept. */
final class ATLServiceWorkerController extends ServiceWorkerController {
	static final ServiceWorkerController INSTANCE = new ATLServiceWorkerController();

	private final ServiceWorkerWebSettings settings = new Settings();

	@Override
	public ServiceWorkerWebSettings getServiceWorkerWebSettings() {
		return settings;
	}

	@Override
	public void setServiceWorkerClient(ServiceWorkerClient client) {
	}

	private static final class Settings extends ServiceWorkerWebSettings {
		private volatile int cache_mode = WebSettings.LOAD_DEFAULT;
		private volatile boolean content_access = true;
		private volatile boolean file_access;

		@Override
		public void setCacheMode(int mode) {
			cache_mode = mode;
		}

		@Override
		public int getCacheMode() {
			return cache_mode;
		}

		@Override
		public void setAllowContentAccess(boolean allow) {
			content_access = allow;
		}

		@Override
		public boolean getAllowContentAccess() {
			return content_access;
		}

		@Override
		public void setAllowFileAccess(boolean allow) {
			file_access = allow;
		}

		@Override
		public boolean getAllowFileAccess() {
			return file_access;
		}

		@Override
		public void setBlockNetworkLoads(boolean flag) {
		}

		@Override
		public boolean getBlockNetworkLoads() {
			return true;
		}
	}
}
