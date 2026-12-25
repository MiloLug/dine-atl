/* SPDX-License-Identifier: MIT */
/* gtk's extractor on clip_mp4.mp4 (ten pictures, sync ones at 0, 0.4 and 0.8 s, beside a 440 Hz tone) and the
 * media APK's other sounds, in their own files and in further containers made here with FFmpeg's muxers. The
 * metadata of its tags_* files, which hold the same tags and cover, and of clip_turned.mp4. */

#include <fcntl.h>
#include <libavformat/avformat.h>
#include <libavutil/intreadwrite.h>
#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "src/slots/media.h"

#define MAX_SAMPLES 256
#define N(array) (int)(sizeof(array) / sizeof(*(array)))

static int failures;
static const char *subject = "";
static char dir[] = "/tmp/dine-extractor-XXXXXX";

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		fprintf(stderr, "FAIL: %s: %s\n", subject, what);
	}
}

static const char *raw(const char *name)
{
	static char path[512];
	snprintf(path, sizeof(path), RAW "/%s", name);
	return path;
}

static const char *made(const char *name)
{
	static char path[512];
	snprintf(path, sizeof(path), "%s/%s", dir, name);
	return path;
}

static void must(int error)
{
	if (error < 0) {
		fprintf(stderr, "%s: making the file: %s\n", subject, av_err2str(error));
		exit(1);
	}
}

static size_t read_file(const char *path, void *data, size_t room)
{
	FILE *in = fopen(path, "rb");
	if (!in) {
		perror(path);
		exit(1);
	}
	size_t size = fread(data, 1, room, in);
	fclose(in);
	return size;
}

static void write_file(const char *path, const void *data, size_t size)
{
	FILE *out = fopen(path, "wb");
	if (!out || fwrite(data, 1, size, out) != size || fclose(out)) {
		perror(path);
		exit(1);
	}
}

struct samples {
	int n;
	int64_t time_us[MAX_SAMPLES];
	bool sync[MAX_SAMPLES];
	size_t size[MAX_SAMPLES], bytes;
	uint8_t data[256 * 1024];
};

static void read_all(struct media_track *track, struct samples *samples)
{
	struct media_sample sample;
	samples->n = 0;
	samples->bytes = 0;
	while (samples->n < MAX_SAMPLES && media_track_read(track, &sample) == MEDIA_TRACK_SAMPLE && samples->bytes + sample.size <= sizeof(samples->data)) {
		samples->time_us[samples->n] = sample.time_us;
		samples->sync[samples->n] = sample.sync;
		samples->size[samples->n++] = sample.size;
		memcpy(samples->data + samples->bytes, sample.data, sample.size);
		samples->bytes += sample.size;
	}
	check(media_track_read(track, &sample) == MEDIA_TRACK_END, "the end stays the end");
}

static struct media_extractor *opened(const char *path, int tracks, const struct media_track_format **formats)
{
	struct media_extractor *extractor = media_extractor_open(path);
	if (!extractor) {
		check(false, "opens");
		exit(1);
	}
	int n = media_extractor_tracks(extractor, formats);
	check(n == tracks, "every track");
	if (n < tracks)
		exit(1);
	return extractor;
}

// the samples of one track of the file at path
static struct samples *samples_of(const char *path, int tracks, int index)
{
	static struct samples both[2];
	static int turn;
	struct samples *samples = &both[turn++ % 2];
	const struct media_track_format *formats;
	struct media_extractor *extractor = opened(path, tracks, &formats);
	struct media_track *track = media_track_open(extractor, index);
	read_all(track, samples);
	media_track_close(track);
	media_extractor_close(extractor);
	return samples;
}

static bool near(int64_t a, int64_t b, int64_t by)
{
	return llabs(a - b) <= by;
}

// how many units with start codes data holds, and the types of the first ones
static int units(const uint8_t *data, size_t size, int *types, int room)
{
	int n = 0;
	for (size_t i = 0; i + 4 < size; i++)
		if (AV_RB32(data + i) == 1 && n++ < room)
			types[n - 1] = data[i + 4] & 0x1f;
	return n;
}

static void formats_of_the_clip(void)
{
	subject = "clip";
	const struct media_track_format *formats;
	struct media_extractor *extractor = opened(raw("clip_mp4.mp4"), 2, &formats);
	const struct media_track_format *video = &formats[0], *audio = &formats[1];
	check(!strcmp(video->mime, "video/avc") && video->width == 160 && video->height == 120 && video->frame_rate == 10, "the picture's format");
	check(near(video->duration_us, 1000000, 1000) && near(audio->duration_us, 1000000, 50000), "the lengths");
	check(!strcmp(audio->mime, "audio/mp4a-latm") && audio->rate == 44100 && audio->channels == 2, "the sound's format");
	check(video->language && !strcmp(video->language, "und"), "the language");
	int type = 0;
	check(units(video->csd[0].data, video->csd[0].size, &type, 1) == 1 && type == 7, "csd-0 is the SPS behind a start code");
	check(units(video->csd[1].data, video->csd[1].size, &type, 1) == 1 && type == 8, "csd-1 is the PPS behind a start code");
	const uint8_t *config = audio->csd[0].data;
	check(audio->csd[0].size >= 2 && config[0] == 0x12 && config[1] == 0x10, "AAC-LC, 44100 Hz, stereo");
	check(!audio->csd[1].size, "one csd for AAC");
	media_extractor_close(extractor);
}

