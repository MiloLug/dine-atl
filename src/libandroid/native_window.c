/* SPDX-License-Identifier: MIT */
#include <dlfcn.h>
#include <errno.h>
#include <jni.h> // before openxr_platform.h, which uses jobject
#include <gdk/wayland/gdkwayland.h>
#include <gdk/x11/gdkx.h>
#include <gtk/gtk.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <wayland-client.h>
#include <wayland-egl.h>

#define VK_USE_PLATFORM_ANDROID_KHR
#define VK_USE_PLATFORM_WAYLAND_KHR
#define VK_USE_PLATFORM_XLIB_KHR
#include <vulkan/vulkan.h>

#define XR_USE_PLATFORM_ANDROID
#define XR_USE_PLATFORM_EGL
#define XR_USE_GRAPHICS_API_OPENGL_ES
#include <EGL/egl.h>
#include <openxr/openxr.h>
#include <openxr/openxr_platform.h>

#include "../api-impl-jni/defines.h"
#include "../api-impl-jni/widgets/android_view_SurfaceView.h"
#include "jni_calls.h"
#include "native_window.h"

/* ANativeWindow over a SurfaceView's SurfaceViewWidget; GTK and Wayland calls happen on GTK's
 * main thread only; another thread just reads the widget's size and takes a reference to it. */

extern GThread *main_thread_id; // backends/loop/glib/loop.c

typedef struct ANativeWindow ANativeWindow;
typedef struct ARect {
	int32_t left, top, right, bottom;
} ARect;
typedef struct ANativeWindow_Buffer {
	int32_t width, height, stride, format;
	void *bits;
	uint32_t reserved[6];
} ANativeWindow_Buffer;

// what egl.c doesn't read: the size now, which the resize signal keeps
struct window {
	struct ANativeWindow window;
	int current_width; // g_atomic_int
	int current_height;
	struct wl_subsurface *subsurface;
	struct wl_egl_window *wl_egl_window;
};

static void main_thread_call(GSourceFunc fn, void *data)
{
	if (g_thread_self() == main_thread_id) {
		fn(data);
		return;
	}
	g_main_context_invoke(NULL, fn, data);
}

/* the widget's offset from its toplevel's surface origin */
static void surface_position(GtkWidget *widget, int *x, int *y)
{
	GtkNative *native = gtk_widget_get_native(widget);
	graphene_point_t point;
	if (!gtk_widget_compute_point(widget, GTK_WIDGET(native), &GRAPHENE_POINT_INIT(0, 0), &point))
		point = GRAPHENE_POINT_INIT(0, 0);
	double offset_x, offset_y;
	gtk_native_get_surface_transform(native, &offset_x, &offset_y);
	*x = point.x + offset_x;
	*y = point.y + offset_y;
}

static void registry_global(void *data, struct wl_registry *registry, uint32_t name, const char *interface, uint32_t version)
{
	if (!strcmp(interface, wl_subcompositor_interface.name))
		*(struct wl_subcompositor **)data = wl_registry_bind(registry, name, &wl_subcompositor_interface, 1);
}

static void registry_global_remove(void *data, struct wl_registry *registry, uint32_t name) {}

static const struct wl_registry_listener registry_listener = {registry_global, registry_global_remove};

// GDK doesn't share its wl_subcompositor; bound once on a queue of our own, so GDK's sees nothing
static struct wl_subcompositor *subcompositor(struct wl_display *display)
{
	static struct wl_subcompositor *subcompositor;
	if (subcompositor)
		return subcompositor;
	struct wl_event_queue *queue = wl_display_create_queue(display);
	struct wl_display *wrapper = wl_proxy_create_wrapper(display);
	wl_proxy_set_queue((struct wl_proxy *)wrapper, queue);
	struct wl_registry *registry = wl_display_get_registry(wrapper);
	wl_registry_add_listener(registry, &registry_listener, &subcompositor);
	wl_display_roundtrip_queue(display, queue);
	wl_registry_destroy(registry);
	wl_proxy_wrapper_destroy(wrapper);
	wl_event_queue_destroy(queue);
	return subcompositor;
}

/* ATL_DIRECT_EGL: a native surface of the window's own at the SurfaceView's place, below the
 * toplevel and taking no input, so touches reach the SurfaceView */
