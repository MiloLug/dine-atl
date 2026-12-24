#include <errno.h>
#include <fcntl.h>
#include <libavformat/avformat.h>
#include <libavutil/avstring.h>
#include <libavutil/common.h>
#include <libavutil/intfloat.h>
#include <libavutil/intreadwrite.h>
#include <libavutil/mathematics.h>
#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "src/slots/media.h"

// AOSP's extractors; the others (playlists, concat) would open further files and URLs
#define FORMATS "aac,ac3,amr,eac3,flac,matroska,mov,mp3,mpeg,mpegts,ogg,wav"

static const uint8_t START_CODE[] = {0, 0, 0, 1};

static const struct {
	enum AVCodecID id;
	const char *mime;
	int pcm_bytes, pcm_high; // audio/raw: a sample's bytes, and which one is the highest
} known[] = {
	{AV_CODEC_ID_AAC, "audio/mp4a-latm"},
	{AV_CODEC_ID_MP3, "audio/mpeg"},
	{AV_CODEC_ID_OPUS, "audio/opus"},
	{AV_CODEC_ID_VORBIS, "audio/vorbis"},
	{AV_CODEC_ID_FLAC, "audio/flac"},
	{AV_CODEC_ID_AMR_NB, "audio/3gpp"},
	{AV_CODEC_ID_AMR_WB, "audio/amr-wb"},
	{AV_CODEC_ID_AC3, "audio/ac3"},
	{AV_CODEC_ID_EAC3, "audio/eac3"},
	{AV_CODEC_ID_PCM_ALAW, "audio/g711-alaw"},
	{AV_CODEC_ID_PCM_MULAW, "audio/g711-mlaw"},
	{AV_CODEC_ID_PCM_U8, "audio/raw", 1, 0},
	{AV_CODEC_ID_PCM_S16LE, "audio/raw", 2, 1},
	{AV_CODEC_ID_PCM_S16BE, "audio/raw", 2, 0},
	{AV_CODEC_ID_PCM_S24LE, "audio/raw", 3, 2},
	{AV_CODEC_ID_PCM_S24BE, "audio/raw", 3, 0},
	{AV_CODEC_ID_PCM_S32LE, "audio/raw", 4, 3},
	{AV_CODEC_ID_PCM_S32BE, "audio/raw", 4, 0},
	{AV_CODEC_ID_PCM_F32LE, "audio/raw", 4, 3},
	{AV_CODEC_ID_H264, "video/avc"},
	{AV_CODEC_ID_HEVC, "video/hevc"},
	{AV_CODEC_ID_MPEG4, "video/mp4v-es"},
	{AV_CODEC_ID_H263, "video/3gpp"},
	{AV_CODEC_ID_MPEG2VIDEO, "video/mpeg2"},
	{AV_CODEC_ID_VP8, "video/x-vnd.on2.vp8"},
	{AV_CODEC_ID_VP9, "video/x-vnd.on2.vp9"},
	{AV_CODEC_ID_AV1, "video/av01"},
};

struct bytes {
	uint8_t *data;
	size_t size, room;
};

// one open demuxer on the file, with a place of its own
struct reading {
	int fd;
	int64_t at, size;
	AVIOContext *io;
	AVFormatContext *demuxer;
};

struct stream {
	int index;  // the demuxer's
	int type;   // known's
	int length; // H.264 and HEVC: the bytes of a unit's length, 0: it has start codes
	bool adts;
	int64_t start; // the packets' time that is Android's 0, in the stream's time base
	struct bytes csd[MEDIA_TRACK_CSD];
	char *language;
};

struct media_extractor {
	int fd;
	int64_t size;
	int n;
	struct stream *streams;
	struct media_track_format *formats;
};

struct media_track {
	struct media_extractor *extractor;
	const struct stream *stream;
	struct reading reading;
	AVPacket *packet;
	int64_t time_us; // the packet's
	bool held;       // the packet is the next sample
	bool ended;
	struct bytes sample;
};

static void append(struct bytes *bytes, const void *data, size_t size)
{
	if (bytes->size + size > bytes->room) {
		bytes->room = 2 * (bytes->size + size);
		bytes->data = realloc(bytes->data, bytes->room);
		if (!bytes->data)
			abort();
	}
	memcpy(bytes->data + bytes->size, data, size);
	bytes->size += size;
}