static void samples_of_the_clip(void)
{
	subject = "clip's pictures";
	const struct media_track_format *formats;
	struct media_extractor *extractor = opened(raw("clip_mp4.mp4"), 2, &formats);
	struct samples *video = samples_of(raw("clip_mp4.mp4"), 2, 0);
	size_t largest = 0, at = 0;
	bool seen[10] = {0};
	check(video->n == 10, "every picture");
	for (int i = 0; i < video->n; at += video->size[i++]) {
		int types[8];
		int n = units(video->data + at, video->size[i], types, N(types));
		check(n > 0 && AV_RB32(video->data + at) == 1, "starts with a start code");
		check(types[n - 1] == (video->sync[i] ? 5 : 1), "one slice, an IDR's where it says sync");
		check(video->sync[i] == (i % 4 == 0), "the sync samples");
		int tenth = (int)((video->time_us[i] + 1000) / 100000);
		if (tenth >= 0 && tenth < 10 && near(video->time_us[i], tenth * 100000, 1))
			seen[tenth] = true;
		if (video->size[i] > largest)
			largest = video->size[i];
	}
	for (int i = 0; i < 10; i++)
		check(seen[i], "a picture for each tenth of a second");
	check(formats[0].max_sample >= (int)largest && formats[0].max_sample < (int)largest + 100, "max_sample");

	subject = "clip's sound";
	struct samples *audio = samples_of(raw("clip_mp4.mp4"), 2, 1);
	check(audio->n == 45 || audio->n == 44, "every packet");
	for (int i = 0; i < audio->n; i++)
		check(audio->sync[i] && near(audio->time_us[i], i * 1024 * 1000000LL / 44100, 1), "a packet each 1024 frames, from 0 on");
	media_extractor_close(extractor);
}

static int64_t seek(struct media_track *track, int64_t time_us, enum media_player_seek_mode mode)
{
	struct media_sample sample;
	media_track_seek(track, time_us, mode);
	if (media_track_read(track, &sample) != MEDIA_TRACK_SAMPLE) {
		check(media_track_read(track, &sample) == MEDIA_TRACK_END, "past the end stays there");
		return -1;
	}
	check(sample.sync, "a seek ends at a sync sample");
	return sample.time_us;
}

static void seeks(const char *path, int tracks, int index, int64_t by)
{
	static const struct {
		int64_t time_us, previous, next, closest;
	} rows[] = {
		{500000, 400000, 800000, 400000},
		{0, 0, 0, 0},
		{-5, 0, 0, 0},
		{399000, 0, 400000, 400000},
		{430000, 400000, 800000, 400000},
		{100000, 0, 400000, 0},
		{650000, 400000, 800000, 800000},
		{850000, 800000, -1, 800000},
		{5000000, 800000, -1, 800000},
		{INT64_MAX, 800000, -1, 800000},
		{300000, 0, 400000, 400000},
	};
	const struct media_track_format *formats;
	struct media_extractor *extractor = opened(path, tracks, &formats);
	struct media_track *track = media_track_open(extractor, index), *other = media_track_open(extractor, index);
	for (int i = 0; i < N(rows); i++) {
		int64_t to[] = {seek(track, rows[i].time_us, MEDIA_PLAYER_SEEK_PREVIOUS_SYNC), seek(track, rows[i].time_us, MEDIA_PLAYER_SEEK_NEXT_SYNC),
		                seek(track, rows[i].time_us, MEDIA_PLAYER_SEEK_CLOSEST_SYNC)};
		bool ok = near(to[0], rows[i].previous, by) && near(to[1], rows[i].next, by) && near(to[2], rows[i].closest, by);
		check(ok, "a seek");
		if (!ok)
			fprintf(stderr, "to %lld: previous %lld, next %lld, closest %lld\n", (long long)rows[i].time_us, (long long)to[0], (long long)to[1],
			        (long long)to[2]);
	}
	// a sync sample's own time finds it in every mode
	struct samples *all = samples_of(path, tracks, index);
	for (int i = 0; i < all->n; i++)
		for (int mode = 0; all->sync[i] && mode < 3; mode++)
			check(seek(track, all->time_us[i], mode) == all->time_us[i], "a seek to a sample's time");
	seek(track, 500000, MEDIA_PLAYER_SEEK_PREVIOUS_SYNC);
	struct media_sample sample;
	check(media_track_read(track, &sample) == MEDIA_TRACK_SAMPLE && !sample.sync && sample.time_us > 400000, "reads on from there");
	check(media_track_read(other, &sample) == MEDIA_TRACK_SAMPLE && near(sample.time_us, 0, by), "another reading keeps its place");
	media_track_close(track);
	media_track_close(other);
	media_extractor_close(extractor);
}

// every packet of a sound is a sync sample
static void sound_seeks(const char *path, int tracks, int index)
{
	struct samples *all = samples_of(path, tracks, index);
	const struct media_track_format *formats;
	struct media_extractor *extractor = opened(path, tracks, &formats);
	struct media_track *track = media_track_open(extractor, index);
	for (int i = all->n - 1; i > 1; i -= 3) {
		int64_t at = all->time_us[i], before = all->time_us[i - 1], third = before + (at - before) / 3;
		check(seek(track, at, MEDIA_PLAYER_SEEK_PREVIOUS_SYNC) == at, "a packet's own time");
		check(seek(track, third, MEDIA_PLAYER_SEEK_PREVIOUS_SYNC) == before, "the packet before");
		check(seek(track, third, MEDIA_PLAYER_SEEK_NEXT_SYNC) == at, "the packet after");
		check(seek(track, third, MEDIA_PLAYER_SEEK_CLOSEST_SYNC) == before, "the nearest packet");
	}
	for (int mode = 0; mode < 3; mode++) {
		struct media_sample sample;
		int n = 0;
		media_track_seek(track, 0, mode);
		while (media_track_read(track, &sample) == MEDIA_TRACK_SAMPLE)
			n++;
		check(n == all->n, "every packet again from 0 on");
	}
	media_track_close(track);
	media_extractor_close(extractor);
}