static void create_direct_surface(struct window *window, GtkWidget *widget)
{
	GdkDisplay *display = gtk_widget_get_display(widget);
	GdkSurface *parent = gtk_native_get_surface(gtk_widget_get_native(widget));
	int x, y;
	surface_position(widget, &x, &y);
	int width = window->window.width, height = window->window.height;

	if (GDK_IS_WAYLAND_DISPLAY(display)) {
		struct wl_display *wl_display = gdk_wayland_display_get_wl_display(display);
		struct wl_compositor *compositor = gdk_wayland_display_get_wl_compositor(display);
		struct wl_surface *parent_surface = gdk_wayland_surface_get_wl_surface(parent);
		struct wl_surface *surface = wl_compositor_create_surface(compositor);
		struct wl_region *region = wl_compositor_create_region(compositor);
		wl_surface_set_input_region(surface, region);
		wl_region_destroy(region);
		window->subsurface = wl_subcompositor_get_subsurface(subcompositor(wl_display), surface, parent_surface);
		wl_subsurface_set_position(window->subsurface, x, y);
		wl_subsurface_place_below(window->subsurface, parent_surface);
		wl_subsurface_set_desync(window->subsurface);
		wl_surface_commit(surface);
		window->wl_egl_window = wl_egl_window_create(surface, width, height);
		window->window.wayland_display = wl_display;
		window->window.wayland_surface = surface;
		window->window.egl_window = (EGLNativeWindowType)window->wl_egl_window;
	} else if (GDK_IS_X11_DISPLAY(display)) {
		G_GNUC_BEGIN_IGNORE_DEPRECATIONS // GTK deprecated its X11 backend; it still runs it
		Display *x11_display = gdk_x11_display_get_xdisplay(display);
		Window parent_window = gdk_x11_surface_get_xid(parent);
		G_GNUC_END_IGNORE_DEPRECATIONS
		// no input events selected: X sends them on to the toplevel
		Window child = XCreateSimpleWindow(x11_display, parent_window, x, y, width, height, 0, 0, 0);
		XMapWindow(x11_display, child);
		XFlush(x11_display);
		window->window.x11_display = x11_display;
		window->window.egl_window = (EGLNativeWindowType)child;
	}
}

static void destroy_direct_surface(struct window *window)
{
	if (window->wl_egl_window)
		wl_egl_window_destroy(window->wl_egl_window);
	if (window->subsurface)
		wl_subsurface_destroy(window->subsurface);
	if (window->window.wayland_surface)
		wl_surface_destroy(window->window.wayland_surface);
	if (window->window.x11_display && window->window.egl_window) {
		XDestroyWindow(window->window.x11_display, (Window)window->window.egl_window);
		XFlush(window->window.x11_display);
	}
}

static void on_resize(GtkWidget *widget, int width, int height, struct window *window)
{
	g_atomic_int_set(&window->current_width, width);
	g_atomic_int_set(&window->current_height, height);
	int x, y;
	surface_position(widget, &x, &y);
	if (window->wl_egl_window) {
		wl_egl_window_resize(window->wl_egl_window, width, height, 0, 0);
		wl_subsurface_set_position(window->subsurface, x, y);
	} else if (window->window.x11_display && window->window.egl_window) {
		XMoveResizeWindow(window->window.x11_display, (Window)window->window.egl_window, x, y, width, height);
		XFlush(window->window.x11_display);
	}
}

struct from_surface {
	struct window *window;
	GtkWidget *widget;
	gulong wait_handler;
	GMutex mutex;
	GCond cond;
	bool done;
};

static void finish(struct from_surface *request, int width, int height)
{
	GtkWidget *widget = request->widget;
	if (request->wait_handler) {
		g_signal_handler_disconnect(widget, request->wait_handler);
		request->wait_handler = 0;
	}
	struct window *window = request->window;
	window->window.width = window->current_width = width;
	window->window.height = window->current_height = height;
	if (getenv("ATL_DIRECT_EGL"))
		create_direct_surface(window, widget);
	window->window.resize_handler = g_signal_connect(widget, "resize", G_CALLBACK(on_resize), window);

	g_mutex_lock(&request->mutex);
	request->done = true;
	g_cond_signal(&request->cond);
	g_mutex_unlock(&request->mutex);
}

