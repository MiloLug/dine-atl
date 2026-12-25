/* SPDX-License-Identifier: MIT */
#include <errno.h>
#include <fcntl.h>
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/avstring.h>
#include <libavutil/display.h>
#include <libavutil/intreadwrite.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "src/slots/media.h"

#define IO_SIZE (64 * 1024)
#define MIN_GUESS (128 * 1024)             // of max_sample
#define MAX_TIME_US 100000000000000LL      // three years: rescales without overflow
#define FIRST_BACK_US 20000                // how far before the place a seek tries next, then 4 times that
#define ADTS_SEARCH_PACKETS 1000
#define SEEK_PREROLL_NS 80000000           // Opus's, which RFC 7845 recommends

#define N(array) (int)(sizeof(array) / sizeof(*(array)))

static const char DEMUXERS[] = "aac,ac3,amr,eac3,flac,matroska,mov,mp3,mpeg,mpegts,ogg,wav";

static const struct {
	enum AVCodecID id;
	const char *mime;
} TYPES[] = {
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
	{AV_CODEC_ID_H264, "video/avc"},
	{AV_CODEC_ID_HEVC, "video/hevc"},
	{AV_CODEC_ID_MPEG4, "video/mp4v-es"},
	{AV_CODEC_ID_H263, "video/3gpp"},
	{AV_CODEC_ID_MPEG2VIDEO, "video/mpeg2"},
	{AV_CODEC_ID_VP8, "video/x-vnd.on2.vp8"},
	{AV_CODEC_ID_VP9, "video/x-vnd.on2.vp9"},
	{AV_CODEC_ID_AV1, "video/av01"},
};

// a sample of PCM as the file has it
static const struct pcm {
	enum AVCodecID id;
	int bytes;
	bool big_endian;
	enum { SIGNED, UNSIGNED, FLOAT } kind;
} PCMS[] = {
	{AV_CODEC_ID_PCM_U8, 1, false, UNSIGNED},
	{AV_CODEC_ID_PCM_S8, 1, false, SIGNED},
	{AV_CODEC_ID_PCM_S16LE, 2, false, SIGNED},
	{AV_CODEC_ID_PCM_S16BE, 2, true, SIGNED},
	{AV_CODEC_ID_PCM_S24LE, 3, false, SIGNED},
	{AV_CODEC_ID_PCM_S24BE, 3, true, SIGNED},
	{AV_CODEC_ID_PCM_S32LE, 4, false, SIGNED},
	{AV_CODEC_ID_PCM_S32BE, 4, true, SIGNED},
	{AV_CODEC_ID_PCM_F32LE, 4, false, FLOAT},
	{AV_CODEC_ID_PCM_F32BE, 4, true, FLOAT},
	{AV_CODEC_ID_PCM_F64LE, 8, false, FLOAT},
	{AV_CODEC_ID_PCM_F64BE, 8, true, FLOAT},
};

struct bytes {
	uint8_t *data;
	size_t size, room;
};

// the file through its descriptor: it may be deleted, and every reading has a place of its own
struct reader {
	int fd;
	int64_t at;
	AVFormatContext *context;
};

struct track_info {
	int stream;
	const struct pcm *pcm; // else NULL
	int nal_length;        // bytes of a unit's length in H.264 and HEVC; 0: start codes
	bool adts;
	struct bytes csd[MEDIA_TRACK_CSD];
};

struct media_extractor {
	int fd;
	char *path;
	int n;
	struct track_info *infos;
	struct media_track_format *formats;
	char **languages;
};

struct media_track {
	const struct media_extractor *extractor;
	const struct track_info *info;
	bool sound;
	struct reader reader;
	AVStream *stream;
	int64_t origin; // the packet time that is 0, in the stream's time base
	AVPacket *packet;
	bool pending;  // packet is the next sample
	AVPacket *next;
	bool has_next; // next follows packet, read already
	bool ended;
	int64_t time_us;
	struct bytes converted;
};

static void append(struct bytes *bytes, const void *data, size_t size)
{
	if (bytes->size + size > bytes->room) {
		bytes->room = (bytes->size + size) * 3 / 2 + 64;
		bytes->data = realloc(bytes->data, bytes->room);
		if (!bytes->data)
			abort();
	}
	if (size)
		memcpy(bytes->data + bytes->size, data, size);
	bytes->size += size;
}

static void append_unit(struct bytes *bytes, const uint8_t *unit, size_t size)
{
	append(bytes, "\0\0\0\1", 4);
	append(bytes, unit, size);
}

