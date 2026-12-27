/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>
#include <stdio.h>

#include "../defines.h"
#include "src/backends/gfx/gsk/canvas.h"

#include "../generated_headers/android_view_RenderNode.h"

JNIEXPORT jlong JNICALL Java_android_view_RenderNode_native_1newRecording(JNIEnv *env, jclass this_class)
{
	return _INTPTR(gfx_canvas_new());
}

JNIEXPORT void JNICALL Java_android_view_RenderNode_native_1freeRecording(JNIEnv *env, jclass this_class, jlong canvas)
{
	if (canvas)
		gfx_canvas_free(_PTR(canvas));
}

#define CHILD_FORMAT "atl-child %d"

// a debug node: GTK keeps it, and its message, whatever is around it
JNIEXPORT void JNICALL Java_android_view_RenderNode_native_1appendChild(JNIEnv *env, jclass this_class, jlong canvas, jint index)
{
	graphene_rect_t bounds = gsk_everywhere(GTK_SNAPSHOT(_PTR(canvas)));
	GskRenderNode *everywhere = gsk_color_node_new(&(GdkRGBA){0, 0, 0, 1}, &bounds);
	GskRenderNode *placeholder = gsk_debug_node_new(everywhere, g_strdup_printf(CHILD_FORMAT, index));
	gtk_snapshot_append_node(GTK_SNAPSHOT(_PTR(canvas)), placeholder);
	gsk_render_node_unref(placeholder);
	gsk_render_node_unref(everywhere);
}

JNIEXPORT jlong JNICALL Java_android_view_RenderNode_native_1endRecording(JNIEnv *env, jclass this_class, jlong canvas)
{
	return _INTPTR(gsk_canvas_free_to_node(_PTR(canvas)));
}

struct children {
	const jlong *nodes;
	jsize n;
};

static GskRenderNode *swap_placeholder(GskRenderReplay *replay, GskRenderNode *node, gpointer data)
{
	const struct children *children = data;
	int index;
	if (gsk_render_node_get_node_type(node) == GSK_DEBUG_NODE
	    && sscanf(gsk_debug_node_get_message(node), CHILD_FORMAT, &index) == 1 && index >= 0 && index < children->n)
		return gsk_render_node_ref(_PTR(children->nodes[index]));
	return gsk_render_replay_default(replay, node);
}

static GskRenderNode *with_children(GskRenderNode *content, const struct children *children)
{
	if (!children->n)
		return gsk_render_node_ref(content);
	GskRenderReplay *replay = gsk_render_replay_new();
	gsk_render_replay_set_node_filter(replay, swap_placeholder, (gpointer)children, NULL);
	GskRenderNode *node = gsk_render_replay_filter_node(replay, content);
	gsk_render_replay_free(replay);
	return node;
}

JNIEXPORT jlong JNICALL Java_android_view_RenderNode_native_1build(JNIEnv *env, jclass this_class, jlong content, jlongArray child_nodes, jlong matrix, jfloat alpha,
                                                                  jboolean clip_bounds, jint width, jint height,
                                                                  jboolean clip_outline, jint left, jint top, jint right, jint bottom, jfloat radius)
{
	jlong *nodes = (*env)->GetLongArrayElements(env, child_nodes, NULL);
	if (!nodes)
		return 0;
	struct gfx_canvas *canvas = gfx_canvas_new();
	GtkSnapshot *snapshot = GTK_SNAPSHOT(canvas);
	GskRenderNode *node = content ? with_children(_PTR(content), &(struct children){nodes, (*env)->GetArrayLength(env, child_nodes)}) : NULL;
	(*env)->ReleaseLongArrayElements(env, child_nodes, nodes, JNI_ABORT);
	if (node) {
		gfx_canvas_concat(canvas, _PTR(matrix));
		if (alpha < 1)
			gtk_snapshot_push_opacity(snapshot, alpha);
		if (clip_bounds)
			gtk_snapshot_push_clip(snapshot, &GRAPHENE_RECT_INIT(0, 0, width, height));
		if (clip_outline) {
			GskRoundedRect outline;
			gsk_rounded_rect_init_from_rect(&outline, &GRAPHENE_RECT_INIT(left, top, right - left, bottom - top), radius);
			gtk_snapshot_push_rounded_clip(snapshot, gsk_rounded_rect_normalize(&outline));
		}
		gtk_snapshot_append_node(snapshot, node);
		for (int pushes = (alpha < 1) + !!clip_bounds + !!clip_outline; pushes; pushes--)
			gtk_snapshot_pop(snapshot);
		gsk_render_node_unref(node);
	}
	return _INTPTR(gsk_canvas_free_to_node(canvas));
}

JNIEXPORT void JNICALL Java_android_view_RenderNode_native_1freeNode(JNIEnv *env, jclass this_class, jlong node)
{
	if (node)
		gsk_render_node_unref(_PTR(node));
}
