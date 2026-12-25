// SPDX-License-Identifier: MIT
package android.webkit;

import android.os.Build;

import java.util.Locale;

/** Keeps what the app sets; nothing of it reaches an engine. */
final class ATLWebSettings extends WebSettings {
	private volatile boolean nav_dump;
	private volatile boolean support_zoom = true;
	private volatile boolean media_playback_requires_user_gesture = true;
	private volatile boolean built_in_zoom_controls;
	private volatile boolean display_zoom_controls = true;
	private volatile boolean allow_file_access;
	private volatile boolean allow_content_access = true;
	private volatile boolean load_with_overview_mode;
	private volatile boolean enable_smooth_transition;
	private volatile boolean use_web_view_background_for_overscroll_background;
	private volatile boolean save_form_data = true;
	private volatile boolean save_password;
	private volatile int text_zoom = 100;
	private volatile boolean accept_third_party_cookies;
	private volatile ZoomDensity default_zoom = ZoomDensity.MEDIUM;
	private volatile boolean light_touch_enabled;
	private volatile int user_agent;
	private volatile boolean use_wide_view_port;
	private volatile boolean support_multiple_windows;
	private volatile LayoutAlgorithm layout_algorithm = LayoutAlgorithm.NARROW_COLUMNS;
	private volatile String standard_font_family = "sans-serif";
	private volatile String fixed_font_family = "monospace";
	private volatile String sans_serif_font_family = "sans-serif";
	private volatile String serif_font_family = "sans-serif";
	private volatile String cursive_font_family = "cursive";
	private volatile String fantasy_font_family = "fantasy";
	private volatile int minimum_font_size = 8;
	private volatile int minimum_logical_font_size = 8;
	private volatile int default_font_size = 16;
	private volatile int default_fixed_font_size = 13;
	private volatile boolean loads_images_automatically = true;
	private volatile boolean block_network_image;
	private volatile boolean block_network_loads;
	private volatile boolean java_script_enabled;
	private volatile boolean allow_universal_access_from_file_urls;
	private volatile boolean allow_file_access_from_file_urls;
	private volatile PluginState plugin_state = PluginState.OFF;
	private volatile String database_path = "";
	private volatile boolean database_enabled;
	private volatile boolean dom_storage_enabled;
	private volatile boolean java_script_can_open_windows_automatically;
	private volatile String default_text_encoding_name = "UTF-8";
	private volatile String user_agent_string = defaultUserAgent();
	private volatile int cache_mode = LOAD_DEFAULT;
	private volatile int mixed_content_mode = MIXED_CONTENT_NEVER_ALLOW;
	private volatile boolean video_overlay_for_embedded_encrypted_video_enabled;
	private volatile boolean offscreen_pre_raster;
	private volatile boolean safe_browsing_enabled = true;
	private volatile int disabled_action_mode_menu_items;

	static String defaultUserAgent() {
		return String.format(Locale.ROOT, "Mozilla/5.0 (Linux; Android %s; %s Build/%s; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Mobile Safari/537.36",
				Build.VERSION.RELEASE, Build.MODEL, Build.ID);
	}

	@Override
	public void setNavDump(boolean value) {
		nav_dump = value;
	}

	@Override
	public boolean getNavDump() {
		return nav_dump;
	}

	@Override
	public void setSupportZoom(boolean value) {
		support_zoom = value;
	}

	@Override
	public boolean supportZoom() {
		return support_zoom;
	}

	@Override
	public void setMediaPlaybackRequiresUserGesture(boolean value) {
		media_playback_requires_user_gesture = value;
	}

	@Override
	public boolean getMediaPlaybackRequiresUserGesture() {
		return media_playback_requires_user_gesture;
	}

	@Override
	public void setBuiltInZoomControls(boolean value) {
		built_in_zoom_controls = value;
	}

	@Override
	public boolean getBuiltInZoomControls() {
		return built_in_zoom_controls;
	}

	@Override
	public void setDisplayZoomControls(boolean value) {
		display_zoom_controls = value;
	}

	@Override
	public boolean getDisplayZoomControls() {
		return display_zoom_controls;
	}

	@Override
	public void setAllowFileAccess(boolean value) {
		allow_file_access = value;
	}

	@Override
	public boolean getAllowFileAccess() {
		return allow_file_access;
	}

	@Override
	public void setAllowContentAccess(boolean value) {
		allow_content_access = value;
	}

	@Override
	public boolean getAllowContentAccess() {
		return allow_content_access;
	}

	@Override
	public void setLoadWithOverviewMode(boolean value) {
		load_with_overview_mode = value;
	}