static int read_at(void *opaque, uint8_t *data, int size)
{
	struct reader *reader = opaque;
	ssize_t n;
	do
		n = pread(reader->fd, data, size, reader->at);
	while (n < 0 && errno == EINTR);
	if (n < 0)
		return AVERROR(errno);
	reader->at += n;
	return n ? (int)n : AVERROR_EOF;
}

static int64_t seek_to(void *opaque, int64_t offset, int whence)
{
	struct reader *reader = opaque;
	struct stat file;
	if (fstat(reader->fd, &file))
		return AVERROR(errno);
	whence &= ~AVSEEK_FORCE;
	if (whence == AVSEEK_SIZE)
		return file.st_size;
	int64_t at = whence == SEEK_SET ? offset : whence == SEEK_CUR ? reader->at + offset : file.st_size + offset;
	if (at < 0)
		return AVERROR(EINVAL);
	return reader->at = at;
}

static int refuse_file(AVFormatContext *context, AVIOContext **pb, const char *url, int flags, AVDictionary **options)
{
	return AVERROR(EACCES);
}

static void close_reader(struct reader *reader)
{
	if (!reader->context)
		return;
	AVIOContext *io = reader->context->pb;
	avformat_close_input(&reader->context);
	av_freep(&io->buffer);
	avio_context_free(&io);
}

// edits: an MP4's edit lists count
static bool open_reader(struct reader *reader, int fd, const char *path, bool edits)
{
	*reader = (struct reader){.fd = fd};
	uint8_t *buffer = av_malloc(IO_SIZE);
	AVIOContext *io = buffer ? avio_alloc_context(buffer, IO_SIZE, 0, reader, read_at, NULL, seek_to) : NULL;
	AVFormatContext *context = avformat_alloc_context();
	if (!io || !context)
		abort();
	context->pb = io;
	context->io_open = refuse_file;
	AVDictionary *options = NULL;
	av_dict_set(&options, "format_whitelist", DEMUXERS, 0);
	av_dict_set(&options, "ignore_editlist", edits ? "0" : "1", 0);
	av_dict_set(&options, "advanced_editlist", "0", 0); // it drops the samples outside the edits
	int error = avformat_open_input(&context, path, NULL, &options); // frees context, not io, when it fails
	av_dict_free(&options);
	if (error < 0) {
		av_freep(&io->buffer);
		avio_context_free(&io);
		return false;
	}
	reader->context = context;
	if (avformat_find_stream_info(context, NULL) < 0) {
		close_reader(reader);
		return false;
	}
	return true;
}

static bool is(const AVFormatContext *context, const char *demuxer)
{
	return av_match_name(demuxer, context->iformat->name);
}

static bool is_mpeg_stream(const AVFormatContext *context)
{
	return is(context, "mpeg") || is(context, "mpegts");
}

static const char *type_of(const AVStream *stream, const struct pcm **pcm)
{
	enum AVCodecID id = stream->codecpar->codec_id;
	*pcm = NULL;
	if (stream->disposition & AV_DISPOSITION_ATTACHED_PIC)
		return NULL;
	for (int i = 0; i < N(TYPES); i++)
		if (TYPES[i].id == id)
			return TYPES[i].mime;
	for (int i = 0; i < N(PCMS); i++) {
		if (PCMS[i].id == id) {
			*pcm = &PCMS[i];
			return "audio/raw";
		}
	}
	return NULL;
}

static bool has_start_codes(const uint8_t *data, size_t size)
{
	return size >= 4 && (AV_RB24(data) == 1 || AV_RB32(data) == 1);
}

// from *at on; the next unit behind a start code, without the zeros behind it
static const uint8_t *next_unit(const uint8_t **at, const uint8_t *end, size_t *size)
{
	const uint8_t *unit = *at;
	while (end - unit >= 3 && AV_RB24(unit) != 1)
		unit++;
	if (end - unit < 3)
		return NULL;
	unit += 3;
	const uint8_t *stop = unit;
	while (stop < end && !(end - stop >= 3 && AV_RB24(stop) <= 1))
		stop++;
	*at = stop;
	*size = stop - unit;
	return unit;
}

static int unit_type(enum AVCodecID id, uint8_t first)
{
	return id == AV_CODEC_ID_H264 ? first & 0x1f : first >> 1 & 0x3f;
}

static void add_parameter_sets(struct bytes *csd, enum AVCodecID id, int type, const uint8_t *data, size_t size)
{
	const uint8_t *at = data, *unit;
	size_t length;
	while ((unit = next_unit(&at, data + size, &length)))
		if (length && unit_type(id, *unit) == type)
			append_unit(csd, unit, length);
}

