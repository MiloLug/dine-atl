// SPDX-License-Identifier: MIT
#include <gtk/gtk.h>
#include <webkit/webkit.h>

#include <androidfw/androidfw_c_api.h>

#include <stdlib.h>
#include <string.h>

#include "src/api-impl-jni/AssetInputStream.h"
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_webkit_WebView.h"
#include "src/api-impl-jni/util.h"
#include "src/backends/ui/gtk/gtk_ui.h"
#include "src/shared/view.h"
#include "src/slots/ui.h"
#include "jni_calls.h"

#include "WrapperWidget.h"

// WebView.java's ASSETS and ENGINE_ASSETS
#define ASSETS        "file:///android_asset/"
#define ENGINE_SCHEME "android-asset"
#define ENGINE_ASSETS ENGINE_SCHEME ":///"

// with the engine off, the constructor's plain node (src/shared/android_view_View.c)
JNIEXPORT jlong JNICALL Java_android_view_View_native_1constructor(JNIEnv *env, jobject this, jobject context, jobject attrs);

static WebKitWebView *engine(jlong widget)
{
	GtkWidget *node = _PTR(widget);
	return WEBKIT_IS_WEB_VIEW(node) ? WEBKIT_WEB_VIEW(node) : NULL;
}

// the Java view, a local ref; NULL once it is collected
static jobject view_of(JNIEnv *env, WebKitWebView *web)
{
	GtkWidget *wrapper = gtk_widget_get_parent(GTK_WIDGET(web));
	return WRAPPER_IS_WIDGET(wrapper) ? (*env)->NewLocalRef(env, WRAPPER_WIDGET(wrapper)->jobj) : NULL;
}

/* A page can name an asset by its Android URL too, which the engine would look for on the disk. */
static GBytes *rename_assets(const char *data, gsize length)
{
	GString *text = g_string_sized_new(length);
	const char *end = data + length;
	for (const char *found; (found = g_strstr_len(data, end - data, ASSETS)); data = found + strlen(ASSETS)) {
		g_string_append_len(text, data, found - data);
		g_string_append(text, ENGINE_ASSETS);
	}
	g_string_append_len(text, data, end - data);
	return g_string_free_to_bytes(text);
}

static bool names_urls(const char *type)
{
	return g_str_has_prefix(type, "text/") || strstr(type, "xml") || strstr(type, "javascript");
}

static struct Asset *open_asset(WebKitWebView *web, const char *path)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 4); // GTK calls it from the base JNI frame
	struct Asset *asset = NULL;
	jobject view = web ? view_of(env, web) : NULL;
	jobject manager = view ? jc_WebView_internalGetAssetManager(env, view) : NULL;
	if (!clear_app_exception(env) && manager) {
		struct AssetManager *native = _PTR(jc_get_AssetManager_mObject(env, manager));
		char *name = g_strconcat("assets/", path, NULL);
		AssetManager_lock(native);
		asset = AssetManager_openNonAsset(native, name, ACCESS_STREAMING);
		AssetManager_unlock(native);
		g_free(name);
	}
	(*env)->PopLocalFrame(env, NULL);
	return asset;
}

static void on_asset_request(WebKitURISchemeRequest *request, gpointer data)
{
	const char *path = webkit_uri_scheme_request_get_path(request); // without the query
	while (path && *path == '/')
		path++;
	char *name = g_uri_unescape_string(path ?: "", NULL);
	struct Asset *asset = name && *name ? open_asset(webkit_uri_scheme_request_get_web_view(request), name) : NULL;
	if (!asset) {
		GError *error = g_error_new(G_IO_ERROR, G_IO_ERROR_NOT_FOUND, "no asset %s", name ?: "");
		webkit_uri_scheme_request_finish_error(request, error);
		g_error_free(error);
		g_free(name);
		return;
	}
	char *content = g_content_type_guess(name, NULL, 0, NULL);
	char *type = g_content_type_get_mime_type(content);
	gint64 length = Asset_getLength(asset);
	GInputStream *stream;
	const void *buffer = type && names_urls(type) ? Asset_getBuffer(asset, false) : NULL;
	if (buffer) {
		GBytes *bytes = rename_assets(buffer, length);
		Asset_delete(asset);
		length = g_bytes_get_size(bytes);
		stream = g_memory_input_stream_new_from_bytes(bytes);
		g_bytes_unref(bytes);
	} else {
		stream = asset_input_stream_new(asset);
	}
	webkit_uri_scheme_request_finish(request, stream, length, type);
	g_object_unref(stream);
	g_free(type);
	g_free(content);
	g_free(name);
}

