/* SPDX-License-Identifier: MIT */
#import <AVFoundation/AVFoundation.h>
#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define STB_VORBIS_HEADER_ONLY
#include "stb_vorbis.c"

#include "src/backends/media/ios/setup.h"
#include "src/slots/media.h"

#define TEXTS 8 // title, artist, album, its artist, genre, year, track, type

struct metadata {
	struct media_metadata found;
	char *texts[TEXTS]; // found's
	int n;
	CFTypeRef picture; // NSData
};

static struct metadata *new_metadata(void)
{
	struct metadata *metadata = calloc(1, sizeof(*metadata));
	if (!metadata)
		abort();
	return metadata;
}

static const char *keep(struct metadata *metadata, const char *text)
{
	if (!text || !*text)
		return NULL;
	assert(metadata->n < TEXTS);
	if (!(metadata->texts[metadata->n] = strdup(text)))
		abort();
	return metadata->texts[metadata->n++];
}

static uint32_t big_endian(const uint8_t *bytes)
{
	return (uint32_t)bytes[0] << 24 | bytes[1] << 16 | bytes[2] << 8 | bytes[3];
}

/* The image in FLAC's picture block: its kind, type and description, 4 numbers, the data. */
static NSData *block_picture(const uint8_t *block, size_t size)
{
	size_t at = 4;
	for (int i = 0; i < 3; i++) {
		if (at > size || size - at < 4)
			return nil;
		size_t n = big_endian(block + at);
		at += 4;
		if (n > size - at)
			return nil;
		if (i == 2)
			return [NSData dataWithBytes:block + at length:n];
		at += n + (i == 1 ? 16 : 0);
	}
	return nil;
}

/* AVFoundation's items leave a FLAC file's picture out. */
static NSData *flac_picture(const char *path, off_t start)
{
	NSData *file = [NSData dataWithContentsOfFile:@(path) options:NSDataReadingMappedIfSafe error:nil];
	const uint8_t *bytes = file.bytes;
	size_t size = file.length;
	bool last = false;
	for (size_t at = start + 4; !last && at + 4 <= size;) {
		uint32_t header = big_endian(bytes + at);
		size_t length = header & 0xffffff;
		last = header >> 31;
		at += 4;
		if (length > size - at)
			return nil;
		if ((header >> 24 & 0x7f) == 6)
			return block_picture(bytes + at, length);
		at += length;
	}
	return nil;
}

static void set_picture(struct metadata *metadata, NSData *picture)
{
	if (!picture.length)
		return;
	metadata->picture = CFBridgingRetain(picture);
	metadata->found.picture = picture.bytes;
	metadata->found.picture_size = picture.length;
}

/* Ogg Vorbis, which AVFoundation doesn't open. */

static const char *raw_comment(stb_vorbis_comment comments, const char *name)
{
	size_t length = strlen(name);
	for (int i = 0; i < comments.comment_list_length; i++) {
		const char *text = comments.comment_list[i];
		if (text && !strncasecmp(text, name, length) && text[length] == '=' && text[length + 1])
			return text + length + 1;
	}
	return NULL;
}

static const char *comment(struct metadata *metadata, stb_vorbis_comment comments, const char *name)
{
	return keep(metadata, raw_comment(comments, name));
}

/* The nominal rate, in the first page's only packet, the identification header; 0: none given. */
static int64_t vorbis_bit_rate(const char *path)
{
	uint8_t page[52];
	FILE *file = fopen(path, "rb");
	size_t n = file ? fread(page, 1, sizeof(page), file) : 0;
	if (file)
		fclose(file);
	if (n < sizeof(page) || memcmp(page + 28, "\x01vorbis", 7))
		return 0;
	int32_t rate = page[48] | page[49] << 8 | page[50] << 16 | (uint32_t)page[51] << 24;
	return MAX(rate, 0);
}