// n sets, each behind its 16-bit length; where they end, or NULL once one reaches past the end
static const uint8_t *add_sets(struct bytes *csd, int n, const uint8_t *at, const uint8_t *end)
{
	for (; n > 0; n--) {
		if (end - at < 2 || end - at - 2 < AV_RB16(at))
			return NULL;
		if (AV_RB16(at) && csd)
			append_unit(csd, at + 2, AV_RB16(at));
		at += 2 + AV_RB16(at);
	}
	return at;
}

static void h264_csd(struct track_info *info, const uint8_t *data, size_t size)
{
	if (size < 7 || has_start_codes(data, size)) {
		add_parameter_sets(&info->csd[0], AV_CODEC_ID_H264, 7, data, size);
		add_parameter_sets(&info->csd[1], AV_CODEC_ID_H264, 8, data, size);
		return;
	}
	info->nal_length = (data[4] & 3) + 1; // an avcC
	const uint8_t *at = add_sets(&info->csd[0], data[5] & 0x1f, data + 6, data + size);
	if (at && at < data + size)
		add_sets(&info->csd[1], at[0], at + 1, data + size);
}

static void hevc_csd(struct track_info *info, const uint8_t *data, size_t size)
{
	enum { VPS = 32, SPS, PPS };
	const uint8_t *end = data + size;
	if (size < 23 || has_start_codes(data, size)) {
		for (int type = VPS; type <= PPS; type++)
			add_parameter_sets(&info->csd[0], AV_CODEC_ID_HEVC, type, data, size);
		return;
	}
	info->nal_length = (data[21] & 3) + 1; // an hvcC
	for (int type = VPS; type <= PPS; type++) {
		const uint8_t *at = data + 23;
		for (int arrays = data[22]; arrays > 0 && at && end - at >= 3; arrays--)
			at = add_sets((at[0] & 0x3f) == type ? &info->csd[0] : NULL, AV_RB16(at + 1), at + 3, end);
	}
}

// the three headers, each behind its 16-bit size or all behind Xiph's lacing
static void vorbis_csd(struct track_info *info, const uint8_t *data, size_t size)
{
	const uint8_t *at = data, *end = data + size, *headers[3];
	size_t sizes[3];
	if (size >= 6 && AV_RB16(data) == 30) {
		for (int i = 0; i < 3; i++) {
			if (end - at < 2 || end - at - 2 < AV_RB16(at))
				return;
			sizes[i] = AV_RB16(at);
			headers[i] = at + 2;
			at += 2 + sizes[i];
		}
	} else if (size >= 3 && data[0] == 2) {
		at++;
		for (int i = 0; i < 2; i++) {
			sizes[i] = 0;
			while (at < end && *at == 255)
				sizes[i] += *at++;
			if (at == end)
				return;
			sizes[i] += *at++;
		}
		if ((size_t)(end - at) < sizes[0] + sizes[1])
			return;
		headers[0] = at;
		headers[2] = at + sizes[0] + sizes[1];
		sizes[2] = end - headers[2];
	} else {
		return;
	}
	append(&info->csd[0], headers[0], sizes[0]);
	append(&info->csd[1], headers[2], sizes[2]);
}

static void opus_csd(struct track_info *info, const uint8_t *data, size_t size)
{
	if (size < 19)
		return;
	int64_t skip = av_rescale(AV_RL16(data + 10), 1000000000, 48000), preroll = SEEK_PREROLL_NS;
	append(&info->csd[0], data, size);
	append(&info->csd[1], &skip, sizeof(skip));
	append(&info->csd[2], &preroll, sizeof(preroll));
}

static void flac_csd(struct track_info *info, const uint8_t *data, size_t size)
{
	enum { STREAMINFO = 34 };
	if (size >= 8 + STREAMINFO && !memcmp(data, "fLaC", 4))
		data += 8;
	else if (size < STREAMINFO)
		return;
	append(&info->csd[0], "fLaC\x80\0\0\x22", 8);
	append(&info->csd[0], data, STREAMINFO);
}

static bool has_adts(const uint8_t *data, size_t size)
{
	return size >= 7 && (AV_RB16(data) & 0xfff6) == 0xfff0;
}

// the AudioSpecificConfig, rate and channels an ADTS header stands for
static void adts_csd(struct track_info *info, struct media_track_format *format, const uint8_t *header)
{
	static const int RATES[] = {96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350};
	int object = (header[2] >> 6) + 1, rate = header[2] >> 2 & 15, channels = (header[2] & 1) << 2 | header[3] >> 6;
	if (rate >= N(RATES))
		return;
	uint8_t config[2];
	AV_WB16(config, object << 11 | rate << 7 | channels << 3);
	append(&info->csd[0], config, 2);
	format->rate = RATES[rate];
	if (channels)
		format->channels = channels == 7 ? 8 : channels;
}

