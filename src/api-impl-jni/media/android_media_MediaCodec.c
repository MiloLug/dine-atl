/* SPDX-License-Identifier: MIT */
#include <drm_fourcc.h>
#include <gtk/gtk.h>
#include <libavcodec/avcodec.h>
#include <libavutil/cpu.h>
#include <libavutil/hwcontext.h>
#include <libavutil/hwcontext_drm.h>
#include <libswscale/swscale.h>
#include <stdatomic.h>
#include <string.h>

#include "../defines.h"
#include "../generated_headers/android_media_MediaCodec.h"
#include "../util.h"
#include "../widgets/android_view_SurfaceView.h"
#include "codec_data.h"
#include "jni_calls.h"

#define MAX_THREADS 4
#define EXTRA_HW_FRAMES 10   // Java's 4 outputs, and what waits for its time or shows
#define OUTPUT_SIZE (int)sizeof(AVFrame *) // what an output buffer holds

/* Where a codec's frames show, shared with the frames that wait: the codec and the window may go first. */
struct screen {
	atomic_int refs;
	GtkWidget *widget;      // the SurfaceView's; its last unref is GTK's thread's
	atomic_bool no_dmabufs; // GTK or the driver refused one
};

struct codec {
	const AVCodec *av_codec;
	AVCodecContext *context;
	int error; // the open's; the calls that move data return it
	struct codec_data csd;
	bool csd_due; // goes in front of the next packet taken
	struct screen *screen;
	struct SwsContext *scaler;
};

// one frame on its way to the screen; frame or texture
struct shot {
	struct screen *screen;
	AVFrame *frame; // a hardware one
	GdkTexture *texture;
};

static gboolean drop_screen(gpointer data)
{
	struct screen *screen = data;
	g_object_unref(screen->widget);
	g_free(screen);
	return G_SOURCE_REMOVE;
}

static void screen_unref(struct screen *screen)
{
	if (atomic_fetch_sub(&screen->refs, 1) == 1)
		g_idle_add(drop_screen, screen);
}

static struct codec *get(jlong handle)
{
	return _PTR(handle);
}

static void set_colors(struct SwsContext *scaler, const AVFrame *frame)
{
	int space = frame->colorspace;
	if (space == AVCOL_SPC_UNSPECIFIED || space == AVCOL_SPC_RGB)
		space = frame->height >= 720 ? AVCOL_SPC_BT709 : AVCOL_SPC_SMPTE170M;
	const int *to = sws_getCoefficients(SWS_CS_DEFAULT);
	sws_setColorspaceDetails(scaler, sws_getCoefficients(space), frame->color_range == AVCOL_RANGE_JPEG, to, 1, 0, 1 << 16, 1 << 16);
}

// NULL: it can't be converted
static GdkTexture *picture(struct SwsContext **scaler, const AVFrame *frame)
{
	int width = frame->width, height = frame->height;
	if (width <= 0 || height <= 0 || width > INT_MAX / 8)
		return NULL;
	*scaler = sws_getCachedContext(*scaler, width, height, frame->format, width, height, AV_PIX_FMT_RGB0, SWS_BILINEAR, NULL, NULL, NULL);
	if (!*scaler)
		return NULL;
	set_colors(*scaler, frame);

	int stride = FFALIGN(width * 4, 64);
	size_t size = (size_t)stride * height;
	uint8_t *pixels = av_malloc(size);
	if (!pixels)
		return NULL;
	if (sws_scale(*scaler, (const uint8_t *const *)frame->data, frame->linesize, 0, height, &pixels, &stride) != height) {
		av_free(pixels);
		return NULL;
	}
	GBytes *bytes = g_bytes_new_with_free_func(pixels, size, av_free, pixels);
	GdkTexture *texture = gdk_memory_texture_new(width, height, GDK_MEMORY_R8G8B8X8, bytes, stride);
	g_bytes_unref(bytes);
	return texture;
}

// of a hardware frame, by a copy
static GdkTexture *copied_picture(struct SwsContext **scaler, const AVFrame *frame)
{
	GdkTexture *texture = NULL;
	AVFrame *copy = av_frame_alloc();
	if (copy && av_hwframe_transfer_data(copy, frame, 0) >= 0 && av_frame_copy_props(copy, frame) >= 0)
		texture = picture(scaler, copy);
	av_frame_free(&copy);
	return texture;
}

// one for all planes, where the driver exports each as a layer of its own; 0: unknown
static uint32_t whole_fourcc(const AVFrame *frame, const AVDRMFrameDescriptor *drm)
{
	if (drm->nb_layers == 1)
		return drm->layers[0].format;
	if (!frame->hw_frames_ctx)
		return 0;
	switch (((AVHWFramesContext *)frame->hw_frames_ctx->data)->sw_format) {
		case AV_PIX_FMT_NV12:
			return DRM_FORMAT_NV12;
		case AV_PIX_FMT_P010:
			return DRM_FORMAT_P010;
		case AV_PIX_FMT_P012:
			return DRM_FORMAT_P012;
		case AV_PIX_FMT_P016:
			return DRM_FORMAT_P016;
		case AV_PIX_FMT_YUV420P:
			return DRM_FORMAT_YUV420;
		default:
			return 0;
	}
}

