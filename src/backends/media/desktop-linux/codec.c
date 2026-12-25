/* SPDX-License-Identifier: MIT */
#include <libavcodec/avcodec.h>
#include <libavutil/channel_layout.h>
#include <libswresample/swresample.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/slots/media.h"

#define N_TYPES (sizeof(known) / sizeof(*known))

// the video ones are for MediaCodec's own natives, which open a decoder by its name
static const struct {
	enum AVCodecID id;
	const char *mime;
} known[] = {
	{AV_CODEC_ID_AAC, "audio/mp4a-latm"},
	{AV_CODEC_ID_MP3, "audio/mpeg"},
	{AV_CODEC_ID_OPUS, "audio/opus"},
	{AV_CODEC_ID_FLAC, "audio/flac"},
	{AV_CODEC_ID_H264, "video/avc"},
	{AV_CODEC_ID_VP8, "video/x-vnd.on2.vp8"},
	{AV_CODEC_ID_VP9, "video/x-vnd.on2.vp9"},
};

struct media_codec {
	AVCodecContext *context;
	AVPacket *packet;
	AVFrame *frame;

	SwrContext *convert; // from the shape below to 16-bit; NULL before the first frame
	enum AVSampleFormat format;
	AVChannelLayout layout;

	// the last frame as 16-bit, given from at on
	int16_t *pcm;
	size_t pcm_samples; // pcm's room
	int frames, at;
	int rate, channels;
	int64_t pts_us; // of the frame at at
};

static struct media_codec_type types[N_TYPES];
static int n_types;

static void find_types(void)
{
	for (size_t i = 0; i < N_TYPES; i++) {
		const AVCodec *codec = avcodec_find_decoder(known[i].id);
		if (codec)
			types[n_types++] = (struct media_codec_type){codec->name, known[i].mime};
	}
}

int media_codec_types(const struct media_codec_type **list)
{
	static pthread_once_t once = PTHREAD_ONCE_INIT;
	pthread_once(&once, find_types);
	*list = types;
	return n_types;
}

static void log_error(const char *what, int error)
{
	char text[AV_ERROR_MAX_STRING_SIZE];
	fprintf(stderr, "media: desktop-linux codec %s: %s\n", what, av_make_error_string(text, sizeof(text), error));
}

static const AVCodec *find(const char *mime)
{
	for (size_t i = 0; i < N_TYPES; i++)
		if (!strcmp(known[i].mime, mime) && !strncmp(mime, "audio/", 6))
			return avcodec_find_decoder(known[i].id);
	return NULL;
}

struct media_codec *media_codec_open(const char *mime, int rate, int channels, const void *csd, size_t size)
{
	const AVCodec *decoder = find(mime);
	if (!decoder)
		return NULL;
	struct media_codec *codec = calloc(1, sizeof(*codec));
	if (!codec || !(codec->context = avcodec_alloc_context3(decoder)) || !(codec->packet = av_packet_alloc()) || !(codec->frame = av_frame_alloc()))
		abort();
	AVCodecContext *context = codec->context;
	context->sample_rate = rate;
	av_channel_layout_default(&context->ch_layout, channels);
	context->pkt_timebase = (AVRational){1, 1000000};
	context->thread_count = 1; // frame threads would hold frames back
	if (size) {
		context->extradata = av_mallocz(size + AV_INPUT_BUFFER_PADDING_SIZE);
		if (!context->extradata)
			abort();
		memcpy(context->extradata, csd, size);
		context->extradata_size = (int)size;
		// OpusHead's pre-skip: some FFmpeg versions take it off, at the first packet only
		if (decoder->id == AV_CODEC_ID_OPUS && size >= 12)
			context->extradata[10] = context->extradata[11] = 0;
	}
	int error = avcodec_open2(context, decoder, NULL);
	if (error < 0) {
		log_error("open", error);
		media_codec_close(codec);
		return NULL;
	}
	return codec;
}