// what the ADTS streams without codec data say in their first packets
static void find_adts(struct media_extractor *extractor, AVFormatContext *context)
{
	int missing = 0;
	for (int i = 0; i < extractor->n; i++)
		missing += extractor->infos[i].adts;
	AVPacket *packet = av_packet_alloc();
	if (!packet)
		abort();
	for (int n = 0; missing && n < ADTS_SEARCH_PACKETS && av_read_frame(context, packet) >= 0; n++) {
		for (int i = 0; i < extractor->n; i++) {
			struct track_info *info = &extractor->infos[i];
			if (info->stream != packet->stream_index || !info->adts || info->csd[0].size || !has_adts(packet->data, packet->size))
				continue;
			adts_csd(info, &extractor->formats[i], packet->data);
			missing--;
		}
		av_packet_unref(packet);
	}
	av_packet_free(&packet);
}

static void find_csd(struct track_info *info, const AVCodecParameters *params)
{
	const uint8_t *data = params->extradata;
	size_t size = data ? params->extradata_size : 0;
	switch (params->codec_id) {
		case AV_CODEC_ID_H264:
			h264_csd(info, data, size);
			break;
		case AV_CODEC_ID_HEVC:
			hevc_csd(info, data, size);
			break;
		case AV_CODEC_ID_VORBIS:
			vorbis_csd(info, data, size);
			break;
		case AV_CODEC_ID_OPUS:
			opus_csd(info, data, size);
			break;
		case AV_CODEC_ID_FLAC:
			flac_csd(info, data, size);
			break;
		case AV_CODEC_ID_AAC:
			if (info->adts)
				break; // find_adts
			/* fallthrough */
		case AV_CODEC_ID_MPEG4:
		case AV_CODEC_ID_MPEG2VIDEO:
		case AV_CODEC_ID_AV1:
			append(&info->csd[0], data, size);
			break;
		default:
			break;
	}
}

// an MP4 whose moov may not list every sample
static bool is_fragmented(int fd)
{
	uint8_t header[16];
	for (int64_t at = 0; pread(fd, header, sizeof(header), at) >= 8;) {
		int64_t size = AV_RB32(header);
		if (!memcmp(header + 4, "moof", 4))
			return true;
		if (size == 1)
			size = (int64_t)AV_RB64(header + 8);
		if (size < 8 || size > INT64_MAX - at)
			return false;
		at += size;
	}
	return false;
}

static int max_sample(const AVStream *stream, const struct track_info *info, const struct media_track_format *format, bool listed)
{
	int64_t largest = 0;
	for (int i = 0; listed && i < avformat_index_get_entries_count(stream); i++) {
		const AVIndexEntry *entry = avformat_index_get_entry((AVStream *)stream, i);
		largest = FFMAX(largest, entry->size);
	}
	if (!largest) {
		int64_t whole = format->width ? (int64_t)format->width * format->height * 3 / 2 : 0;
		if (info->pcm) // demuxers cut it into tenths of a second at most
			whole = (int64_t)format->rate * format->channels * 2 / 10;
		return (int)FFMIN(FFMAX(whole, MIN_GUESS), INT_MAX / 2);
	}
	if (info->pcm)
		largest = (largest / info->pcm->bytes + 1) * 2;
	else if (info->nal_length && info->nal_length < 4) // each unit has a byte at least
		largest += largest * (4 - info->nal_length) / (info->nal_length + 1);
	else if (stream->codecpar->codec_id == AV_CODEC_ID_VORBIS)
		largest += 4;
	return (int)FFMIN(largest, INT_MAX / 2);
}

static int64_t duration_us(const AVFormatContext *context, const AVStream *stream)
{
	if (stream->duration != AV_NOPTS_VALUE && stream->duration > 0)
		return av_rescale_q(stream->duration, stream->time_base, AV_TIME_BASE_Q);
	return context->duration != AV_NOPTS_VALUE && context->duration > 0 ? context->duration : -1;
}

static void add_track(struct media_extractor *extractor, AVFormatContext *context, int index, const char *mime, const struct pcm *pcm, bool listed)
{
	AVStream *stream = context->streams[index];
	const AVCodecParameters *params = stream->codecpar;
	struct track_info *info = &extractor->infos[extractor->n];
	struct media_track_format *format = &extractor->formats[extractor->n];
	*info = (struct track_info){.stream = index, .pcm = pcm};
	info->adts = params->codec_id == AV_CODEC_ID_AAC && (is(context, "aac") || is_mpeg_stream(context));
	find_csd(info, params);

	const AVDictionaryEntry *language = av_dict_get(stream->metadata, "language", NULL, 0);
	if (language && *language->value)
		extractor->languages[extractor->n] = av_strdup(language->value);
	*format = (struct media_track_format){.mime = mime, .language = extractor->languages[extractor->n], .duration_us = duration_us(context, stream)};
	if (params->codec_type == AVMEDIA_TYPE_VIDEO) {
		AVRational rate = stream->avg_frame_rate;
		if (rate.num <= 0 || rate.den <= 0)
			rate = av_guess_frame_rate(context, stream, NULL);
		format->width = params->width;
		format->height = params->height;
		format->frame_rate = rate.num > 0 && rate.den > 0 ? (int)lrint(av_q2d(rate)) : 0;
	} else {
		format->rate = params->sample_rate;
		format->channels = params->ch_layout.nb_channels;
	}
	format->max_sample = max_sample(stream, info, format, listed);
	extractor->n++;
}