static void append_unit(struct bytes *bytes, const void *data, size_t size)
{
	append(bytes, START_CODE, sizeof(START_CODE));
	append(bytes, data, size);
}

static void log_error(const char *what, int error)
{
	char text[AV_ERROR_MAX_STRING_SIZE];
	fprintf(stderr, "media: desktop-linux extractor %s: %s\n", what, av_make_error_string(text, sizeof(text), error));
}

static int read_file(void *opaque, uint8_t *data, int size)
{
	struct reading *reading = opaque;
	ssize_t n = pread(reading->fd, data, size, reading->at);
	if (n < 0)
		return AVERROR(errno);
	reading->at += n;
	return n ? (int)n : AVERROR_EOF;
}

static int64_t seek_file(void *opaque, int64_t offset, int whence)
{
	struct reading *reading = opaque;
	switch (whence & ~AVSEEK_FORCE) {
		case AVSEEK_SIZE:
			return reading->size;
		case SEEK_CUR:
			offset += reading->at;
			break;
		case SEEK_END:
			offset += reading->size;
			break;
	}
	if (offset < 0)
		return AVERROR(EINVAL);
	return reading->at = offset;
}

static void reading_close(struct reading *reading)
{
	avformat_close_input(&reading->demuxer);
	if (reading->io)
		av_freep(&reading->io->buffer);
	avio_context_free(&reading->io);
}

// from the file's start; the demuxer is NULL when it fails
static void reading_open(struct reading *reading, const struct media_extractor *extractor)
{
	const int size = 32 * 1024;
	*reading = (struct reading){.fd = extractor->fd, .size = extractor->size};
	uint8_t *buffer = av_malloc(size);
	if (!buffer || !(reading->io = avio_alloc_context(buffer, size, 0, reading, read_file, NULL, seek_file)) || !(reading->demuxer = avformat_alloc_context()))
		abort();
	reading->demuxer->pb = reading->io;
	reading->demuxer->flags |= AVFMT_FLAG_CUSTOM_IO;
	AVDictionary *options = NULL;
	av_dict_set(&options, "format_whitelist", FORMATS, 0);
	// else MP4 samples that an edit list cuts off are dropped; Android gives them
	av_dict_set(&options, "advanced_editlist", "0", 0);
	int error = avformat_open_input(&reading->demuxer, NULL, NULL, &options);
	av_dict_free(&options);
	if (error >= 0)
		error = avformat_find_stream_info(reading->demuxer, NULL);
	if (error < 0) {
		log_error("open", error);
		reading_close(reading);
	}
}

static int find_type(const AVStream *stream)
{
	if (!(stream->disposition & AV_DISPOSITION_ATTACHED_PIC))
		for (size_t i = 0; i < sizeof(known) / sizeof(*known); i++)
			if (known[i].id == stream->codecpar->codec_id)
				return (int)i;
	return -1;
}

// units with a 16-bit length each; what follows them, NULL when they reach past end
static const uint8_t *append_sets(struct bytes *csd, const uint8_t *at, const uint8_t *end, int n)
{
	for (; at && n > 0; n--) {
		if (end - at < 2 || end - at - 2 < AV_RB16(at))
			return NULL;
		append_unit(csd, at + 2, AV_RB16(at));
		at += 2 + AV_RB16(at);
	}
	return at;
}

static void h264_data(struct stream *stream, const uint8_t *data, const uint8_t *end)
{
	if (end - data < 7)
		return;
	if (data[0] == 1) { // avcC
		stream->length = (data[4] & 3) + 1;
		const uint8_t *at = append_sets(&stream->csd[0], data + 6, end, data[5] & 0x1f);
		if (at && at < end)
			append_sets(&stream->csd[1], at + 1, end, at[0]);
		return;
	}
	// units with start codes
	for (const uint8_t *unit = NULL, *at = data; at <= end; at++) {
		bool code = end - at >= 3 && AV_RB24(at) == 1;
		if (!code && at < end)
			continue;
		if (unit) {
			const uint8_t *last = at;
			while (last > unit && !last[-1])
				last--;
			int type = last > unit ? unit[0] & 0x1f : 0;
			if (type == 7 || type == 8)
				append_unit(&stream->csd[type - 7], unit, last - unit);
		}
		unit = at + 3;
	}
}