static struct media_metadata *open_vorbis(const char *path)
{
	int error;
	stb_vorbis *vorbis = stb_vorbis_open_filename(path, &error, NULL);
	if (!vorbis) {
		NSLog(@"media: ios metadata vorbis: error %d", error);
		return NULL;
	}
	struct metadata *metadata = new_metadata();
	struct media_metadata *found = &metadata->found;
	stb_vorbis_info info = stb_vorbis_get_info(vorbis);
	stb_vorbis_comment comments = stb_vorbis_get_comment(vorbis);
	found->mime = "audio/ogg";
	found->audio = true;
	found->duration_us = (int64_t)stb_vorbis_stream_length_in_samples(vorbis) * 1000000 / info.sample_rate;
	found->title = comment(metadata, comments, "TITLE");
	found->artist = comment(metadata, comments, "ARTIST");
	found->album = comment(metadata, comments, "ALBUM");
	found->album_artist = comment(metadata, comments, "ALBUMARTIST");
	found->genre = comment(metadata, comments, "GENRE");
	found->track = comment(metadata, comments, "TRACKNUMBER");
	found->year = comment(metadata, comments, "YEAR");
	if (!found->year)
		found->year = comment(metadata, comments, "DATE");
	found->bit_rate = vorbis_bit_rate(path);
	@autoreleasepool {
		const char *block = raw_comment(comments, "METADATA_BLOCK_PICTURE");
		NSString *base64 = block ? [NSString stringWithUTF8String:block] : nil;
		NSData *picture = base64 ? [[NSData alloc] initWithBase64EncodedString:base64 options:NSDataBase64DecodingIgnoreUnknownCharacters] : nil;
		set_picture(metadata, block_picture(picture.bytes, picture.length));
	}
	stb_vorbis_close(vorbis);
	return found;
}

/* The files AVFoundation opens. */

static AVMetadataItem *item(NSArray<AVMetadataItem *> *items, NSArray<AVMetadataIdentifier> *identifiers)
{
	for (AVMetadataIdentifier identifier in identifiers) {
		AVMetadataItem *first = [AVMetadataItem metadataItemsFromArray:items filteredByIdentifier:identifier].firstObject;
		if (first)
			return first;
	}
	return nil;
}

/* A FLAC file's comment, whose name may be in any case. */
static const char *flac_text(struct metadata *metadata, NSArray<AVMetadataItem *> *items, NSString *name)
{
	NSString *identifier = [@"vorb/" stringByAppendingString:name];
	for (AVMetadataItem *item in items) {
		if (item.identifier && [item.identifier caseInsensitiveCompare:identifier] == NSOrderedSame)
			return keep(metadata, item.stringValue.UTF8String);
	}
	return NULL;
}

static const char *text(struct metadata *metadata, NSArray<AVMetadataItem *> *items, NSArray<AVMetadataIdentifier> *identifiers)
{
	return keep(metadata, item(items, identifiers).stringValue.UTF8String);
}

// the big-endian number at byte at of an iTunes item
static int number(AVMetadataItem *item, size_t at)
{
	NSData *data = item.dataValue;
	const uint8_t *bytes = data.bytes;
	return data.length >= at + 2 ? bytes[at] << 8 | bytes[at + 1] : 0;
}

/* iTunes' and ID3's, that have no common identifier. */
static void read_other_tags(struct metadata *metadata, NSArray<AVMetadataItem *> *items)
{
	struct media_metadata *found = &metadata->found;
	char digits[24];
	found->album_artist = text(metadata, items, @[AVMetadataIdentifieriTunesMetadataAlbumArtist, AVMetadataIdentifierID3MetadataBand]);

	found->genre = text(metadata, items, @[AVMetadataIdentifieriTunesMetadataUserGenre, AVMetadataIdentifierID3MetadataContentType]);
	int genre = number(item(items, @[AVMetadataIdentifieriTunesMetadataPredefinedGenre]), 0);
	if (!found->genre && genre > 0) {
		snprintf(digits, sizeof(digits), "%d", genre - 1); // iTunes counts ID3's from 1
		found->genre = keep(metadata, digits);
	}

	found->track = text(metadata, items, @[AVMetadataIdentifierID3MetadataTrackNumber]);
	AVMetadataItem *track = item(items, @[AVMetadataIdentifieriTunesMetadataTrackNumber]);
	if (!found->track && number(track, 2) > 0) {
		snprintf(digits, sizeof(digits), number(track, 4) > 0 ? "%d/%d" : "%d", number(track, 2), number(track, 4));
		found->track = keep(metadata, digits);
	}

	found->year = text(metadata, items, @[AVMetadataIdentifieriTunesMetadataReleaseDate]);
	NSString *date = item(items, @[AVMetadataIdentifierID3MetadataYear, AVMetadataIdentifierID3MetadataRecordingTime]).stringValue;
	if (!found->year && date)
		found->year = keep(metadata, [date substringToIndex:MIN(date.length, 4)].UTF8String);
}