static void on_first_resize(GtkWidget *widget, int width, int height, struct from_surface *request)
{
	if (width > 0 && height > 0)
		finish(request, width, height);
}

// on the main thread: fills the window once the widget has a size, else waits for its first resize
static void finish_if_sized(struct from_surface *request)
{
	int width = gtk_widget_get_width(request->widget), height = gtk_widget_get_height(request->widget);
	if (width > 0 && height > 0)
		finish(request, width, height);
	else
		request->wait_handler = g_signal_connect(request->widget, "resize", G_CALLBACK(on_first_resize), request);
}

static gboolean finish_if_sized_source(gpointer data)
{
	finish_if_sized(data);
	return G_SOURCE_REMOVE;
}

// The size may have changed since the calling thread read it.
static gboolean follow_size(gpointer data)
{
	struct window *window = data;
	GtkWidget *widget = window->window.surface_view_widget;
	window->window.resize_handler = g_signal_connect(widget, "resize", G_CALLBACK(on_resize), window);
	int width = gtk_widget_get_width(widget), height = gtk_widget_get_height(widget);
	if (width > 0 && height > 0) {
		g_atomic_int_set(&window->current_width, width);
		g_atomic_int_set(&window->current_height, height);
	}
	ANativeWindow_release(&window->window);
	return G_SOURCE_REMOVE;
}

/* A GL thread may not wait for the main one here when the widget has a size: GLSurfaceView's main
 * thread waits for its GL thread meanwhile. */
static bool finish_without_main_thread(struct window *window)
{
	int width = gtk_widget_get_width(window->window.surface_view_widget);
	int height = gtk_widget_get_height(window->window.surface_view_widget);
	if (width <= 0 || height <= 0 || getenv("ATL_DIRECT_EGL"))
		return false;
	window->window.width = window->current_width = width;
	window->window.height = window->current_height = height;
	ANativeWindow_acquire(&window->window);
	g_idle_add_full(G_PRIORITY_DEFAULT, follow_size, window, NULL);
	return true;
}

/* Returns once the widget has a size. On the main thread it runs the main context meanwhile,
 * re-entrantly: GTK sizes the widget there. */
struct ANativeWindow *ANativeWindow_fromSurface(JNIEnv *env, jobject surface)
{
	GtkWidget *wrapper = _PTR(jc_get_Surface_widget(env, surface));
	if (!wrapper)
		return NULL;
	struct window *window = calloc(1, sizeof(*window));
	window->window.refcount = 1;
	window->window.surface_view_widget = g_object_ref(gtk_widget_get_first_child(wrapper));
	if (g_thread_self() != main_thread_id && finish_without_main_thread(window))
		return &window->window;

	struct from_surface request = {.window = window, .widget = window->window.surface_view_widget};
	g_mutex_init(&request.mutex);
	g_cond_init(&request.cond);
	if (g_thread_self() == main_thread_id) {
		finish_if_sized(&request);
		while (!request.done)
			g_main_context_iteration(NULL, TRUE);
	} else {
		g_main_context_invoke(NULL, finish_if_sized_source, &request);
		g_mutex_lock(&request.mutex);
		while (!request.done)
			g_cond_wait(&request.cond, &request.mutex);
		g_mutex_unlock(&request.mutex);
	}
	g_cond_clear(&request.cond);
	g_mutex_clear(&request.mutex);
	return &window->window;
}

ANativeWindow *ANativeWindow_fromSurfaceTexture(JNIEnv *env, jobject surface_texture)
{
	return NULL;
}

void ANativeWindow_acquire(struct ANativeWindow *native_window)
{
	g_atomic_int_inc(&native_window->refcount);
}

static gboolean free_window(gpointer data)
{
	struct window *window = data;
	g_signal_handler_disconnect(window->window.surface_view_widget, window->window.resize_handler);
	destroy_direct_surface(window);
	g_object_unref(window->window.surface_view_widget);
	free(window);
	return G_SOURCE_REMOVE;
}

void ANativeWindow_release(struct ANativeWindow *native_window)
{
	if (g_atomic_int_dec_and_test(&native_window->refcount))
		main_thread_call(free_window, native_window);
}