static void hevc_data(struct stream *stream, const uint8_t *data, const uint8_t *end)
{
	if (end - data < 23 || data[0] != 1) { // no hvcC
		append(&stream->csd[0], data, end - data);
		return;
	}
	stream->length = (data[21] & 3) + 1;
	const uint8_t *at = data + 23;
	for (int arrays = data[22]; arrays > 0 && at && end - at >= 3; arrays--)
		at = append_sets(&stream->csd[0], at + 3, end, AV_RB16(at + 1));
}

// the first and the third of Vorbis's three headers, which follow the sizes of the first two
static void vorbis_data(struct stream *stream, const uint8_t *data, const uint8_t *end)
{
	const uint8_t *at = data;
	size_t sizes[2] = {0};
	if (at == end || *at++ != 2)
		return;
	for (int i = 0; i < 2; i++) {
		while (at < end && *at == 255)
			sizes[i] += *at++;
		if (at < end)
			sizes[i] += *at++;
	}
	if ((size_t)(end - at) < sizes[0] + sizes[1])
		return;
	append(&stream->csd[0], at, sizes[0]);
	at += sizes[0] + sizes[1];
	append(&stream->csd[1], at, end - at);
}

static void codec_data(struct stream *stream, const AVCodecParameters *params)
{
	const uint8_t *data = params->extradata;
	if (!data)
		return;
	const uint8_t *end = data + params->extradata_size;
	switch (params->codec_id) {
		case AV_CODEC_ID_H264:
			h264_data(stream, data, end);
			break;
		case AV_CODEC_ID_HEVC:
			hevc_data(stream, data, end);
			break;
		case AV_CODEC_ID_VORBIS:
			vorbis_data(stream, data, end);
			break;
		case AV_CODEC_ID_FLAC:
			if (end - data == 34) { // STREAMINFO without the file's marker and its block header
				append(&stream->csd[0], "fLaC\x80\0\0\x22", 8);
				append(&stream->csd[0], data, 34);
			}
			break;
		case AV_CODEC_ID_OPUS: {
			int64_t delay_ns = params->initial_padding * 1000000000LL / 48000, preroll_ns = 80000000;
			append(&stream->csd[0], data, end - data);
			append(&stream->csd[1], &delay_ns, sizeof(delay_ns));
			append(&stream->csd[2], &preroll_ns, sizeof(preroll_ns));
			break;
		}
		case AV_CODEC_ID_AAC:
		case AV_CODEC_ID_MPEG4:
		case AV_CODEC_ID_MPEG2VIDEO:
		case AV_CODEC_ID_AV1:
			append(&stream->csd[0], data, end - data);
			break;
		default:
			break;
	}
}

static size_t adts_size(const AVPacket *packet)
{
	const uint8_t *header = packet->data;
	if (packet->size < 7 || (AV_RB16(header) & 0xfff6) != 0xfff0)
		return 0;
	size_t size = header[1] & 1 ? 7 : 9; // without or with a checksum
	return (size_t)packet->size < size ? 0 : size;
}

// AAC outside a container that keeps its codec data has it in each packet's ADTS header
static void adts_data(struct media_extractor *extractor, struct reading *reading)
{
	int missing = 0;
	for (int i = 0; i < extractor->n; i++) {
		struct stream *stream = &extractor->streams[i];
		stream->adts = known[stream->type].id == AV_CODEC_ID_AAC && !stream->csd[0].size;
		missing += stream->adts;
	}
	AVPacket *packet = av_packet_alloc();
	if (!packet)
		abort();
	while (missing > 0 && av_read_frame(reading->demuxer, packet) >= 0) {
		for (int i = 0; i < extractor->n; i++) {
			struct stream *stream = &extractor->streams[i];
			if (stream->index != packet->stream_index || !stream->adts || stream->csd[0].size || !adts_size(packet))
				continue;
			const uint8_t *header = packet->data;
			int object = (header[2] >> 6) + 1, rate = header[2] >> 2 & 15, channels = (header[2] & 1) << 2 | header[3] >> 6;
			uint8_t config[2] = {object << 3 | rate >> 1, (rate & 1) << 7 | channels << 3};
			append(&stream->csd[0], config, sizeof(config));
			missing--;
		}
		av_packet_unref(packet);
	}
	av_packet_free(&packet);
}