static void describe_colors(GdkDmabufTextureBuilder *builder, const AVFrame *frame)
{
	int space = frame->colorspace;
	if (space == AVCOL_SPC_UNSPECIFIED)
		space = frame->height >= 720 ? AVCOL_SPC_BT709 : AVCOL_SPC_SMPTE170M;
	GdkCicpParams *cicp = gdk_cicp_params_new();
	gdk_cicp_params_set_color_primaries(cicp, AVCOL_PRI_BT709);
	gdk_cicp_params_set_transfer_function(cicp, AVCOL_TRC_IEC61966_2_1);
	gdk_cicp_params_set_matrix_coefficients(cicp, space);
	gdk_cicp_params_set_range(cicp, frame->color_range == AVCOL_RANGE_JPEG ? GDK_CICP_RANGE_FULL : GDK_CICP_RANGE_NARROW);
	GdkColorState *colors = gdk_cicp_params_build_color_state(cicp, NULL);
	if (colors) { // else GTK goes by the format
		gdk_dmabuf_texture_builder_set_color_state(builder, colors);
		gdk_color_state_unref(colors);
	}
	g_object_unref(cicp);
}

static void free_frame(gpointer frame)
{
	av_frame_free((AVFrame **)&frame);
}

// over the hardware frame's own memory; NULL: the driver or GTK refuses. GTK's thread only.
static GdkTexture *dmabuf_picture(GdkDisplay *display, const AVFrame *frame)
{
	AVFrame *mapped = av_frame_alloc(); // holds the hardware frame
	if (!mapped)
		return NULL;
	mapped->format = AV_PIX_FMT_DRM_PRIME;
	int result = frame->format == AV_PIX_FMT_DRM_PRIME ? av_frame_ref(mapped, frame) : av_hwframe_map(mapped, frame, AV_HWFRAME_MAP_READ);
	if (result < 0) {
		av_frame_free(&mapped);
		return NULL;
	}
	const AVDRMFrameDescriptor *drm = (const AVDRMFrameDescriptor *)mapped->data[0];
	uint32_t fourcc = whole_fourcc(frame, drm);
	GdkDmabufTextureBuilder *builder = gdk_dmabuf_texture_builder_new();
	gdk_dmabuf_texture_builder_set_display(builder, display);
	gdk_dmabuf_texture_builder_set_width(builder, frame->width);
	gdk_dmabuf_texture_builder_set_height(builder, frame->height);
	gdk_dmabuf_texture_builder_set_fourcc(builder, fourcc);
	gdk_dmabuf_texture_builder_set_modifier(builder, drm->objects[0].format_modifier);
	unsigned planes = 0;
	for (int l = 0; l < drm->nb_layers; l++) {
		for (int p = 0; p < drm->layers[l].nb_planes && planes < AV_DRM_MAX_PLANES; p++, planes++) {
			const AVDRMPlaneDescriptor *plane = &drm->layers[l].planes[p];
			gdk_dmabuf_texture_builder_set_fd(builder, planes, drm->objects[plane->object_index].fd);
			gdk_dmabuf_texture_builder_set_offset(builder, planes, plane->offset);
			gdk_dmabuf_texture_builder_set_stride(builder, planes, plane->pitch);
		}
	}
	gdk_dmabuf_texture_builder_set_n_planes(builder, planes);
	describe_colors(builder, frame);

	GError *error = NULL;
	GdkTexture *texture = fourcc && planes ? gdk_dmabuf_texture_builder_build(builder, free_frame, mapped, &error) : NULL;
	if (!texture)
		av_frame_free(&mapped);
	if (error)
		g_debug("MediaCodec: no dmabuf texture: %s", error->message);
	g_clear_error(&error);
	g_object_unref(builder);
	return texture;
}

static gboolean show(gpointer data)
{
	struct shot *shot = data;
	struct screen *screen = shot->screen;
	GtkWidget *view = gtk_widget_get_first_child(screen->widget); // none once the widget is disposed
	if (!view)
		return G_SOURCE_REMOVE;
	if (shot->frame) {
		shot->texture = dmabuf_picture(gtk_widget_get_display(view), shot->frame);
		if (!shot->texture) {
			struct SwsContext *scaler = NULL;
			if (!atomic_exchange(&screen->no_dmabufs, true))
				fprintf(stderr, "MediaCodec: a hardware frame can't be shown as it is; frames are copied\n");
			shot->texture = copied_picture(&scaler, shot->frame);
			sws_freeContext(scaler);
		}
	}
	if (shot->texture)
		surface_view_widget_set_texture(SURFACE_VIEW_WIDGET(view), g_steal_pointer(&shot->texture), FALSE);
	return G_SOURCE_REMOVE;
}