// its context stays open for the caller; NULL: neither is
static struct media_extractor *open_file(const char *path, struct reader *reader)
{
	struct stat file;
	int fd = open(path, O_RDONLY | O_CLOEXEC | O_NONBLOCK); // a pipe's open would wait
	if (fd < 0)
		return NULL;
	if (fstat(fd, &file) || !S_ISREG(file.st_mode) || !open_reader(reader, fd, path, false)) {
		close(fd);
		return NULL;
	}
	AVFormatContext *context = reader->context;
	if (!context->nb_streams) {
		close_reader(reader);
		close(fd);
		return NULL;
	}
	struct media_extractor *extractor = calloc(1, sizeof(*extractor));
	if (!extractor)
		abort();
	extractor->fd = fd;
	extractor->path = strdup(path);
	extractor->infos = calloc(context->nb_streams + 1, sizeof(*extractor->infos));
	extractor->formats = calloc(context->nb_streams + 1, sizeof(*extractor->formats));
	extractor->languages = calloc(context->nb_streams + 1, sizeof(*extractor->languages));
	if (!extractor->path || !extractor->infos || !extractor->formats || !extractor->languages)
		abort();
	bool listed = is(context, "mov") && !is_fragmented(fd);
	for (unsigned i = 0; i < context->nb_streams; i++) {
		const struct pcm *pcm;
		const char *mime = type_of(context->streams[i], &pcm);
		if (mime)
			add_track(extractor, context, i, mime, pcm, listed);
	}
	find_adts(extractor, context);
	for (int i = 0; i < extractor->n; i++)
		for (int k = 0; k < MEDIA_TRACK_CSD; k++) {
			extractor->formats[i].csd[k].data = extractor->infos[i].csd[k].data;
			extractor->formats[i].csd[k].size = extractor->infos[i].csd[k].size;
		}
	return extractor;
}

struct media_extractor *media_extractor_open(const char *path)
{
	struct reader reader;
	struct media_extractor *extractor = open_file(path, &reader);
	if (extractor)
		close_reader(&reader);
	return extractor;
}

int media_extractor_tracks(struct media_extractor *extractor, const struct media_track_format **formats)
{
	*formats = extractor->formats;
	return extractor->n;
}

// a local file's reads don't wait
void media_extractor_cancel(struct media_extractor *extractor)
{
}

void media_extractor_close(struct media_extractor *extractor)
{
	for (int i = 0; i < extractor->n; i++) {
		av_free(extractor->languages[i]);
		for (int k = 0; k < MEDIA_TRACK_CSD; k++)
			free(extractor->infos[i].csd[k].data);
	}
	close(extractor->fd);
	free(extractor->path);
	free(extractor->infos);
	free(extractor->formats);
	free(extractor->languages);
	free(extractor);
}

static bool start_reading(struct media_track *track)
{
	const struct media_extractor *extractor = track->extractor;
	// AOSP's MPEG4Extractor goes by the edits for pictures only
	if (!open_reader(&track->reader, extractor->fd, extractor->path, !track->sound))
		return false;
	AVFormatContext *context = track->reader.context;
	if (track->info->stream >= (int)context->nb_streams) {
		close_reader(&track->reader);
		return false;
	}
	for (unsigned i = 0; i < context->nb_streams; i++)
		context->streams[i]->discard = (int)i == track->info->stream ? AVDISCARD_DEFAULT : AVDISCARD_ALL;
	track->stream = context->streams[track->info->stream];
	track->origin = 0;
	if (is_mpeg_stream(context) && context->start_time != AV_NOPTS_VALUE)
		track->origin = av_rescale_q(context->start_time, AV_TIME_BASE_Q, track->stream->time_base);
	else if (is(context, "mov") && track->sound && avformat_index_get_entries_count(track->stream))
		track->origin = avformat_index_get_entry(track->stream, 0)->timestamp;
	track->pending = track->has_next = track->ended = false;
	track->time_us = 0;
	return true;
}