// apps size their buffers with it
static int max_sample(AVStream *stream, int type, bool mov, bool video)
{
	const AVCodecParameters *params = stream->codecpar;
	int pcm = known[type].pcm_bytes;
	const int64_t limit = INT_MAX / 2;
	int64_t max = 0;
	int n = mov ? avformat_index_get_entries_count(stream) : 0;
	for (int i = 0; i < n; i++) {
		int size = avformat_index_get_entry(stream, i)->size;
		if (size > max)
			max = size;
	}
	// AOSP's words for MP4 files, with and without the sizes; a fragmented file's index isn't whole
	if (max && n == stream->nb_frames)
		max = (pcm ? max / pcm * 2 : max) + 10 * 2; // start codes longer than the units' lengths
	else if (video)
		max = (int64_t)params->width * params->height * 3 / 2 * 11 / 10;
	else
		max = 128 * 1024 * 11 / 10;
	if (pcm) // FFmpeg's packets of it hold up to 0.1 s
		max = FFMAX(max, (int64_t)params->sample_rate / 10 * params->ch_layout.nb_channels * 2);
	return (int)(max < limit ? max : limit);
}

static void describe(struct stream *stream, struct media_track_format *format, const AVFormatContext *demuxer)
{
	AVStream *from = demuxer->streams[stream->index];
	const AVCodecParameters *params = from->codecpar;
	bool video = params->codec_type == AVMEDIA_TYPE_VIDEO;
	codec_data(stream, params);

	bool mov = av_match_name("mov", demuxer->iformat->name);
	format->max_sample = max_sample(from, stream->type, mov, video);
	// SDK 29 counts an MP4's sound from its first sample, whatever the edit list says
	const AVIndexEntry *first = mov && !video ? avformat_index_get_entry(from, 0) : NULL;
	if (first)
		stream->start = first->timestamp;
	// MPEG streams start at any time
	if (av_strstart(demuxer->iformat->name, "mpeg", NULL) && demuxer->start_time != AV_NOPTS_VALUE)
		stream->start = av_rescale_q(demuxer->start_time, AV_TIME_BASE_Q, from->time_base);

	const AVDictionaryEntry *language = av_dict_get(from->metadata, "language", NULL, 0);
	if (language && !(stream->language = strdup(language->value)))
		abort();
	format->mime = known[stream->type].mime;
	format->language = stream->language;
	format->duration_us = from->duration != AV_NOPTS_VALUE ? av_rescale_q(from->duration, from->time_base, AV_TIME_BASE_Q)
	                    : demuxer->duration != AV_NOPTS_VALUE ? demuxer->duration : -1;
	if (video) {
		format->width = params->width;
		format->height = params->height;
		if (from->avg_frame_rate.num > 0 && from->avg_frame_rate.den > 0)
			format->frame_rate = (int)av_rescale(1, from->avg_frame_rate.num, from->avg_frame_rate.den);
	} else {
		format->rate = params->sample_rate;
		format->channels = params->ch_layout.nb_channels;
	}
}

struct media_extractor *media_extractor_open(const char *path)
{
	int fd = open(path, O_RDONLY | O_CLOEXEC);
	struct stat stat;
	if (fd < 0 || fstat(fd, &stat) < 0) {
		log_error("open", AVERROR(errno));
		if (fd >= 0)
			close(fd);
		return NULL;
	}
	struct media_extractor *extractor = calloc(1, sizeof(*extractor));
	if (!extractor)
		abort();
	extractor->fd = fd;
	extractor->size = stat.st_size;
	struct reading reading;
	reading_open(&reading, extractor);
	if (!reading.demuxer) {
		media_extractor_close(extractor);
		return NULL;
	}
	int n = (int)reading.demuxer->nb_streams;
	extractor->streams = calloc(n + 1, sizeof(*extractor->streams));
	extractor->formats = calloc(n + 1, sizeof(*extractor->formats));
	if (!extractor->streams || !extractor->formats)
		abort();
	for (int i = 0; i < n; i++) {
		int type = find_type(reading.demuxer->streams[i]);
		if (type < 0)
			continue;
		struct stream *stream = &extractor->streams[extractor->n];
		stream->index = i;
		stream->type = type;
		describe(stream, &extractor->formats[extractor->n++], reading.demuxer);
	}
	adts_data(extractor, &reading);
	reading_close(&reading);
	for (int i = 0; i < extractor->n; i++) {
		for (int k = 0; k < MEDIA_TRACK_CSD; k++) {
			extractor->formats[i].csd[k].data = extractor->streams[i].csd[k].data;
			extractor->formats[i].csd[k].size = extractor->streams[i].csd[k].size;
		}
	}
	return extractor;
}