static void free_shot(gpointer data)
{
	struct shot *shot = data;
	av_frame_free(&shot->frame);
	g_clear_object(&shot->texture);
	screen_unref(shot->screen);
	g_free(shot);
}

static gboolean dispatch(GSource *source, GSourceFunc callback, gpointer data)
{
	return callback(data);
}

// at time_ns on CLOCK_MONOTONIC, which is GLib's too; takes frame and texture
static void show_at(struct screen *screen, AVFrame *frame, GdkTexture *texture, int64_t time_ns)
{
	static GSourceFuncs funcs = {.dispatch = dispatch};
	struct shot *shot = g_new0(struct shot, 1);
	atomic_fetch_add(&screen->refs, 1);
	*shot = (struct shot){.screen = screen, .frame = frame, .texture = texture};
	GSource *source = g_source_new(&funcs, sizeof(GSource));
	g_source_set_callback(source, show, shot, free_shot);
	g_source_set_ready_time(source, MAX(time_ns, 0) / 1000);
	g_source_attach(source, NULL);
	g_source_unref(source);
}

JNIEXPORT jlong JNICALL Java_android_media_MediaCodec_native_1constructor(JNIEnv *env, jobject this, jstring name)
{
	const char *chars = (*env)->GetStringUTFChars(env, name, NULL);
	const AVCodec *av_codec = chars ? avcodec_find_decoder_by_name(chars) : NULL;
	if (chars)
		(*env)->ReleaseStringUTFChars(env, name, chars);
	if (!av_codec || av_codec->type != AVMEDIA_TYPE_VIDEO)
		return 0;
	struct codec *codec = g_new0(struct codec, 1);
	codec->av_codec = av_codec;
	codec->error = AVERROR(EINVAL); // not started
	codec->context = avcodec_alloc_context3(av_codec);
	if (!codec->context) {
		g_free(codec);
		return 0;
	}
	return _INTPTR(codec);
}

static void append_csd(JNIEnv *env, struct codec_data *csd, jobject buffer)
{
	if (!buffer)
		return;
	jarray array_ref;
	jbyte *array;
	int size = get_nio_buffer_size(env, buffer);
	const void *bytes = get_nio_buffer(env, buffer, &array_ref, &array);
	if (bytes)
		codec_data_append(csd, bytes, size);
	release_nio_buffer(env, array_ref, array);
	clear_app_exception(env); // a read-only buffer's: the constructor in Java must get through
}

JNIEXPORT void JNICALL Java_android_media_MediaCodec_native_1configure_1video(JNIEnv *env, jobject this, jlong handle, jobject csd0, jobject csd1, jobject surface)
{
	struct codec *codec = get(handle);
	if (codec->av_codec->id != AV_CODEC_ID_VP9) { // its CodecPrivate is not of the stream
		append_csd(env, &codec->csd, csd0);
		append_csd(env, &codec->csd, csd1);
	}
	codec->csd_due = codec->csd.size;
	struct screen *screen = g_new0(struct screen, 1);
	screen->refs = 1;
	screen->widget = g_object_ref(_PTR(jc_get_Surface_widget(env, surface)));
	codec->screen = screen;
}

// of the first kind that has a device here and frames GTK can take; else software decodes
static void open_hardware(struct codec *codec)
{
	const AVCodecHWConfig *config;
	for (int i = 0; (config = avcodec_get_hw_config(codec->av_codec, i)); i++) {
		if (!(config->methods & AV_CODEC_HW_CONFIG_METHOD_HW_DEVICE_CTX))
			continue;
		if (config->device_type != AV_HWDEVICE_TYPE_VAAPI && config->device_type != AV_HWDEVICE_TYPE_DRM)
			continue;
		if (av_hwdevice_ctx_create(&codec->context->hw_device_ctx, config->device_type, NULL, NULL, 0) >= 0) {
			codec->context->extra_hw_frames = EXTRA_HW_FRAMES;
			return;
		}
	}
}

JNIEXPORT void JNICALL Java_android_media_MediaCodec_native_1start(JNIEnv *env, jobject this, jlong handle)
{
	struct codec *codec = get(handle);
	codec->context->pkt_timebase = (AVRational){1, 1000000};
	codec->context->thread_count = MIN(av_cpu_count(), MAX_THREADS);
	codec->context->thread_type = FF_THREAD_SLICE; // each frame thread would hold a frame back
	open_hardware(codec);
	codec->error = avcodec_open2(codec->context, codec->av_codec, NULL);
	if (codec->error == AVERROR(EAGAIN) || codec->error == AVERROR_EOF)
		codec->error = AVERROR_UNKNOWN; // Java takes those two for a decoder that works
	if (codec->error < 0)
		fprintf(stderr, "MediaCodec: %s didn't open: %s\n", codec->av_codec->name, av_err2str(codec->error));
	else
		codec->error = 0;
}