struct media_track *media_track_open(struct media_extractor *extractor, int index)
{
	struct media_track *track = calloc(1, sizeof(*track));
	if (!track || !(track->packet = av_packet_alloc()) || !(track->next = av_packet_alloc()))
		abort();
	track->extractor = extractor;
	track->info = &extractor->infos[index];
	track->sound = !strncmp(extractor->formats[index].mime, "audio/", 6);
	if (!start_reading(track)) {
		media_track_close(track);
		return NULL;
	}
	return track;
}

void media_track_close(struct media_track *track)
{
	close_reader(&track->reader);
	av_packet_free(&track->packet);
	av_packet_free(&track->next);
	free(track->converted.data);
	free(track);
}

// the track's next into packet; false at the end
static bool read_packet(struct media_track *track)
{
	for (;;) {
		av_packet_unref(track->packet);
		int error = track->reader.context ? av_read_frame(track->reader.context, track->packet) : AVERROR_EOF;
		if (error == AVERROR(EAGAIN))
			continue;
		if (error < 0)
			return false;
		if (track->packet->stream_index == track->info->stream && track->packet->size > 0)
			return true;
	}
}

static bool has_time(const struct media_track *track)
{
	return track->packet->pts != AV_NOPTS_VALUE;
}

static int64_t packet_time_us(const struct media_track *track)
{
	int64_t time = track->packet->pts - track->origin;
	return time > 0 ? av_rescale_q_rnd(time, track->stream->time_base, AV_TIME_BASE_Q, AV_ROUND_DOWN) : 0;
}

static bool packet_sync(const struct media_track *track)
{
	return track->sound || track->packet->flags & AV_PKT_FLAG_KEY;
}

// Goes to a packet at or before time_us, in the stream's time; false: the demuxer can't
static bool jump(struct media_track *track, int64_t time_us)
{
	AVFormatContext *context = track->reader.context;
	if (!context)
		return false;
	int64_t time = track->origin + av_rescale_q_rnd(time_us, AV_TIME_BASE_Q, track->stream->time_base, AV_ROUND_UP);
	if (av_seek_frame(context, track->info->stream, time, AVSEEK_FLAG_BACKWARD) >= 0)
		return true;
	// Matroska has an index for its pictures only
	return av_seek_frame(context, -1, av_rescale_q(time, track->stream->time_base, AV_TIME_BASE_Q), AVSEEK_FLAG_BACKWARD) >= 0;
}

static void restart(struct media_track *track)
{
	close_reader(&track->reader);
	start_reading(track);
}

static void swap_packets(struct media_track *track)
{
	AVPacket *packet = track->packet;
	track->packet = track->next;
	track->next = packet;
}

struct places {
	int64_t before, after; // the sync samples' times; -1: none
	bool held;             // the sample before is track->next, and the one after followed it
};

// Reads up to the first sync sample at time_us or later, which is track->packet then.
static struct places look(struct media_track *track, int64_t time_us)
{
	struct places places = {-1, -1, false};
	track->has_next = false;
	while (read_packet(track)) {
		if (!packet_sync(track) || !has_time(track)) {
			places.held = false;
			continue;
		}
		int64_t time = packet_time_us(track);
		if (time >= time_us) {
			places.after = time;
			if (time == time_us)
				places.before = time;
			break;
		}
		// of several at one time the first counts
		places.held = track->sound && time > places.before;
		places.before = time;
		if (places.held)
			swap_packets(track);
	}
	return places;
}

// Reads up to the first sync sample of time_us, which stays pending; false: there is none.
static bool find(struct media_track *track, int64_t time_us)
{
	track->pending = look(track, time_us).after == time_us;
	return track->pending;
}

void media_track_seek(struct media_track *track, int64_t time_us, enum media_player_seek_mode mode)
{
	time_us = FFMIN(FFMAX(time_us, 0), MAX_TIME_US);
	int64_t duration = track->reader.context ? duration_us(track->reader.context, track->stream) : -1;
	int64_t from = duration >= 0 ? FFMIN(time_us, duration) : time_us;
	bool jumped = false;
	struct places places = {-1, -1, false};
	// a jump lands some packets off behind a damaged part of an ADTS file, and inside a frame of a program stream's sound
	bool jumps = track->reader.context && !is(track->reader.context, "aac") && !(track->sound && is(track->reader.context, "mpeg"));
	if (jumps) {
		// a demuxer may land behind the place, or between two sync samples
		for (int64_t back = 0; from - back > 0 && !jumped; back = back ? back * 4 : FIRST_BACK_US) {
			if (!jump(track, from - back))
				break;
			places = look(track, time_us);
			jumped = places.before >= 0;
			if (jumped)
				from -= back;
		}
	}
	if (!jumped) {
		restart(track);
		places = look(track, time_us);
	}

	bool after = places.after >= 0;
	if (after && places.before >= 0 && mode != MEDIA_PLAYER_SEEK_NEXT_SYNC)
		after = mode == MEDIA_PLAYER_SEEK_CLOSEST_SYNC && places.after - time_us <= time_us - places.before;
	track->ended = false;
	if (places.after >= 0 && (after || places.before == places.after)) {
		track->pending = true;
		return;
	}
	if (places.before < 0 || (mode == MEDIA_PLAYER_SEEK_NEXT_SYNC && places.after < 0)) {
		track->pending = false;
		track->ended = true;
		return;
	}
	if (places.held) {
		swap_packets(track);
		track->pending = true;
		track->has_next = places.after >= 0;
		return;
	}
	// the same jump again may land elsewhere: Ogg's goes by an index that grows while it reads
	if (!jumped || !jump(track, from) || !find(track, places.before)) {
		restart(track);
		track->ended = !find(track, places.before);
	}
}