int32_t ANativeWindow_getWidth(ANativeWindow *native_window)
{
	return g_atomic_int_get(&((struct window *)native_window)->current_width);
}

int32_t ANativeWindow_getHeight(ANativeWindow *native_window)
{
	return g_atomic_int_get(&((struct window *)native_window)->current_height);
}

// ATL-305: no CPU buffers, format or transform yet
int32_t ANativeWindow_getFormat(ANativeWindow *native_window)
{
	return -1;
}

int32_t ANativeWindow_setBuffersGeometry(ANativeWindow *native_window, int32_t width, int32_t height, int32_t format)
{
	if (width < 0 || height < 0 || !width != !height)
		return -EINVAL;
	if (native_window->egl_window && width) // a native surface has the widget's size
		return -ENOSYS;
	g_atomic_int_set(&native_window->buffer_width, width);
	g_atomic_int_set(&native_window->buffer_height, height);
	return 0; // the EGL config decides the format
}

int32_t ANativeWindow_lock(ANativeWindow *native_window, ANativeWindow_Buffer *out_buffer, ARect *in_out_dirty_bounds)
{
	return -1;
}

int32_t ANativeWindow_unlockAndPost(ANativeWindow *native_window)
{
	return -1;
}

int32_t ANativeWindow_setBuffersTransform(ANativeWindow *native_window, int32_t transform)
{
	return -1;
}

int32_t ANativeWindow_setFrameRate(ANativeWindow *native_window, float frame_rate, int8_t compatibility)
{
	return 0;
}

/* Vulkan: the app asks for Android surfaces; these give it the desktop's. */

static GMutex vk_surfaces_lock;
static GHashTable *vk_surfaces; // VkSurfaceKHR -> struct window *, holding a reference

static struct window *vk_surface_window(VkSurfaceKHR surface)
{
	g_mutex_lock(&vk_surfaces_lock);
	struct window *window = vk_surfaces ? g_hash_table_lookup(vk_surfaces, (gpointer)(uintptr_t)surface) : NULL;
	g_mutex_unlock(&vk_surfaces_lock);
	return window;
}

VkResult bionic_vkCreateInstance(VkInstanceCreateInfo *create_info, const VkAllocationCallbacks *allocator, VkInstance *instance)
{
	GdkDisplay *display = gdk_display_get_default();
	const char *platform = GDK_IS_WAYLAND_DISPLAY(display) ? VK_KHR_WAYLAND_SURFACE_EXTENSION_NAME
	                     : GDK_IS_X11_DISPLAY(display)     ? VK_KHR_XLIB_SURFACE_EXTENSION_NAME
	                                                       : NULL;
	const char **extensions = malloc((create_info->enabledExtensionCount + 2) * sizeof(*extensions));
	uint32_t count = 0;
	bool has_surface = false;
	for (uint32_t i = 0; i < create_info->enabledExtensionCount; i++) {
		const char *name = create_info->ppEnabledExtensionNames[i];
		if (!strcmp(name, VK_KHR_ANDROID_SURFACE_EXTENSION_NAME) || (platform && !strcmp(name, platform)))
			continue;
		has_surface |= !strcmp(name, VK_KHR_SURFACE_EXTENSION_NAME);
		extensions[count++] = name;
	}
	if (!has_surface)
		extensions[count++] = VK_KHR_SURFACE_EXTENSION_NAME;
	if (platform)
		extensions[count++] = platform;

	VkInstanceCreateInfo info = *create_info;
	info.enabledExtensionCount = count;
	info.ppEnabledExtensionNames = extensions;
	VkResult result = vkCreateInstance(&info, allocator, instance);
	free(extensions);
	return result;
}