int media_extractor_tracks(struct media_extractor *extractor, const struct media_track_format **formats)
{
	*formats = extractor->formats;
	return extractor->n;
}

void media_extractor_close(struct media_extractor *extractor)
{
	for (int i = 0; i < extractor->n; i++) {
		for (int k = 0; k < MEDIA_TRACK_CSD; k++)
			free(extractor->streams[i].csd[k].data);
		free(extractor->streams[i].language);
	}
	free(extractor->streams);
	free(extractor->formats);
	close(extractor->fd);
	free(extractor);
}

static void track_restart(struct media_track *track)
{
	reading_close(&track->reading);
	reading_open(&track->reading, track->extractor);
	AVFormatContext *demuxer = track->reading.demuxer;
	if (demuxer && track->stream->index >= (int)demuxer->nb_streams)
		reading_close(&track->reading);
	for (int i = 0; track->reading.demuxer && i < (int)demuxer->nb_streams; i++)
		if (i != track->stream->index)
			demuxer->streams[i]->discard = AVDISCARD_ALL;
}

struct media_track *media_track_open(struct media_extractor *extractor, int index)
{
	struct media_track *track = calloc(1, sizeof(*track));
	if (!track || !(track->packet = av_packet_alloc()))
		abort();
	track->extractor = extractor;
	track->stream = &extractor->streams[index];
	track_restart(track);
	if (!track->reading.demuxer) {
		media_track_close(track);
		return NULL;
	}
	return track;
}

void media_track_close(struct media_track *track)
{
	reading_close(&track->reading);
	av_packet_free(&track->packet);
	free(track->sample.data);
	free(track);
}

static AVRational time_base(const struct media_track *track)
{
	return track->reading.demuxer->streams[track->stream->index]->time_base;
}

static bool next_packet(struct media_track *track)
{
	AVPacket *packet = track->packet;
	int error;
	if (!track->reading.demuxer)
		return false;
	do {
		av_packet_unref(packet);
		error = av_read_frame(track->reading.demuxer, packet);
	} while (error >= 0 && packet->stream_index != track->stream->index);
	if (error < 0) {
		if (error != AVERROR_EOF)
			log_error("read", error);
		return false;
	}
	int64_t time = packet->pts != AV_NOPTS_VALUE ? packet->pts : packet->dts;
	if (time != AV_NOPTS_VALUE) { // else it is the one before's
		time = av_rescale_q_rnd(time - track->stream->start, time_base(track), AV_TIME_BASE_Q, AV_ROUND_ZERO);
		track->time_us = time > 0 ? time : 0; // SDK 29 gives no time before 0
	}
	return true;
}

// to a sync sample at or before time_us as far as the demuxer knows, or to the start when time_us is negative
static void go(struct media_track *track, int64_t time_us)
{
	track->time_us = time_us > 0 ? time_us : 0;
	if (time_us >= 0 && track->reading.demuxer) {
		int64_t time = av_rescale_q(time_us, AV_TIME_BASE_Q, time_base(track)) + track->stream->start;
		if (av_seek_frame(track->reading.demuxer, track->stream->index, time, AVSEEK_FLAG_BACKWARD) >= 0)
			return;
	}
	track_restart(track);
}

struct place {
	bool found;
	int64_t time_us, pts, dts;
	int size;
};

static struct place place_of(const struct media_track *track)
{
	return (struct place){true, track->time_us, track->packet->pts, track->packet->dts, track->packet->size};
}

/* A demuxer's own seek goes by decode times, and some land only near the place: the sync sample is
 * chosen here by reading on from where it landed, then found again from there. */