	@Override
	public boolean getLoadWithOverviewMode() {
		return load_with_overview_mode;
	}

	@Override
	public void setEnableSmoothTransition(boolean value) {
		enable_smooth_transition = value;
	}

	@Override
	public boolean enableSmoothTransition() {
		return enable_smooth_transition;
	}

	@Override
	public void setUseWebViewBackgroundForOverscrollBackground(boolean value) {
		use_web_view_background_for_overscroll_background = value;
	}

	@Override
	public boolean getUseWebViewBackgroundForOverscrollBackground() {
		return use_web_view_background_for_overscroll_background;
	}

	@Override
	public void setSaveFormData(boolean value) {
		save_form_data = value;
	}

	@Override
	public boolean getSaveFormData() {
		return save_form_data;
	}

	@Override
	public void setSavePassword(boolean value) {
		save_password = value;
	}

	@Override
	public boolean getSavePassword() {
		return save_password;
	}

	@Override
	public void setTextZoom(int value) {
		text_zoom = value;
	}

	@Override
	public int getTextZoom() {
		return text_zoom;
	}

	@Override
	public void setAcceptThirdPartyCookies(boolean value) {
		accept_third_party_cookies = value;
	}

	@Override
	public boolean getAcceptThirdPartyCookies() {
		return accept_third_party_cookies;
	}

	@Override
	public void setDefaultZoom(ZoomDensity value) {
		default_zoom = value;
	}

	@Override
	public ZoomDensity getDefaultZoom() {
		return default_zoom;
	}

	@Override
	public void setLightTouchEnabled(boolean value) {
		light_touch_enabled = value;
	}

	@Override
	public boolean getLightTouchEnabled() {
		return light_touch_enabled;
	}

	@Override
	public void setUserAgent(int value) {
		user_agent = value;
	}

	@Override
	public int getUserAgent() {
		return user_agent;
	}

	@Override
	public void setUseWideViewPort(boolean value) {
		use_wide_view_port = value;
	}

	@Override
	public boolean getUseWideViewPort() {
		return use_wide_view_port;
	}

	@Override
	public void setSupportMultipleWindows(boolean value) {
		support_multiple_windows = value;
	}

	@Override
	public boolean supportMultipleWindows() {
		return support_multiple_windows;
	}

	@Override
	public void setLayoutAlgorithm(LayoutAlgorithm value) {
		layout_algorithm = value;
	}

	@Override
	public LayoutAlgorithm getLayoutAlgorithm() {
		return layout_algorithm;
	}

	@Override
	public void setStandardFontFamily(String value) {
		standard_font_family = value;
	}

	@Override
	public String getStandardFontFamily() {
		return standard_font_family;
	}

	@Override
	public void setFixedFontFamily(String value) {
		fixed_font_family = value;
	}

	@Override
	public String getFixedFontFamily() {
		return fixed_font_family;
	}

	@Override
	public void setSansSerifFontFamily(String value) {
		sans_serif_font_family = value;
	}

	@Override
	public String getSansSerifFontFamily() {
		return sans_serif_font_family;
	}

	@Override
	public void setSerifFontFamily(String value) {
		serif_font_family = value;
	}

	@Override
	public String getSerifFontFamily() {
		return serif_font_family;
	}

	@Override
	public void setCursiveFontFamily(String value) {
		cursive_font_family = value;
	}

	@Override
	public String getCursiveFontFamily() {
		return cursive_font_family;
	}

	@Override
	public void setFantasyFontFamily(String value) {
		fantasy_font_family = value;
	}

	@Override
	public String getFantasyFontFamily() {
		return fantasy_font_family;
	}

	@Override
	public void setMinimumFontSize(int value) {
		minimum_font_size = value;
	}

	@Override
	public int getMinimumFontSize() {
		return minimum_font_size;
	}

	@Override
	public void setMinimumLogicalFontSize(int value) {
		minimum_logical_font_size = value;
	}

	@Override
	public int getMinimumLogicalFontSize() {
		return minimum_logical_font_size;
	}

	@Override
	public void setDefaultFontSize(int value) {
		default_font_size = value;
	}

	@Override
	public int getDefaultFontSize() {
		return default_font_size;
	}

	@Override
	public void setDefaultFixedFontSize(int value) {
		default_fixed_font_size = value;
	}

	@Override
	public int getDefaultFixedFontSize() {
		return default_fixed_font_size;
	}

	@Override
	public void setLoadsImagesAutomatically(boolean value) {
		loads_images_automatically = value;
	}