static void units_to_start_codes(struct bytes *to, const uint8_t *data, size_t size, int nal_length)
{
	const uint8_t *end = data + size;
	while (end - data >= nal_length) {
		size_t length = 0;
		for (int i = 0; i < nal_length; i++)
			length = length << 8 | *data++;
		if (length > (size_t)(end - data))
			return;
		if (length)
			append_unit(to, data, length);
		data += length;
	}
}

static int16_t sample_16(const struct pcm *pcm, const uint8_t *from)
{
	uint64_t bits = 0;
	for (int i = 0; i < pcm->bytes; i++)
		bits = bits << 8 | from[pcm->big_endian ? i : pcm->bytes - 1 - i];
	if (pcm->kind == FLOAT) {
		double value = pcm->bytes == 4 ? av_int2float((uint32_t)bits) : av_int2double(bits);
		return isnan(value) ? INT16_MIN : (int16_t)lrint(FFMAX(INT16_MIN, FFMIN(value * 32768, INT16_MAX)));
	}
	uint16_t top = pcm->bytes == 1 ? bits << 8 : bits >> (pcm->bytes - 2) * 8;
	return (int16_t)(pcm->kind == UNSIGNED ? top ^ 0x8000 : top);
}

static void pcm_to_16(struct bytes *to, const struct pcm *pcm, const uint8_t *data, size_t size)
{
	int16_t some[512];
	int n = 0;
	for (; size >= (size_t)pcm->bytes; data += pcm->bytes, size -= pcm->bytes) {
		some[n++] = sample_16(pcm, data);
		if (n == N(some)) {
			append(to, some, sizeof(some));
			n = 0;
		}
	}
	append(to, some, n * sizeof(*some));
}

enum media_track_result media_track_read(struct media_track *track, struct media_sample *sample)
{
	if (track->ended)
		return MEDIA_TRACK_END;
	if (!track->pending && track->has_next) {
		swap_packets(track);
		track->has_next = false;
	} else if (!track->pending && !read_packet(track)) {
		track->ended = true;
		return MEDIA_TRACK_END;
	}
	track->pending = false;
	if (has_time(track))
		track->time_us = packet_time_us(track);

	const struct track_info *info = track->info;
	const uint8_t *data = track->packet->data;
	size_t size = track->packet->size;
	struct bytes *converted = &track->converted;
	converted->size = 0;
	if (info->nal_length) {
		units_to_start_codes(converted, data, size, info->nal_length);
	} else if (info->pcm) {
		pcm_to_16(converted, info->pcm, data, size);
	} else if (track->stream->codecpar->codec_id == AV_CODEC_ID_VORBIS) {
		append(converted, data, size);
		append(converted, "\xff\xff\xff\xff", 4); // AOSP's decoder reads the page's count of samples here
	} else {
		if (info->adts && has_adts(data, size)) {
			size_t header = data[1] & 1 ? 7 : 9; // 9: with a checksum
			data += FFMIN(header, size);
			size -= FFMIN(header, size);
		}
		*sample = (struct media_sample){data, size, track->time_us, packet_sync(track)};
		return MEDIA_TRACK_SAMPLE;
	}
	*sample = (struct media_sample){converted->data, converted->size, track->time_us, packet_sync(track)};
	return MEDIA_TRACK_SAMPLE;
}

struct metadata {
	struct media_metadata public; // first
	char *texts[7];
	int n_texts;
	void *picture;
};

static const char *keep(struct metadata *metadata, char *text)
{
	return metadata->texts[metadata->n_texts++] = text;
}