/* Without ATL_DIRECT_EGL the window has no native surface to give Vulkan (ATL-306). */
VkResult bionic_vkCreateAndroidSurfaceKHR(VkInstance instance, const VkAndroidSurfaceCreateInfoKHR *create_info,
                                          const VkAllocationCallbacks *allocator, VkSurfaceKHR *surface)
{
	struct window *window = (struct window *)create_info->window;
	VkResult result = VK_ERROR_INITIALIZATION_FAILED;
	if (window->window.wayland_surface) {
		PFN_vkCreateWaylandSurfaceKHR create = (PFN_vkCreateWaylandSurfaceKHR)vkGetInstanceProcAddr(instance, "vkCreateWaylandSurfaceKHR");
		VkWaylandSurfaceCreateInfoKHR info = {
			.sType = VK_STRUCTURE_TYPE_WAYLAND_SURFACE_CREATE_INFO_KHR,
			.display = window->window.wayland_display,
			.surface = window->window.wayland_surface,
		};
		if (create)
			result = create(instance, &info, allocator, surface);
	} else if (window->window.x11_display && window->window.egl_window) {
		PFN_vkCreateXlibSurfaceKHR create = (PFN_vkCreateXlibSurfaceKHR)vkGetInstanceProcAddr(instance, "vkCreateXlibSurfaceKHR");
		VkXlibSurfaceCreateInfoKHR info = {
			.sType = VK_STRUCTURE_TYPE_XLIB_SURFACE_CREATE_INFO_KHR,
			.dpy = window->window.x11_display,
			.window = (Window)window->window.egl_window,
		};
		if (create)
			result = create(instance, &info, allocator, surface);
	}
	if (result != VK_SUCCESS)
		return result;
	ANativeWindow_acquire(&window->window);
	g_mutex_lock(&vk_surfaces_lock);
	if (!vk_surfaces)
		vk_surfaces = g_hash_table_new(NULL, NULL);
	g_hash_table_insert(vk_surfaces, (gpointer)(uintptr_t)*surface, window);
	g_mutex_unlock(&vk_surfaces_lock);
	return VK_SUCCESS;
}

void bionic_vkDestroySurfaceKHR(VkInstance instance, VkSurfaceKHR surface, const VkAllocationCallbacks *allocator)
{
	g_mutex_lock(&vk_surfaces_lock);
	struct window *window = vk_surfaces ? g_hash_table_lookup(vk_surfaces, (gpointer)(uintptr_t)surface) : NULL;
	if (window)
		g_hash_table_remove(vk_surfaces, (gpointer)(uintptr_t)surface);
	g_mutex_unlock(&vk_surfaces_lock);
	vkDestroySurfaceKHR(instance, surface, allocator);
	if (window)
		ANativeWindow_release(&window->window);
}

/* As Android reports it: the window's size, and every rotation, which the swapchain then drops */
VkResult bionic_vkGetPhysicalDeviceSurfaceCapabilitiesKHR(VkPhysicalDevice device, VkSurfaceKHR surface,
                                                          VkSurfaceCapabilitiesKHR *capabilities)
{
	VkResult result = vkGetPhysicalDeviceSurfaceCapabilitiesKHR(device, surface, capabilities);
	if (result != VK_SUCCESS)
		return result;
	struct window *window = vk_surface_window(surface);
	if (window) {
		capabilities->currentExtent.width = ANativeWindow_getWidth(&window->window);
		capabilities->currentExtent.height = ANativeWindow_getHeight(&window->window);
	}
	capabilities->supportedTransforms |= VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR | VK_SURFACE_TRANSFORM_ROTATE_90_BIT_KHR |
	                                     VK_SURFACE_TRANSFORM_ROTATE_180_BIT_KHR | VK_SURFACE_TRANSFORM_ROTATE_270_BIT_KHR;
	capabilities->currentTransform = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
	return VK_SUCCESS;
}

VkResult bionic_vkCreateSwapchainKHR(VkDevice device, const VkSwapchainCreateInfoKHR *create_info,
                                     const VkAllocationCallbacks *allocator, VkSwapchainKHR *swapchain)
{
	PFN_vkCreateSwapchainKHR create = (PFN_vkCreateSwapchainKHR)vkGetDeviceProcAddr(device, "vkCreateSwapchainKHR");
	if (!create)
		return VK_ERROR_EXTENSION_NOT_PRESENT;
	VkSwapchainCreateInfoKHR info = *create_info;
	info.preTransform = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
	return create(device, &info, allocator, swapchain);
}