static void report_load(WebKitWebView *web, WebKitLoadEvent event, const char *uri)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 4);
	jobject view = view_of(env, web);
	jstring uri_string = utf8_to_jstring(env, uri);
	if (view && !(*env)->ExceptionCheck(env))
		jc_WebView_internalLoadChanged(env, view, event, uri_string);
	clear_app_exception(env);
	(*env)->PopLocalFrame(env, NULL);
}

static void on_load_changed(WebKitWebView *web, WebKitLoadEvent event, gpointer data)
{
	report_load(web, event, webkit_web_view_get_uri(web));
}

static bool is_abort(const GError *error)
{
	return g_error_matches(error, WEBKIT_NETWORK_ERROR, WEBKIT_NETWORK_ERROR_CANCELLED) ||
	       g_error_matches(error, WEBKIT_POLICY_ERROR, WEBKIT_POLICY_ERROR_FRAME_LOAD_INTERRUPTED_BY_POLICY_CHANGE);
}

static gboolean on_load_failed(WebKitWebView *web, WebKitLoadEvent event, const char *uri, GError *error, gpointer data)
{
	if (is_abort(error)) { // the FINISHED that follows can have the next load's URL
		if (event < WEBKIT_LOAD_COMMITTED)
			report_load(web, WEBKIT_LOAD_COMMITTED, uri);
		report_load(web, WEBKIT_LOAD_FINISHED, uri);
	}
	// FALSE loads the engine's error page, which reports itself under the failed URL: a page that has begun stays
	return event >= WEBKIT_LOAD_COMMITTED;
}

static bool app_takes(WebKitWebView *web, const char *uri)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 4);
	jobject view = view_of(env, web);
	jstring uri_string = utf8_to_jstring(env, uri);
	bool taken = view && !(*env)->ExceptionCheck(env) && jc_WebView_internalShouldOverrideUrlLoading(env, view, uri_string);
	if (clear_app_exception(env))
		taken = false;
	(*env)->PopLocalFrame(env, NULL);
	return taken;
}

/* As Android's shouldOverrideUrlLoading: not for a load the app asked for, nor for a POST. The engine
 * doesn't tell a frame's first load from a script's navigation of the page: neither is asked about
 * without a user's action. */
static bool asks_app(WebKitNavigationAction *action)
{
	if (!g_strcmp0(webkit_uri_request_get_http_method(webkit_navigation_action_get_request(action)), "POST"))
		return false;
	switch (webkit_navigation_action_get_navigation_type(action)) {
	case WEBKIT_NAVIGATION_TYPE_LINK_CLICKED:
	case WEBKIT_NAVIGATION_TYPE_FORM_SUBMITTED:
		return true;
	case WEBKIT_NAVIGATION_TYPE_OTHER:
		return webkit_navigation_action_is_redirect(action) || webkit_navigation_action_is_user_gesture(action);
	default:
		return false;
	}
}