// the packets of the file at from in another container
static void remux(const char *from, const char *to, const char *format, const char *flags)
{
	AVFormatContext *in = NULL, *out = NULL;
	AVPacket *packet = av_packet_alloc();
	AVDictionary *options = NULL;
	must(avformat_open_input(&in, from, NULL, NULL));
	must(avformat_find_stream_info(in, NULL));
	must(avformat_alloc_output_context2(&out, NULL, format, to));
	for (unsigned i = 0; i < in->nb_streams; i++) {
		AVStream *stream = avformat_new_stream(out, NULL);
		must(avcodec_parameters_copy(stream->codecpar, in->streams[i]->codecpar));
		stream->codecpar->codec_tag = 0;
		stream->time_base = in->streams[i]->time_base;
		av_dict_set(&stream->metadata, "title", "a track's name", 0);
	}
	must(avio_open(&out->pb, to, AVIO_FLAG_WRITE));
	if (flags)
		av_dict_set(&options, "movflags", flags, 0);
	must(avformat_write_header(out, &options));
	while (av_read_frame(in, packet) >= 0) {
		av_packet_rescale_ts(packet, in->streams[packet->stream_index]->time_base, out->streams[packet->stream_index]->time_base);
		packet->pos = -1;
		must(av_interleaved_write_frame(out, packet));
	}
	must(av_write_trailer(out));
	avio_closep(&out->pb);
	avformat_free_context(out);
	avformat_close_input(&in);
	av_packet_free(&packet);
	av_dict_free(&options);
}

struct made_packet {
	const uint8_t *data;
	int size, duration; // in 1 / rate s
};

// one stream of n packets, the first at time
static void mux(const char *to, const char *format, const AVCodecParameters *params, int rate, int64_t time, const struct made_packet *packets, int n)
{
	AVFormatContext *out = NULL;
	AVPacket *packet = av_packet_alloc();
	must(avformat_alloc_output_context2(&out, NULL, format, to));
	AVStream *stream = avformat_new_stream(out, NULL);
	must(avcodec_parameters_copy(stream->codecpar, params));
	stream->time_base = (AVRational){1, rate};
	must(avio_open(&out->pb, to, AVIO_FLAG_WRITE));
	must(avformat_write_header(out, NULL));
	for (int i = 0; i < n; i++) {
		must(av_new_packet(packet, packets[i].size));
		memcpy(packet->data, packets[i].data, packets[i].size);
		packet->pts = packet->dts = time;
		packet->duration = packets[i].duration;
		packet->flags = AV_PKT_FLAG_KEY;
		time += packets[i].duration;
		av_packet_rescale_ts(packet, (AVRational){1, rate}, stream->time_base);
		must(av_interleaved_write_frame(out, packet));
	}
	must(av_write_trailer(out));
	avio_closep(&out->pb);
	avformat_free_context(out);
	av_packet_free(&packet);
}

static AVCodecParameters *parameters(enum AVMediaType type, enum AVCodecID id, const void *data, int size)
{
	AVCodecParameters *params = avcodec_parameters_alloc();
	params->codec_type = type;
	params->codec_id = id;
	if (size) {
		params->extradata = av_mallocz(size + AV_INPUT_BUFFER_PADDING_SIZE);
		memcpy(params->extradata, data, size);
		params->extradata_size = size;
	}
	return params;
}

// the packets of a packets_<type>.bin
static struct {
	uint8_t bytes[64 * 1024];
	int rate, channels, csd_size, n;
	const uint8_t *csd;
	struct made_packet packets[MAX_SAMPLES];
	const uint8_t *first; // the packets without their sizes, joined
	size_t size;
} file;

static void load(const char *name, int duration)
{
	static uint8_t joined[64 * 1024];
	const uint8_t *at = file.bytes, *end = at + read_file(raw(name), file.bytes, sizeof(file.bytes));
	file.rate = (int)AV_RB32(at);
	file.channels = (int)AV_RB32(at + 4);
	file.csd_size = (int)AV_RB32(at + 8);
	file.csd = at + 12;
	at += 12 + file.csd_size;
	file.size = 0;
	for (file.n = 0; at < end; file.n++) {
		int size = (int)AV_RB32(at);
		file.packets[file.n] = (struct made_packet){at + 4, size, duration};
		memcpy(joined + file.size, at + 4, size);
		file.size += size;
		at += 4 + size;
	}
	file.first = joined;
}

static bool same(const struct samples *a, const struct samples *b)
{
	return a->n == b->n && a->bytes == b->bytes && !memcmp(a->data, b->data, a->bytes);
}