// the codec data in front of the bytes, when it is due
static int fill_packet(JNIEnv *env, struct codec *codec, AVPacket *packet, jobject buffer)
{
	size_t csd = codec->csd_due ? codec->csd.size : 0;
	int size = get_nio_buffer_size(env, buffer);
	int result = av_new_packet(packet, csd + size);
	if (result < 0)
		return result;
	if (csd)
		memcpy(packet->data, codec->csd.bytes, csd);
	jarray array_ref;
	jbyte *array;
	const void *bytes = get_nio_buffer(env, buffer, &array_ref, &array);
	if (bytes)
		memcpy(packet->data + csd, bytes, size);
	release_nio_buffer(env, array_ref, array);
	return bytes ? 0 : AVERROR(EINVAL);
}

JNIEXPORT jint JNICALL Java_android_media_MediaCodec_native_1queueInputBuffer(JNIEnv *env, jobject this, jlong handle, jobject buffer, jlong time_us)
{
	struct codec *codec = get(handle);
	if (codec->error)
		return codec->error;
	if (!buffer)
		return avcodec_send_packet(codec->context, NULL);

	AVPacket *packet = av_packet_alloc();
	if (!packet)
		return AVERROR(ENOMEM);
	int result = fill_packet(env, codec, packet, buffer);
	if (result >= 0) {
		packet->pts = time_us;
		result = avcodec_send_packet(codec->context, packet);
		if (result != AVERROR(EAGAIN))
			codec->csd_due = false;
	}
	av_packet_free(&packet);
	return result;
}

JNIEXPORT jint JNICALL Java_android_media_MediaCodec_native_1dequeueOutputBuffer(JNIEnv *env, jobject this, jlong handle, jobject buffer, jobject info)
{
	struct codec *codec = get(handle);
	if (codec->error)
		return codec->error;
	AVFrame *frame = av_frame_alloc();
	if (!frame)
		return AVERROR(ENOMEM);
	int result = avcodec_receive_frame(codec->context, frame);
	if (result < 0) {
		av_frame_free(&frame);
		return result;
	}
	memcpy((*env)->GetDirectBufferAddress(env, buffer), &frame, OUTPUT_SIZE);
	jc_set_MediaCodec_BufferInfo_flags(env, info, 0);
	jc_set_MediaCodec_BufferInfo_offset(env, info, 0);
	jc_set_MediaCodec_BufferInfo_size(env, info, OUTPUT_SIZE);
	jc_set_MediaCodec_BufferInfo_presentationTimeUs(env, info, frame->pts != AV_NOPTS_VALUE ? frame->pts : 0);
	return 0;
}

JNIEXPORT void JNICALL Java_android_media_MediaCodec_native_1releaseOutputBuffer(JNIEnv *env, jobject this, jlong handle, jobject buffer, jboolean render, jlong time_ns)
{
	struct codec *codec = get(handle);
	void *address = (*env)->GetDirectBufferAddress(env, buffer);
	AVFrame *frame;
	memcpy(&frame, address, OUTPUT_SIZE);
	memset(address, 0, OUTPUT_SIZE);
	if (!frame)
		return;
	if (!render) {
		av_frame_free(&frame);
		return;
	}
	bool hardware = frame->hw_frames_ctx || frame->format == AV_PIX_FMT_DRM_PRIME;
	if (hardware && !atomic_load(&codec->screen->no_dmabufs)) {
		show_at(codec->screen, frame, NULL, time_ns);
		return;
	}
	GdkTexture *texture = hardware ? copied_picture(&codec->scaler, frame) : picture(&codec->scaler, frame);
	av_frame_free(&frame);
	if (texture)
		show_at(codec->screen, NULL, texture, time_ns);
}

JNIEXPORT void JNICALL Java_android_media_MediaCodec_native_1flush(JNIEnv *env, jobject this, jlong handle)
{
	struct codec *codec = get(handle);
	if (codec->error)
		return;
	avcodec_flush_buffers(codec->context);
	codec->csd_due = codec->csd.size;
}

JNIEXPORT void JNICALL Java_android_media_MediaCodec_native_1release(JNIEnv *env, jobject this, jlong handle)
{
	struct codec *codec = get(handle);
	avcodec_free_context(&codec->context);
	sws_freeContext(codec->scaler);
	free(codec->csd.bytes);
	if (codec->screen)
		screen_unref(codec->screen);
	g_free(codec);
}