static void read_tags(struct metadata *metadata, NSArray<AVMetadataItem *> *items, const char *path, bool flac, off_t start)
{
	struct media_metadata *found = &metadata->found;
	found->title = text(metadata, items, @[AVMetadataCommonIdentifierTitle]);
	found->artist = text(metadata, items, @[AVMetadataCommonIdentifierArtist]);
	found->album = text(metadata, items, @[AVMetadataCommonIdentifierAlbumName]);
	if (flac) {
		found->album_artist = flac_text(metadata, items, @"ALBUMARTIST");
		found->genre = flac_text(metadata, items, @"GENRE");
		found->track = flac_text(metadata, items, @"TRACKNUMBER");
		found->year = flac_text(metadata, items, @"YEAR");
		if (!found->year)
			found->year = flac_text(metadata, items, @"DATE");
	} else {
		read_other_tags(metadata, items);
	}
	set_picture(metadata, flac ? flac_picture(path, start) : item(items, @[AVMetadataCommonIdentifierArtwork]).dataValue);
}

static void read_tracks(struct media_metadata *found, AVURLAsset *asset)
{
	NSArray<AVAssetTrack *> *tracks = asset.tracks;
	for (AVAssetTrack *track in tracks) {
		if (found->video || ![track.mediaType isEqualToString:AVMediaTypeVideo] || !track.formatDescriptions.count)
			continue;
		CMVideoDimensions size = CMVideoFormatDescriptionGetDimensions((__bridge CMVideoFormatDescriptionRef)track.formatDescriptions.firstObject);
		CGAffineTransform turned = track.preferredTransform;
		CMTime duration = CMTimeConvertScale(track.timeRange.duration, 1000000, kCMTimeRoundingMethod_Default);
		found->video = true;
		found->width = size.width;
		found->height = size.height;
		found->rotation = ((int)lrint(atan2(turned.b, turned.a) / M_PI_2) + 4) % 4 * 90;
		if (CMTIME_IS_NUMERIC(duration))
			found->duration_us = MAX(found->duration_us, duration.value);
	}
	if (found->audio && !found->video && tracks.count == 1)
		found->bit_rate = (int64_t)tracks.firstObject.estimatedDataRate;
}

static const char *mime_of(uint32_t type, bool video)
{
	NSString *mime = media_ios_mime(type);
	if ([mime isEqualToString:@"video/mp4"])
		return video ? "video/mp4" : "audio/mp4";
	if ([mime isEqualToString:@"audio/wav"])
		return "audio/x-wav";
	if ([mime isEqualToString:@"audio/aac"])
		return "audio/aac-adts";
	return mime.UTF8String;
}

struct media_metadata *media_metadata_open(const char *path)
{
	char magic[4] = {0};
	FILE *file = fopen(path, "rb");
	if (!file) {
		perror("media: ios metadata open");
		return NULL;
	}
	fread(magic, 1, sizeof(magic), file);
	off_t start;
	uint32_t type = media_ios_file_type(fileno(file), &start);
	fclose(file);
	if (!memcmp(magic, "OggS", 4))
		return open_vorbis(path);
	@autoreleasepool {
		struct media_extractor *extractor = media_extractor_open(path);
		if (!extractor)
			return NULL;
		struct metadata *metadata = new_metadata();
		struct media_metadata *found = &metadata->found;
		const struct media_track_format *formats;
		int n = media_extractor_tracks(extractor, &formats);
		found->audio = n > 0;
		for (int i = 0; i < n; i++)
			found->duration_us = MAX(found->duration_us, formats[i].duration_us);
		AVURLAsset *asset = media_ios_asset(extractor);
		dispatch_semaphore_t loaded = dispatch_semaphore_create(0);
		[asset loadValuesAsynchronouslyForKeys:@[@"tracks", @"metadata"]
		                     completionHandler:^{
			                     dispatch_semaphore_signal(loaded);
		                     }];
		dispatch_semaphore_wait(loaded, DISPATCH_TIME_FOREVER);
		read_tracks(found, asset);
		read_tags(metadata, asset.metadata, path, type == kAudioFileFLACType, start);
		found->mime = keep(metadata, mime_of(type, found->video));
		media_extractor_close(extractor);
		return found;
	}
}

void media_metadata_close(struct media_metadata *found)
{
	struct metadata *metadata = (struct metadata *)found; // its first member
	for (int i = 0; i < metadata->n; i++)
		free(metadata->texts[i]);
	if (metadata->picture)
		CFRelease(metadata->picture);
	free(metadata);
}