static void containers(void)
{
	static const struct {
		const char *name, *format, *flags;
		int64_t by; // its times' grain
	} rows[] = {
		{"clip.mkv", "matroska", NULL, 1000},
		{"fragmented.mp4", "mp4", "frag_keyframe+delay_moov", 1000},
		{"clip.ts", "mpegts", NULL, 24000}, // from the earliest sample on, here a packet of the sound
	};
	for (int i = 0; i < N(rows); i++) {
		subject = rows[i].name;
		remux(raw("clip_mp4.mp4"), made(rows[i].name), rows[i].format, rows[i].flags);
		const struct media_track_format *formats;
		struct media_extractor *extractor = opened(made(rows[i].name), 2, &formats);
		check(!strcmp(formats[0].mime, "video/avc") && !strcmp(formats[1].mime, "audio/mp4a-latm"), "the types");
		const struct media_track_format *clip;
		struct media_extractor *original = opened(raw("clip_mp4.mp4"), 2, &clip);
		for (int k = 0; k < 2; k++)
			check(formats[0].csd[k].size == clip[0].csd[k].size && !memcmp(formats[0].csd[k].data, clip[0].csd[k].data, clip[0].csd[k].size),
			      "the picture's csd");
		media_extractor_close(original);
		const uint8_t *config = formats[1].csd[0].data;
		check(formats[1].csd[0].size >= 2 && config[0] == 0x12 && config[1] == 0x10, "the sound's csd");
		check(near(formats[0].duration_us, 1000000, 110000), "the length");
		struct samples *sound = samples_of(raw("clip_mp4.mp4"), 2, 1), *here = samples_of(made(rows[i].name), 2, 1);
		check(same(sound, here), "the sound's packets, without ADTS headers");
		check(here->time_us[0] <= rows[i].by && near(here->time_us[10] - here->time_us[0], sound->time_us[10] - sound->time_us[0], 24000), "their times");
		if (!strcmp(rows[i].format, "mp4"))
			check(formats[0].max_sample >= 160 * 120 * 3 / 2 && formats[1].max_sample >= 128 * 1024, "max_sample without an index");
		media_extractor_close(extractor);
		seeks(made(rows[i].name), 2, 0, rows[i].by);
		sound_seeks(made(rows[i].name), 2, 1);
	}
}

static void sounds(void)
{
	const struct media_track_format *formats;
	struct media_extractor *extractor;
	struct samples *samples;

	subject = "mp3";
	extractor = opened(raw("tone_mp3.mp3"), 1, &formats);
	check(!strcmp(formats->mime, "audio/mpeg") && formats->rate == 44100 && formats->channels == 2 && !formats->csd[0].size, "the format");
	check(formats->max_sample >= 128 * 1024 && !formats->language, "a bound, and no word of a language");
	media_extractor_close(extractor);
	samples = samples_of(raw("tone_mp3.mp3"), 1, 0);
	check(samples->n >= 39 && samples->time_us[0] == 0 && samples->time_us[1] == 26122, "a packet each 1152 frames");
	check(samples->data[0] == 0xff, "whole MP3 frames");
	sound_seeks(raw("tone_mp3.mp3"), 1, 0);

	subject = "adts";
	remux(raw("tone_m4a.m4a"), made("tone.aac"), "adts", NULL);
	extractor = opened(made("tone.aac"), 1, &formats);
	const uint8_t *config = formats->csd[0].data;
	check(formats->csd[0].size == 2 && config[0] == 0x12 && config[1] == 0x10, "csd-0 from the ADTS header");
	media_extractor_close(extractor);
	check(same(samples_of(raw("tone_m4a.m4a"), 1, 0), samples_of(made("tone.aac"), 1, 0)), "the packets of the m4a");
	sound_seeks(made("tone.aac"), 1, 0);

	subject = "opus";
	load("packets_opus.bin", 960);
	AVCodecParameters *params = parameters(AVMEDIA_TYPE_AUDIO, AV_CODEC_ID_OPUS, file.csd, file.csd_size);
	params->sample_rate = 48000;
	av_channel_layout_default(&params->ch_layout, 2);
	params->initial_padding = 312;
	mux(made("tone.opus"), "ogg", params, 48000, -312, file.packets, file.n);
	avcodec_parameters_free(&params);
	extractor = opened(made("tone.opus"), 1, &formats);
	check(!strcmp(formats->mime, "audio/opus") && formats->rate == 48000, "the format");
	check(formats->csd[0].size == 19 && !memcmp(formats->csd[0].data, "OpusHead", 8), "csd-0 is the OpusHead");
	check(formats->csd[1].size == 8 && *(const int64_t *)formats->csd[1].data == 6500000, "csd-1 is the pre-skip in ns");
	check(formats->csd[2].size == 8 && *(const int64_t *)formats->csd[2].data == 80000000, "csd-2 is the preroll in ns");
	media_extractor_close(extractor);
	samples = samples_of(made("tone.opus"), 1, 0);
	check(samples->n == file.n && samples->bytes == file.size && !memcmp(samples->data, file.first, file.size), "every packet");
	check(samples->time_us[0] == 0 && near(samples->time_us[1], 13500, 1), "the pre-skip lies before 0");
	sound_seeks(made("tone.opus"), 1, 0);

	subject = "sound with an edit list";
	load("packets_aac.bin", 1024);
	params = parameters(AVMEDIA_TYPE_AUDIO, AV_CODEC_ID_AAC, file.csd, file.csd_size);
	params->sample_rate = 44100;
	av_channel_layout_default(&params->ch_layout, 2);
	// long enough for FFmpeg to drop packets: it keeps the last second before the edit, 43 packets
	struct made_packet packets[120];
	for (int i = 0; i < N(packets); i++)
		packets[i] = file.packets[i % file.n];
	for (int start = -80; start <= 80; start += 160) {
		mux(made("edited.m4a"), "mp4", params, 44100, start * 1024, packets, N(packets));
		samples = samples_of(made("edited.m4a"), 1, 0);
		check(samples->n == N(packets), "every packet");
		for (int i = 0; i < samples->n; i++)
			check(near(samples->time_us[i], i * 1024 * 1000000LL / 44100, 1), "times from 0 on");
		sound_seeks(made("edited.m4a"), 1, 0);
	}
	avcodec_parameters_free(&params);

	subject = "flac";
	load("packets_flac.bin", 20000);
	params = parameters(AVMEDIA_TYPE_AUDIO, AV_CODEC_ID_FLAC, file.csd + 8, 34);
	params->sample_rate = 44100;
	av_channel_layout_default(&params->ch_layout, 2);
	mux(made("tone.flac"), "flac", params, 44100, 0, file.packets, file.n);
	avcodec_parameters_free(&params);
	extractor = opened(made("tone.flac"), 1, &formats);
	const uint8_t *flac = formats->csd[0].data;
	check(!strcmp(formats->mime, "audio/flac") && formats->csd[0].size == 42 && !memcmp(flac, "fLaC\x80\0\0\x22", 8), "csd-0 is the marker and STREAMINFO");
	check(!memcmp(flac + 18, file.csd + 18, 8), "of this file"); // rate, channels and length
	media_extractor_close(extractor);
	samples = samples_of(made("tone.flac"), 1, 0);
	check(samples->n == file.n && samples->bytes == file.size && !memcmp(samples->data, file.first, file.size), "every packet");
	sound_seeks(raw("tags_flac.flac"), 1, 0);

	subject = "vorbis";
	remux(raw("blip_ogg.ogg"), made("blip.mkv"), "matroska", NULL);
	const char *const paths[] = {raw("blip_ogg.ogg"), made("blip.mkv")};
	for (int i = 0; i < 2; i++) {
		extractor = opened(paths[i], 1, &formats);
		check(!strcmp(formats->mime, "audio/vorbis"), "the type");
		check(formats->csd[0].size == 30 && !memcmp(formats->csd[0].data, "\x01vorbis", 7), "csd-0 is the first header");
		check(formats->csd[1].size > 100 && !memcmp(formats->csd[1].data, "\x05vorbis", 7), "csd-1 is the third");
		media_extractor_close(extractor);
		samples = samples_of(paths[i], 1, 0);
		check(samples->n > 5 && samples->time_us[0] == 0 && samples->size[0] == 37 + 4 && (int32_t)AV_RL32(samples->data + 37) == -1, "-1 behind a packet");
	}

	subject = "wav";
	extractor = opened(raw("blip_wav.wav"), 1, &formats);
	check(!strcmp(formats->mime, "audio/raw") && formats->rate == 22050 && formats->channels == 1, "the format");
	media_extractor_close(extractor);
	check(samples_of(raw("blip_wav.wav"), 1, 0)->bytes == 11068 - 44, "every frame");

	subject = "large wav";
	static uint8_t silence[1024 * 1024];
	params = parameters(AVMEDIA_TYPE_AUDIO, AV_CODEC_ID_PCM_S24LE, NULL, 0);
	params->sample_rate = 192000;
	params->bits_per_coded_sample = 24;
	params->block_align = 24;
	av_channel_layout_default(&params->ch_layout, 8);
	mux(made("large.wav"), "wav", params, 192000, 0, &(struct made_packet){silence, sizeof(silence) / 24 * 24, sizeof(silence) / 24}, 1);
	avcodec_parameters_free(&params);
	extractor = opened(made("large.wav"), 1, &formats);
	struct media_track *track = media_track_open(extractor, 0);
	struct media_sample sample;
	size_t largest = 0;
	while (media_track_read(track, &sample) == MEDIA_TRACK_SAMPLE)
		largest = sample.size > largest ? sample.size : largest;
	check(largest > 128 * 1024 * 11 / 10 && (int)largest <= formats->max_sample, "max_sample holds each");
	media_track_close(track);
	media_extractor_close(extractor);
}