void media_track_seek(struct media_track *track, int64_t time_us, enum media_player_seek_mode mode)
{
	static const int64_t BACK_US[] = {0, 1000000, 10000000, INT64_MAX};
	struct place before, after;
	int64_t from;
	time_us = av_clip64(time_us, 0, INT64_MAX / 1000000); // in any time base
	for (int i = 0;; i++) {
		from = time_us > BACK_US[i] ? time_us - BACK_US[i] : -1; // several samples may have the time 0
		go(track, from);
		before = after = (struct place){0};
		while (next_packet(track)) {
			int64_t time = track->time_us;
			if (track->packet->flags & AV_PKT_FLAG_KEY) {
				if (time <= time_us)
					before = place_of(track);
				if (time >= time_us) {
					after = place_of(track);
					break;
				}
			}
			// no later sync sample is before time_us, or nearer to it
			if (before.found && ((mode == MEDIA_PLAYER_SEEK_PREVIOUS_SYNC && time > time_us)
			                     || (mode == MEDIA_PLAYER_SEEK_CLOSEST_SYNC && time - time_us > time_us - before.time_us)))
				break;
		}
		if (before.found || from < 0)
			break;
	}

	struct place place = after;
	if (before.found && (mode == MEDIA_PLAYER_SEEK_PREVIOUS_SYNC
	                     || (mode == MEDIA_PLAYER_SEEK_CLOSEST_SYNC && (!after.found || after.time_us - time_us > time_us - before.time_us))))
		place = before;
	track->held = false;
	for (; place.found && !track->held; from = -1) {
		go(track, from);
		while (!track->held && next_packet(track))
			track->held = track->packet->pts == place.pts && track->packet->dts == place.dts && track->packet->size == place.size;
		if (from < 0)
			break;
	}
	track->ended = !track->held;
}

static void with_start_codes(struct bytes *sample, const uint8_t *data, size_t size, int length)
{
	while (size >= (size_t)length) {
		size_t unit = 0;
		for (int i = 0; i < length; i++)
			unit = unit << 8 | *data++;
		size -= length;
		if (unit > size) {
			fprintf(stderr, "media: desktop-linux extractor: a broken unit left out\n");
			return;
		}
		if (unit)
			append_unit(sample, data, unit);
		data += unit;
		size -= unit;
	}
}

static void as_pcm_16(struct bytes *sample, const uint8_t *data, size_t size, int type)
{
	int bytes = known[type].pcm_bytes, high = known[type].pcm_high;
	for (; size >= (size_t)bytes; data += bytes, size -= bytes) {
		int16_t value;
		if (known[type].id == AV_CODEC_ID_PCM_F32LE) {
			float scaled = av_int2float(AV_RL32(data)) * 32768;
			value = scaled >= 32767 ? 32767 : scaled > -32768 ? (int16_t)scaled : -32768; // -32768 for a NaN too
		} else if (bytes == 1) {
			value = (int16_t)((data[0] - 128) * 256);
		} else {
			value = (int16_t)(data[high] << 8 | data[high ? high - 1 : 1]);
		}
		append(sample, &value, sizeof(value));
	}
}

bool media_track_read(struct media_track *track, struct media_sample *sample)
{
	if (!track->ended && !track->held)
		track->ended = !next_packet(track);
	track->held = false;
	if (track->ended)
		return false;
	const struct stream *stream = track->stream;
	const AVPacket *packet = track->packet;
	enum AVCodecID id = known[stream->type].id;
	*sample = (struct media_sample){packet->data, packet->size, track->time_us, packet->flags & AV_PKT_FLAG_KEY};
	track->sample.size = 0;
	if (stream->length) {
		with_start_codes(&track->sample, packet->data, packet->size, stream->length);
	} else if (known[stream->type].pcm_bytes && id != AV_CODEC_ID_PCM_S16LE) {
		as_pcm_16(&track->sample, packet->data, packet->size, stream->type);
	} else if (id == AV_CODEC_ID_VORBIS) {
		const int32_t page_frames = -1; // Android puts a page's frame count behind each packet, -1 when unknown
		append(&track->sample, packet->data, packet->size);
		append(&track->sample, &page_frames, sizeof(page_frames));
	} else {
		if (stream->adts) {
			size_t header = adts_size(packet);
			sample->data = packet->data + header;
			sample->size -= header;
		}
		return true;
	}
	sample->data = track->sample.data;
	sample->size = track->sample.size;
	return true;
}