// a malloc'd copy; NULL for none and for an empty one
static char *tag(const AVFormatContext *context, const char *key)
{
	const AVDictionaryEntry *entry = av_dict_get(context->metadata, key, NULL, 0);
	for (unsigned i = 0; !entry && is(context, "ogg") && i < context->nb_streams; i++)
		entry = av_dict_get(context->streams[i]->metadata, key, NULL, 0);
	return entry && *entry->value ? strdup(entry->value) : NULL;
}

static bool is_webm(int fd)
{
	uint8_t head[64];
	ssize_t n = pread(fd, head, sizeof(head), 0);
	return n > 0 && memmem(head, n, "\x42\x82\x84webm", 7); // the element DocType
}

static const char *file_type(const struct media_extractor *extractor, const AVFormatContext *context, bool video)
{
	static const char *const OWN[][2] = {
		{"aac", "audio/aac-adts"}, {"amr", "audio/amr"}, {"flac", "audio/flac"}, {"mp3", "audio/mpeg"},
		{"mpeg", "video/mp2p"}, {"mpegts", "video/mp2ts"}, {"ogg", "audio/ogg"}, {"wav", "audio/x-wav"},
	};
	for (int i = 0; i < N(OWN); i++)
		if (is(context, OWN[i][0]))
			return OWN[i][1];
	if (is(context, "mov"))
		return video ? "video/mp4" : "audio/mp4";
	if (is(context, "matroska"))
		return is_webm(extractor->fd) ? "video/webm" : video ? "video/x-matroska" : "audio/x-matroska";
	return extractor->formats[0].mime;
}

// clockwise
static int rotation(const AVCodecParameters *params)
{
	const AVPacketSideData *matrix =
	    av_packet_side_data_get(params->coded_side_data, params->nb_coded_side_data, AV_PKT_DATA_DISPLAYMATRIX);
	double angle = matrix ? av_display_rotation_get((const int32_t *)matrix->data) : 0; // counterclockwise
	return isnan(angle) ? 0 : (((int)lrint(-angle / 90) % 4 + 4) % 4) * 90;
}

static void find_picture(struct metadata *metadata, const AVFormatContext *context)
{
	for (unsigned i = 0; i < context->nb_streams && !metadata->picture; i++) {
		const AVPacket *cover = &context->streams[i]->attached_pic;
		if (!(context->streams[i]->disposition & AV_DISPOSITION_ATTACHED_PIC) || cover->size <= 0)
			continue;
		metadata->picture = malloc(cover->size);
		if (!metadata->picture)
			return;
		memcpy(metadata->picture, cover->data, cover->size);
		metadata->public.picture = metadata->picture;
		metadata->public.picture_size = cover->size;
	}
}

struct media_metadata *media_metadata_open(const char *path)
{
	struct reader reader;
	struct media_extractor *extractor = open_file(path, &reader);
	if (!extractor)
		return NULL;
	const AVFormatContext *context = reader.context;
	struct metadata *metadata = calloc(1, sizeof(*metadata));
	if (!metadata)
		abort();
	struct media_metadata *public = &metadata->public;
	for (int i = 0; i < extractor->n; i++) {
		const struct media_track_format *format = &extractor->formats[i];
		const AVCodecParameters *params = context->streams[extractor->infos[i].stream]->codecpar;
		public->duration_us = FFMAX(public->duration_us, format->duration_us);
		if (strncmp(format->mime, "video/", 6)) {
			public->audio = true;
			public->bit_rate = params->bit_rate;
		} else if (!public->video) {
			public->video = true;
			public->width = format->width;
			public->height = format->height;
			public->rotation = rotation(params);
		}
	}
	if (extractor->n > 1 || public->video)
		public->bit_rate = 0;
	if (!extractor->n && context->duration > 0)
		public->duration_us = context->duration;
	public->mime = file_type(extractor, context, public->video);
	public->title = keep(metadata, tag(context, "title"));
	public->artist = keep(metadata, tag(context, "artist"));
	public->album = keep(metadata, tag(context, "album"));
	public->album_artist = keep(metadata, tag(context, "album_artist"));
	public->genre = keep(metadata, tag(context, "genre"));
	public->track = keep(metadata, tag(context, "track"));
	char *year = tag(context, "year");
	if (!year)
		year = tag(context, "date");
	if (year && (is(context, "mp3") || is(context, "aac")) && strlen(year) > 4)
		year[4] = '\0';
	public->year = keep(metadata, year);
	find_picture(metadata, context);
	close_reader(&reader);
	media_extractor_close(extractor);
	return public;
}

void media_metadata_close(struct media_metadata *public)
{
	struct metadata *metadata = (struct metadata *)public;
	for (int i = 0; i < metadata->n_texts; i++)
		free(metadata->texts[i]);
	free(metadata->picture);
	free(metadata);
}