static void pcm(void)
{
	static const uint8_t u8[] = {0, 128, 255}, s24[] = {0xff, 0x34, 0x12, 0, 0, 0x80, 0xff, 0xff, 0xff}, s32[] = {1, 2, 0x34, 0x12, 0, 0, 0, 0x80, 0xff, 0xff, 0xff, 0xff};
	static const float f32[] = {0.5f, -2, 2}, nan[] = {0.25f, 0, -1};
	static const uint8_t be[] = {0x12, 0x34, 0x80, 0, 0xff, 0xff};
	static const struct {
		const char *name, *format;
		enum AVCodecID id;
		const void *data;
		int size;
		int16_t wanted[3];
	} rows[] = {
		{"u8.wav", "wav", AV_CODEC_ID_PCM_U8, u8, sizeof(u8), {-32768, 0, 32512}},
		{"s24.wav", "wav", AV_CODEC_ID_PCM_S24LE, s24, sizeof(s24), {0x1234, -32768, -1}},
		{"s32.wav", "wav", AV_CODEC_ID_PCM_S32LE, s32, sizeof(s32), {0x1234, -32768, -1}},
		{"f32.wav", "wav", AV_CODEC_ID_PCM_F32LE, f32, sizeof(f32), {16384, -32768, 32767}},
		{"f32-2.wav", "wav", AV_CODEC_ID_PCM_F32LE, nan, sizeof(nan), {8192, 0, -32768}},
		{"s16be.mov", "mov", AV_CODEC_ID_PCM_S16BE, be, sizeof(be), {0x1234, -32768, -1}},
	};
	for (int i = 0; i < N(rows); i++) {
		subject = rows[i].name;
		AVCodecParameters *params = parameters(AVMEDIA_TYPE_AUDIO, rows[i].id, NULL, 0);
		params->sample_rate = 8000;
		params->bits_per_coded_sample = av_get_bits_per_sample(rows[i].id);
		params->block_align = params->bits_per_coded_sample / 8;
		av_channel_layout_default(&params->ch_layout, 1);
		mux(made(rows[i].name), rows[i].format, params, 8000, 0, &(struct made_packet){rows[i].data, rows[i].size, 3}, 1);
		avcodec_parameters_free(&params);
		struct samples *samples = samples_of(made(rows[i].name), 1, 0);
		check(samples->bytes == 6 && !memcmp(samples->data, rows[i].wanted, 6), "as 16-bit");
	}
}