enum media_codec_result media_codec_send(struct media_codec *codec, const void *packet, size_t size, int64_t pts_us)
{
	if (!size)
		return MEDIA_CODEC_OK; // FFmpeg takes an empty packet for the end
	if (av_new_packet(codec->packet, (int)size) < 0)
		abort();
	memcpy(codec->packet->data, packet, size);
	codec->packet->pts = codec->packet->dts = pts_us;
	int error = avcodec_send_packet(codec->context, codec->packet);
	av_packet_unref(codec->packet);
	if (error == AVERROR(EAGAIN))
		return MEDIA_CODEC_WAIT;
	if (error < 0) {
		log_error("send", error);
		return MEDIA_CODEC_FAILED;
	}
	return MEDIA_CODEC_OK;
}

// frame as 16-bit into pcm; false: a shape Android has no format for
static bool take_frame(struct media_codec *codec)
{
	AVFrame *frame = codec->frame;
	int channels = frame->ch_layout.nb_channels;
	if (channels < 1 || channels > MEDIA_MAX_CHANNELS || frame->sample_rate < 1)
		return false;
	if (!codec->convert || codec->format != frame->format || av_channel_layout_compare(&codec->layout, &frame->ch_layout)) {
		swr_free(&codec->convert);
		// the same rate at both ends: every frame comes out at once
		if (swr_alloc_set_opts2(&codec->convert, &frame->ch_layout, AV_SAMPLE_FMT_S16, 48000, &frame->ch_layout, frame->format, 48000, 0, NULL) < 0
		    || swr_init(codec->convert) < 0) {
			swr_free(&codec->convert);
			return false;
		}
		codec->format = frame->format;
		if (av_channel_layout_copy(&codec->layout, &frame->ch_layout) < 0)
			abort();
	}
	size_t samples = (size_t)frame->nb_samples * channels;
	if (samples > codec->pcm_samples) {
		free(codec->pcm);
		codec->pcm = malloc(samples * sizeof(*codec->pcm));
		if (!codec->pcm)
			abort();
		codec->pcm_samples = samples;
	}
	uint8_t *out = (uint8_t *)codec->pcm;
	if (swr_convert(codec->convert, &out, frame->nb_samples, (const uint8_t **)frame->extended_data, frame->nb_samples) != frame->nb_samples)
		return false;
	if (frame->pts != AV_NOPTS_VALUE)
		codec->pts_us = frame->pts;
	codec->frames = frame->nb_samples;
	codec->at = 0;
	codec->rate = frame->sample_rate;
	codec->channels = channels;
	return true;
}

enum media_codec_result media_codec_receive(struct media_codec *codec, int16_t *pcm, size_t capacity, struct media_codec_frames *frames)
{
	while (codec->at == codec->frames) {
		int error = avcodec_receive_frame(codec->context, codec->frame);
		if (error == AVERROR(EAGAIN))
			return MEDIA_CODEC_WAIT;
		if (error == AVERROR_EOF)
			return MEDIA_CODEC_END;
		if (error < 0) {
			log_error("receive", error);
			return MEDIA_CODEC_FAILED;
		}
		bool taken = take_frame(codec);
		av_frame_unref(codec->frame);
		if (!taken)
			return MEDIA_CODEC_FAILED;
	}
	size_t room = capacity / (codec->channels * sizeof(*pcm));
	int left = codec->frames - codec->at, count = room < (size_t)left ? (int)room : left;
	memcpy(pcm, codec->pcm + (size_t)codec->at * codec->channels, (size_t)count * codec->channels * sizeof(*pcm));
	*frames = (struct media_codec_frames){count, codec->pts_us, codec->rate, codec->channels};
	codec->at += count;
	codec->pts_us += av_rescale(count, 1000000, codec->rate);
	return MEDIA_CODEC_OK;
}

void media_codec_drain(struct media_codec *codec)
{
	avcodec_send_packet(codec->context, NULL);
}

void media_codec_flush(struct media_codec *codec)
{
	avcodec_flush_buffers(codec->context);
	codec->frames = codec->at = 0;
}

void media_codec_close(struct media_codec *codec)
{
	avcodec_free_context(&codec->context);
	av_packet_free(&codec->packet);
	av_frame_free(&codec->frame);
	swr_free(&codec->convert);
	av_channel_layout_uninit(&codec->layout);
	free(codec->pcm);
	free(codec);
}