PFN_vkVoidFunction bionic_vkGetDeviceProcAddr(VkDevice device, const char *name)
{
	if (!strcmp(name, "vkCreateSwapchainKHR"))
		return (PFN_vkVoidFunction)bionic_vkCreateSwapchainKHR;
	if (!strcmp(name, "vkGetDeviceProcAddr"))
		return (PFN_vkVoidFunction)bionic_vkGetDeviceProcAddr;
	return vkGetDeviceProcAddr(device, name);
}

PFN_vkVoidFunction bionic_vkGetInstanceProcAddr(VkInstance instance, const char *name)
{
	static const struct {
		const char *name;
		PFN_vkVoidFunction fn;
	} overrides[] = {
		{"vkCreateInstance", (PFN_vkVoidFunction)bionic_vkCreateInstance},
		{"vkCreateAndroidSurfaceKHR", (PFN_vkVoidFunction)bionic_vkCreateAndroidSurfaceKHR},
		{"vkDestroySurfaceKHR", (PFN_vkVoidFunction)bionic_vkDestroySurfaceKHR},
		{"vkGetPhysicalDeviceSurfaceCapabilitiesKHR", (PFN_vkVoidFunction)bionic_vkGetPhysicalDeviceSurfaceCapabilitiesKHR},
		{"vkCreateSwapchainKHR", (PFN_vkVoidFunction)bionic_vkCreateSwapchainKHR},
		{"vkGetDeviceProcAddr", (PFN_vkVoidFunction)bionic_vkGetDeviceProcAddr},
		{"vkGetInstanceProcAddr", (PFN_vkVoidFunction)bionic_vkGetInstanceProcAddr},
	};
	for (size_t i = 0; i < G_N_ELEMENTS(overrides); i++)
		if (!strcmp(name, overrides[i].name))
			return overrides[i].fn;
	return vkGetInstanceProcAddr(instance, name);
}

/* OpenXR: Android's instance and OpenGL ES binding, given to a desktop runtime through the system
 * loader, which is opened only when an app calls in. */

static PFN_xrGetInstanceProcAddr loader_get_instance_proc_addr(void)
{
	static PFN_xrGetInstanceProcAddr get_instance_proc_addr;
	if (!get_instance_proc_addr) {
		void *loader = dlopen("libopenxr_loader.so.1", RTLD_NOW | RTLD_GLOBAL);
		if (loader)
			get_instance_proc_addr = (PFN_xrGetInstanceProcAddr)dlsym(loader, "xrGetInstanceProcAddr");
	}
	return get_instance_proc_addr;
}

// the session's, for functions the runtime gives per instance
static XrInstance session_instance;

static PFN_xrVoidFunction runtime_function(XrInstance instance, const char *name)
{
	PFN_xrGetInstanceProcAddr get = loader_get_instance_proc_addr();
	PFN_xrVoidFunction function = NULL;
	if (get)
		get(instance, name, &function);
	return function;
}

XrResult bionic_xrCreateInstance(XrInstanceCreateInfo *create_info, XrInstance *instance)
{
	PFN_xrCreateInstance create = (PFN_xrCreateInstance)runtime_function(XR_NULL_HANDLE, "xrCreateInstance");
	if (!create)
		return XR_ERROR_RUNTIME_UNAVAILABLE;
	static const char *added[] = {XR_MNDX_EGL_ENABLE_EXTENSION_NAME, XR_EXT_LOCAL_FLOOR_EXTENSION_NAME};
	const char **extensions = malloc((create_info->enabledExtensionCount + G_N_ELEMENTS(added)) * sizeof(*extensions));
	uint32_t count = 0;
	for (uint32_t i = 0; i < create_info->enabledExtensionCount; i++) {
		const char *name = create_info->enabledExtensionNames[i];
		bool skip = !strcmp(name, XR_KHR_ANDROID_CREATE_INSTANCE_EXTENSION_NAME);
		for (size_t j = 0; j < G_N_ELEMENTS(added); j++)
			skip |= !strcmp(name, added[j]);
		if (!skip)
			extensions[count++] = name;
	}
	for (size_t j = 0; j < G_N_ELEMENTS(added); j++)
		extensions[count++] = added[j];

	XrInstanceCreateInfo info = *create_info;
	const XrBaseInStructure *next = info.next;
	if (next && next->type == XR_TYPE_INSTANCE_CREATE_INFO_ANDROID_KHR)
		info.next = next->next;
	info.enabledExtensionCount = count;
	info.enabledExtensionNames = extensions;
	XrResult result = create(&info, instance);
	free(extensions);
	return result;
}