// codec data and units that only look like HEVC's: an array each for VPS, SPS and PPS, units with 2-byte lengths
static void hevc(void)
{
	static const uint8_t data[] = {
		1, 1, 0x60, 0, 0, 0, 0x90, 0, 0, 0, 0, 0, 30, 0xf0, 0, 0xfc, 0xfd, 0xf8, 0xf8, 0, 0, 0x0d, 3, //
		0xa0, 0, 1, 0, 3, 0x40, 1, 7, 0xa1, 0, 1, 0, 4, 0x42, 1, 8, 9, 0xa2, 0, 1, 0, 3, 0x44, 1, 10,
	};
	static const uint8_t csd[] = {0, 0, 0, 1, 0x40, 1, 7, 0, 0, 0, 1, 0x42, 1, 8, 9, 0, 0, 0, 1, 0x44, 1, 10};
	static const uint8_t packet[] = {0, 3, 0x26, 1, 1, 0, 0, 0, 2, 0x28, 1}, broken[] = {0, 3, 0x26, 1, 2, 0, 9, 1};
	static const uint8_t wanted[] = {0, 0, 0, 1, 0x26, 1, 1, 0, 0, 0, 1, 0x28, 1, 0, 0, 0, 1, 0x26, 1, 2};
	subject = "hevc";
	AVCodecParameters *params = parameters(AVMEDIA_TYPE_VIDEO, AV_CODEC_ID_HEVC, data, sizeof(data));
	params->width = params->height = 64;
	mux(made("hevc.mp4"), "mp4", params, 10, 0, (struct made_packet[]){{packet, sizeof(packet), 1}, {broken, sizeof(broken), 1}}, 2);
	avcodec_parameters_free(&params);
	const struct media_track_format *formats;
	struct media_extractor *extractor = opened(made("hevc.mp4"), 1, &formats);
	check(!strcmp(formats->mime, "video/hevc"), "the type");
	check(formats->csd[0].size == sizeof(csd) && !memcmp(formats->csd[0].data, csd, sizeof(csd)), "csd-0 holds every parameter set");
	media_extractor_close(extractor);
	struct samples *samples = samples_of(made("hevc.mp4"), 1, 0);
	check(samples->n == 2 && samples->bytes == sizeof(wanted) && !memcmp(samples->data, wanted, sizeof(wanted)), "start codes; an empty and a broken unit left out");

	uint8_t bytes[4096];
	size_t size = read_file(made("hevc.mp4"), bytes, sizeof(bytes));
	const uint8_t last[] = {0, 3, 0x44, 1, 10}; // the PPS behind its length
	for (size_t i = 0; i + sizeof(last) <= size; i++)
		if (!memcmp(bytes + i, last, sizeof(last)))
			bytes[i + 1] = 4;
	write_file(made("hevc.mp4"), bytes, size);
	extractor = opened(made("hevc.mp4"), 1, &formats);
	check(formats->csd[0].size == sizeof(csd) - 7, "a set that reaches past the end is left out");
	media_extractor_close(extractor);
}

// by another name, as long as the first
static void rename_all(uint8_t *bytes, size_t size, const char *from, const char *to)
{
	int n = 0;
	for (size_t i = 0; i + 4 <= size; i++) {
		if (!memcmp(bytes + i, from, 4)) {
			memcpy(bytes + i, to, 4);
			n++;
		}
	}
	check(n > 0, "the atom to rename");
}

static void no_known_track(void)
{
	static uint8_t bytes[64 * 1024];
	subject = "ALAC";
	size_t size = read_file(raw("tags_m4a.m4a"), bytes, sizeof(bytes));
	rename_all(bytes, size, "mp4a", "alac");
	rename_all(bytes, size, "esds", "free");
	write_file(made("alac.m4a"), bytes, size);
	const struct media_track_format *formats;
	media_extractor_close(opened(made("alac.m4a"), 0, &formats));
	struct media_metadata *found = media_metadata_open(made("alac.m4a"));
	check(found && found->title && !strcmp(found->title, "Dine t\xc3\xa4g") && found->picture_size == 96, "its title and cover");
	check(found && found->mime && !strcmp(found->mime, "audio/mp4") && !found->audio && near(found->duration_us, 200000, 50000), "its type and length");
	if (found)
		media_metadata_close(found);
}

static void video_times(void)
{
	static const uint8_t picture[] = {0, 0, 1, 0xb6, 0x10};
	struct made_packet packets[10];
	AVCodecParameters *params = parameters(AVMEDIA_TYPE_VIDEO, AV_CODEC_ID_MPEG4, NULL, 0);
	params->width = params->height = 64;

	subject = "video with an edit list";
	for (int i = 0; i < N(packets); i++)
		packets[i] = (struct made_packet){picture, sizeof(picture), 1};
	mux(made("edited.mp4"), "mp4", params, 10, -5, packets, N(packets));
	struct samples *samples = samples_of(made("edited.mp4"), 1, 0);
	check(samples->n == N(packets), "the samples before the edit too");
	for (int i = 0; i < samples->n; i++)
		check(samples->time_us[i] == (i > 5 ? (i - 5) * 100000 : 0), "times from the edit on");

	subject = "video of a variable rate";
	for (int i = 0; i < N(packets); i++)
		packets[i].duration = i % 2 ? 1 : 5;
	mux(made("variable.mp4"), "mp4", params, 30, 0, packets, N(packets));
	const struct media_track_format *formats;
	struct media_extractor *extractor = opened(made("variable.mp4"), 1, &formats);
	check(formats->frame_rate == 10, "samples over duration");
	media_extractor_close(extractor);
	avcodec_parameters_free(&params);
}