	@Override
	public boolean getLoadsImagesAutomatically() {
		return loads_images_automatically;
	}

	@Override
	public void setBlockNetworkImage(boolean value) {
		block_network_image = value;
	}

	@Override
	public boolean getBlockNetworkImage() {
		return block_network_image;
	}

	@Override
	public void setBlockNetworkLoads(boolean value) {
		block_network_loads = value;
	}

	@Override
	public boolean getBlockNetworkLoads() {
		return block_network_loads;
	}

	@Override
	public void setJavaScriptEnabled(boolean value) {
		java_script_enabled = value;
	}

	@Override
	public void setAllowUniversalAccessFromFileURLs(boolean value) {
		allow_universal_access_from_file_urls = value;
	}

	@Override
	public void setAllowFileAccessFromFileURLs(boolean value) {
		allow_file_access_from_file_urls = value;
	}

	@Override
	public void setPluginsEnabled(boolean flag) {
		plugin_state = flag ? PluginState.ON : PluginState.OFF;
	}

	@Override
	public void setPluginState(PluginState value) {
		plugin_state = value;
	}

	@Override
	public void setDatabasePath(String value) {
		database_path = value;
	}

	@Override
	public void setGeolocationDatabasePath(String value) {
	}

	@Override
	public void setDatabaseEnabled(boolean value) {
		database_enabled = value;
	}

	@Override
	public void setDomStorageEnabled(boolean value) {
		dom_storage_enabled = value;
	}

	@Override
	public boolean getDomStorageEnabled() {
		return dom_storage_enabled;
	}

	@Override
	public String getDatabasePath() {
		return database_path;
	}

	@Override
	public boolean getDatabaseEnabled() {
		return database_enabled;
	}

	@Override
	public void setGeolocationEnabled(boolean value) {
	}

	@Override
	public boolean getJavaScriptEnabled() {
		return java_script_enabled;
	}

	@Override
	public boolean getAllowUniversalAccessFromFileURLs() {
		return allow_universal_access_from_file_urls;
	}

	@Override
	public boolean getAllowFileAccessFromFileURLs() {
		return allow_file_access_from_file_urls;
	}

	@Override
	public boolean getPluginsEnabled() {
		return plugin_state == PluginState.ON;
	}

	@Override
	public PluginState getPluginState() {
		return plugin_state;
	}

	@Override
	public void setJavaScriptCanOpenWindowsAutomatically(boolean value) {
		java_script_can_open_windows_automatically = value;
	}

	@Override
	public boolean getJavaScriptCanOpenWindowsAutomatically() {
		return java_script_can_open_windows_automatically;
	}

	@Override
	public void setDefaultTextEncodingName(String value) {
		default_text_encoding_name = value;
	}

	@Override
	public String getDefaultTextEncodingName() {
		return default_text_encoding_name;
	}

	@Override
	public void setUserAgentString(String ua) {
		user_agent_string = ua == null || ua.isEmpty() ? defaultUserAgent() : ua;
	}

	@Override
	public String getUserAgentString() {
		return user_agent_string;
	}

	@Override
	public void setNeedInitialFocus(boolean value) {
	}

	@Override
	public void setRenderPriority(RenderPriority value) {
	}

	@Override
	public void setCacheMode(int value) {
		cache_mode = value;
	}

	@Override
	public int getCacheMode() {
		return cache_mode;
	}

	@Override
	public void setMixedContentMode(int value) {
		mixed_content_mode = value;
	}

	@Override
	public int getMixedContentMode() {
		return mixed_content_mode;
	}

	@Override
	public void setVideoOverlayForEmbeddedEncryptedVideoEnabled(boolean value) {
		video_overlay_for_embedded_encrypted_video_enabled = value;
	}

	@Override
	public boolean getVideoOverlayForEmbeddedEncryptedVideoEnabled() {
		return video_overlay_for_embedded_encrypted_video_enabled;
	}

	@Override
	public void setOffscreenPreRaster(boolean value) {
		offscreen_pre_raster = value;
	}

	@Override
	public boolean getOffscreenPreRaster() {
		return offscreen_pre_raster;
	}

	@Override
	public void setSafeBrowsingEnabled(boolean value) {
		safe_browsing_enabled = value;
	}

	@Override
	public boolean getSafeBrowsingEnabled() {
		return safe_browsing_enabled;
	}

	@Override
	public void setDisabledActionModeMenuItems(int value) {
		disabled_action_mode_menu_items = value;
	}

	@Override
	public int getDisabledActionModeMenuItems() {
		return disabled_action_mode_menu_items;
	}
}