XrResult bionic_xrCreateSession(XrInstance instance, XrSessionCreateInfo *create_info, XrSession *session)
{
	PFN_xrCreateSession create = (PFN_xrCreateSession)runtime_function(instance, "xrCreateSession");
	if (!create)
		return XR_ERROR_FUNCTION_UNSUPPORTED;
	session_instance = instance;
	XrSessionCreateInfo info = *create_info;
	const XrGraphicsBindingOpenGLESAndroidKHR *gles = info.next;
	XrGraphicsBindingEGLMNDX egl;
	if (gles && gles->type == XR_TYPE_GRAPHICS_BINDING_OPENGL_ES_ANDROID_KHR) {
		egl = (XrGraphicsBindingEGLMNDX){
			.type = XR_TYPE_GRAPHICS_BINDING_EGL_MNDX,
			.next = gles->next,
			.getProcAddress = (PFN_xrEglGetProcAddressMNDX)eglGetProcAddress,
			.display = gles->display,
			.config = gles->config,
			.context = gles->context,
		};
		info.next = &egl;
	}
	return create(instance, &info, session);
}

// a type the runtime lacks (a vendor one, say) is made as LOCAL_FLOOR_EXT
XrResult bionic_xrCreateReferenceSpace(XrSession session, const XrReferenceSpaceCreateInfo *create_info, XrSpace *space)
{
	PFN_xrCreateReferenceSpace create = (PFN_xrCreateReferenceSpace)runtime_function(session_instance, "xrCreateReferenceSpace");
	if (!create)
		return XR_ERROR_FUNCTION_UNSUPPORTED;
	XrResult result = create(session, create_info, space);
	if (result != XR_ERROR_REFERENCE_SPACE_UNSUPPORTED)
		return result;
	XrReferenceSpaceCreateInfo info = *create_info;
	info.referenceSpaceType = XR_REFERENCE_SPACE_TYPE_LOCAL_FLOOR_EXT;
	return create(session, &info, space);
}

XrResult bionic_xrGetInstanceProperties(XrInstance instance, XrInstanceProperties *properties)
{
	PFN_xrGetInstanceProperties get = (PFN_xrGetInstanceProperties)runtime_function(instance, "xrGetInstanceProperties");
	if (!get)
		return XR_ERROR_FUNCTION_UNSUPPORTED;
	XrResult result = get(instance, properties);
	if (XR_SUCCEEDED(result)) {
		size_t len = strlen(properties->runtimeName);
		g_strlcpy(properties->runtimeName + len, " (through ATL)", XR_MAX_RUNTIME_NAME_SIZE - len);
	}
	return result;
}

static XrResult initialize_loader(const void *loader_init_info)
{
	return XR_SUCCESS;
}

XrResult bionic_xrGetInstanceProcAddr(XrInstance instance, const char *name, PFN_xrVoidFunction *function)
{
	static const struct {
		const char *name;
		PFN_xrVoidFunction fn;
	} overrides[] = {
		{"xrCreateInstance", (PFN_xrVoidFunction)bionic_xrCreateInstance},
		{"xrCreateSession", (PFN_xrVoidFunction)bionic_xrCreateSession},
		{"xrCreateReferenceSpace", (PFN_xrVoidFunction)bionic_xrCreateReferenceSpace},
		{"xrGetInstanceProperties", (PFN_xrVoidFunction)bionic_xrGetInstanceProperties},
		{"xrInitializeLoaderKHR", (PFN_xrVoidFunction)initialize_loader},
	};
	for (size_t i = 0; i < G_N_ELEMENTS(overrides); i++) {
		if (!strcmp(name, overrides[i].name)) {
			*function = overrides[i].fn;
			return XR_SUCCESS;
		}
	}
	PFN_xrGetInstanceProcAddr get = loader_get_instance_proc_addr();
	if (!get) {
		*function = NULL;
		return XR_ERROR_RUNTIME_UNAVAILABLE;
	}
	return get(instance, name, function);
}