static long long bytes_read(void)
{
	long long bytes = 0;
	FILE *io = fopen("/proc/self/io", "r");
	if (!io || fscanf(io, "rchar: %lld", &bytes) != 1)
		must(AVERROR(EIO));
	fclose(io);
	return bytes;
}

// n packets of packet_us in the size bytes at data, many times; a seek back reads at most 1/part of the file
static void long_sound(const char *name, const void *data, size_t size, int n, double packet_us, int part)
{
	enum { TIMES = 400 };
	subject = name;
	FILE *out = fopen(made(name), "wb");
	for (int i = 0; i < TIMES; i++)
		fwrite(data, 1, size, out);
	fclose(out);
	const struct media_track_format *formats;
	struct media_extractor *extractor = opened(made(name), 1, &formats);
	struct media_track *track = media_track_open(extractor, 0);
	long long whole = TIMES * (long long)size, before = bytes_read();
	// between two packets
	double far = packet_us * ((int)(n * TIMES * 0.9) + 0.5), near = packet_us * ((int)(n * TIMES * 0.6) + 0.5);
	double at = seek(track, (int64_t)far, MEDIA_PLAYER_SEEK_PREVIOUS_SYNC);
	check(at <= far && at > far - 2 * packet_us, "the packet before");
	check(bytes_read() - before < whole, "one pass at most");
	before = bytes_read();
	at = seek(track, (int64_t)near, MEDIA_PLAYER_SEEK_PREVIOUS_SYNC);
	check(at <= near && at > near - 2 * packet_us, "the packet before, going back");
	check(bytes_read() - before < whole / part, "with no more than it needs");
	media_track_close(track);
	media_extractor_close(extractor);
}

// where a jump lands inside a frame: a seek gives the packet that a read from the start has there
static void program_stream(void)
{
	static uint8_t bytes[64 * 1024];
	subject = "long.mpg";
	char from[512];
	snprintf(from, sizeof(from), "%s", made("long.mp3"));
	remux(from, made("long.mpg"), "mpeg", NULL);
	const struct media_track_format *formats;
	struct media_extractor *extractor = opened(made("long.mpg"), 1, &formats);
	struct media_track *reading = media_track_open(extractor, 0), *seeking = media_track_open(extractor, 0);
	struct media_sample sample, there;
	for (int64_t target = 20500000; target < 200000000; target += 20500000) {
		int64_t time_us = -1;
		size_t size = 0;
		while (media_track_read(reading, &sample) == MEDIA_TRACK_SAMPLE && sample.time_us <= target) {
			time_us = sample.time_us;
			size = FFMIN(sample.size, sizeof(bytes));
			memcpy(bytes, sample.data, size);
		}
		media_track_seek(seeking, target, MEDIA_PLAYER_SEEK_PREVIOUS_SYNC);
		check(media_track_read(seeking, &there) == MEDIA_TRACK_SAMPLE && there.time_us == time_us && there.size == size
		          && !memcmp(there.data, bytes, size),
		      "the packet before");
	}
	media_track_close(reading);
	media_track_close(seeking);
	media_extractor_close(extractor);
}

static void long_sounds(void)
{
	static uint8_t adts[64 * 1024];
	load("packets_mp3.bin", 1152);
	long_sound("long.mp3", file.first, file.size, file.n, 1152 * 1e6 / file.rate, 10);
	size_t size = read_file(made("tone.aac"), adts, sizeof(adts));
	long_sound("long.aac", adts, size, samples_of(made("tone.aac"), 1, 0)->n, 1024 * 1e6 / 44100, 1);
	program_stream();
}

static void others(void)
{
	static uint8_t bytes[64 * 1024];
	subject = "other files";
	check(!media_extractor_open(made("missing")), "a missing file");
	check(!media_extractor_open(dir), "a directory");
	write_file(made("empty"), "", 0);
	check(!media_extractor_open(made("empty")), "an empty file");
	memset(bytes, 0x5a, sizeof(bytes));
	write_file(made("junk"), bytes, sizeof(bytes));
	check(!media_extractor_open(made("junk")), "junk");
	char list[1024];
	int n = snprintf(list, sizeof(list), "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\nfile://%s\n#EXT-X-ENDLIST\n", made("clip.ts"));
	write_file(made("list.m3u8"), list, n);
	check(!media_extractor_open(made("list.m3u8")), "a playlist, which would open another file");
	n = snprintf(list, sizeof(list), "ffconcat version 1.0\nfile clip.ts\n");
	write_file(made("list.m3u8"), list, n);
	check(!chdir(dir) && !media_extractor_open(made("list.m3u8")), "a list of files");

	subject = "cut file";
	write_file(made("cut.mp3"), bytes, read_file(raw("tone_mp3.mp3"), bytes, sizeof(bytes)) / 2);
	n = samples_of(made("cut.mp3"), 1, 0)->n;
	check(n > 10 && n < 30, "what is there");

	subject = "deleted file";
	remux(raw("tone_m4a.m4a"), made("deleted.m4a"), "mp4", NULL);
	const struct media_track_format *formats;
	struct media_extractor *extractor = opened(made("deleted.m4a"), 1, &formats);
	unlink(made("deleted.m4a"));
	struct media_track *track = media_track_open(extractor, 0);
	check(track && seek(track, 500000, MEDIA_PLAYER_SEEK_PREVIOUS_SYNC) > 400000, "reads on");
	media_track_close(track);
	media_extractor_close(extractor);
}