static gboolean on_decide_policy(WebKitWebView *web, WebKitPolicyDecision *decision, WebKitPolicyDecisionType type, gpointer data)
{
	if (type != WEBKIT_POLICY_DECISION_TYPE_NAVIGATION_ACTION && type != WEBKIT_POLICY_DECISION_TYPE_NEW_WINDOW_ACTION)
		return FALSE;
	WebKitNavigationAction *action = webkit_navigation_policy_decision_get_navigation_action(WEBKIT_NAVIGATION_POLICY_DECISION(decision));
	WebKitURIRequest *request = webkit_navigation_action_get_request(action);
	bool taken = asks_app(action) && app_takes(web, webkit_uri_request_get_uri(request));
	if (taken || type == WEBKIT_POLICY_DECISION_TYPE_NEW_WINDOW_ACTION)
		webkit_policy_decision_ignore(decision);
	else
		return FALSE;
	if (!taken) // Android opens it in the same view, unless the app supports several windows
		webkit_web_view_load_request(web, request);
	return TRUE;
}

static void register_assets(void)
{
	static bool registered;
	if (registered)
		return;
	registered = true;
	WebKitWebContext *context = webkit_web_context_get_default();
	webkit_web_context_register_uri_scheme(context, ENGINE_SCHEME, on_asset_request, NULL, NULL);
	webkit_security_manager_register_uri_scheme_as_cors_enabled(webkit_web_context_get_security_manager(context), ENGINE_SCHEME);
}

JNIEXPORT jlong JNICALL Java_android_webkit_WebView_native_1constructor(JNIEnv *env, jobject this, jobject context, jobject attrs)
{
	if (!getenv("ATL_UGLY_ENABLE_WEBVIEW"))
		return Java_android_view_View_native_1constructor(env, this, context, attrs);
	register_assets();
	struct ui_view_traits traits;
	atl_view_traits_get(env, this, &traits);
	GtkWidget *web = webkit_web_view_new();
	g_signal_connect(web, "load-changed", G_CALLBACK(on_load_changed), NULL);
	g_signal_connect(web, "load-failed", G_CALLBACK(on_load_failed), NULL);
	g_signal_connect(web, "decide-policy", G_CALLBACK(on_decide_policy), NULL);
	input_take_native(web);
	struct ui_view *view = toolkit_node_new(web, (struct atl_ref *)_WEAK_REF(this), &traits);
	wrapper_widget_register_invalidation_listener(WRAPPER_WIDGET(gtk_widget_get_parent(web)));
	return _INTPTR(view);
}

JNIEXPORT void JNICALL Java_android_webkit_WebView_native_1loadUrl(JNIEnv *env, jobject this, jlong widget, jstring url)
{
	WebKitWebView *web = engine(widget);
	if (!web)
		return;
	char *uri = jstring_to_utf8(env, url);
	if (!uri && (*env)->ExceptionCheck(env))
		return;
	webkit_web_view_load_uri(web, uri);
	free(uri);
}

JNIEXPORT void JNICALL Java_android_webkit_WebView_native_1loadBytes(JNIEnv *env, jobject this, jlong widget, jbyteArray data, jstring mime_type, jstring charset, jstring base_url)
{
	WebKitWebView *web = engine(widget);
	if (!web)
		return;
	char *type = jstring_to_utf8(env, mime_type), *encoding = jstring_to_utf8(env, charset), *base = jstring_to_utf8(env, base_url);
	jbyte *elements = (*env)->ExceptionCheck(env) ? NULL : (*env)->GetByteArrayElements(env, data, NULL);
	if (!elements) {
		free(type);
		free(encoding);
		free(base);
		return;
	}
	jsize length = (*env)->GetArrayLength(env, data);
	GBytes *bytes = names_urls(type) ? rename_assets((const char *)elements, length) : g_bytes_new(elements, length);
	(*env)->ReleaseByteArrayElements(env, data, elements, JNI_ABORT);
	webkit_web_view_load_bytes(web, bytes, type, encoding, base);
	g_bytes_unref(bytes);
	free(type);
	free(encoding);
	free(base);
}

JNIEXPORT void JNICALL Java_android_webkit_WebView_native_1stopLoading(JNIEnv *env, jobject this, jlong widget)
{
	WebKitWebView *web = engine(widget);
	if (web)
		webkit_web_view_stop_loading(web);
}