static bool text(const char *a, const char *b)
{
	return a && b ? !strcmp(a, b) : a == b;
}

static void metadata(void)
{
	static const struct {
		const char *name, *mime, *year, *track;
		int64_t duration_us, by, bit_rate;
	} TAGGED[] = {
		{"tags_mp3.mp3", "audio/mpeg", "2019", "3/12", 200000, 60000, 64000},
		{"tags_m4a.m4a", "audio/mp4", "2019-05-01", "3", 200000, 50000, 0},
		{"tags_flac.flac", "audio/flac", "2019-05-01", "3/12", 200000, 1000, 0},
		{"tags_ogg.ogg", "audio/ogg", "2019-05-01", "3/12", 200000, 1000, 80000},
	};
	for (int i = 0; i < N(TAGGED); i++) {
		subject = TAGGED[i].name;
		struct media_metadata *found = media_metadata_open(raw(TAGGED[i].name));
		if (!found) {
			check(false, "tells of itself");
			continue;
		}
		check(text(found->mime, TAGGED[i].mime), "the type");
		check(text(found->title, "Dine t\xc3\xa4g") && text(found->artist, "An Artist") && text(found->album, "An Album"), "title, artist, album");
		check(text(found->album_artist, "Another Artist") && text(found->genre, "Test Genre"), "album artist, genre");
		check(text(found->year, TAGGED[i].year) && text(found->track, TAGGED[i].track), "year, track");
		check(near(found->duration_us, TAGGED[i].duration_us, TAGGED[i].by), "the length");
		check(!TAGGED[i].bit_rate || found->bit_rate == TAGGED[i].bit_rate, "the bit rate");
		check(found->audio && !found->video && !found->width, "a sound, whose cover is no video");
		check(found->picture_size == 96 && !memcmp(found->picture, "\x89PNG", 4), "the cover");
		media_metadata_close(found);
	}

	subject = "clip's metadata";
	struct media_metadata *found = media_metadata_open(raw("clip_mp4.mp4"));
	check(text(found->mime, "video/mp4") && found->audio && found->video, "a video with sound");
	check(found->width == 160 && found->height == 120 && found->rotation == 0, "its size, upright");
	check(near(found->duration_us, 1044898, 1), "the longer track's length");
	check(!found->bit_rate && !found->title && !found->year && !found->track && !found->picture, "no more");
	media_metadata_close(found);
	subject = "turned clip";
	found = media_metadata_open(raw("clip_turned.mp4"));
	check(found->video && !found->audio && found->width == 160 && found->height == 120 && found->rotation == 90, "turned clockwise");
	check(text(found->title, "A turned clip") && !found->bit_rate, "its title, no sound's bit rate");
	media_metadata_close(found);

	// made by containers() and sounds()
	static const char *const TYPES[][2] = {{"clip.mkv", "video/x-matroska"}, {"blip.mkv", "audio/x-matroska"}, {"clip.ts", "video/mp2ts"}, {"tone.aac", "audio/aac-adts"},
	                                       {"s24.wav", "audio/x-wav"}};
	for (int i = 0; i < N(TYPES); i++) {
		subject = TYPES[i][0];
		found = media_metadata_open(made(TYPES[i][0]));
		check(found && text(found->mime, TYPES[i][1]), "the type");
		check(found && !found->title, "a track's name is not the file's title");
		if (found)
			media_metadata_close(found);
	}
	subject = "a webm file";
	remux(raw("tone_opus.mp4"), made("tone.webm"), "webm", NULL);
	found = media_metadata_open(made("tone.webm"));
	check(found && text(found->mime, "video/webm"), "the type");
	media_metadata_close(found);
	subject = "junk";
	check(!media_metadata_open(made("junk")) && !media_metadata_open(made("none")), "tells nothing");
}

static int open_files(void)
{
	int n = 0;
	for (int fd = 0; fd < 1024; fd++)
		n += fcntl(fd, F_GETFD) >= 0;
	return n;
}

int main(void)
{
	alarm(60);
	int files = open_files();
	if (!mkdtemp(dir)) {
		perror(dir);
		return 1;
	}
	formats_of_the_clip();
	samples_of_the_clip();
	subject = "clip's seeks";
	seeks(raw("clip_mp4.mp4"), 2, 0, 1);
	sound_seeks(raw("clip_mp4.mp4"), 2, 1);
	containers();
	sounds();
	pcm();
	hevc();
	no_known_track();
	video_times();
	long_sounds();
	others();
	metadata();
	subject = "at the end";
	check(open_files() == files, "every file is closed");
	static const char *const FILES[] = {"clip.mkv", "fragmented.mp4", "clip.ts", "tone.aac", "tone.opus", "tone.flac", "blip.mkv", "u8.wav", "s24.wav",
	                                    "s32.wav", "f32.wav", "f32-2.wav", "s16be.mov", "hevc.mp4", "empty", "junk", "list.m3u8", "cut.mp3", "edited.m4a", "large.wav", "tone.webm",
	                                    "alac.m4a", "edited.mp4", "variable.mp4", "long.mp3", "long.aac", "long.mpg"};
	for (int i = 0; i < N(FILES); i++)
		unlink(made(FILES[i]));
	rmdir(dir);
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
