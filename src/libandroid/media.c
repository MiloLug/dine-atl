/* Portions Copyright (C) 2014 The Android Open Source Project, from frameworks/av
 * media/ndk/include/media/NdkMedia{Error,Format,Codec,Extractor}.h at android-17.0.0_r2, Apache
 * License 2.0; see licensing/AOSP.md. */

/* No codec is behind these: nothing makes an object, so NULL is all an app can pass
 * (:=general-todo::ATL-388=:). */

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <sys/types.h>

typedef struct AMediaFormat AMediaFormat;
typedef struct AMediaCodec AMediaCodec;
typedef struct AMediaCrypto AMediaCrypto;
typedef struct AMediaCodecCryptoInfo AMediaCodecCryptoInfo;
typedef struct AMediaExtractor AMediaExtractor;
typedef struct ANativeWindow ANativeWindow;

typedef enum {
	AMEDIA_OK = 0,
	AMEDIA_ERROR_UNKNOWN = -10000,
	AMEDIA_ERROR_MALFORMED = -10001,
	AMEDIA_ERROR_UNSUPPORTED = -10002,
	AMEDIA_ERROR_INVALID_OBJECT = -10003,
	AMEDIA_ERROR_INVALID_PARAMETER = -10004,
	AMEDIA_ERROR_INVALID_OPERATION = -10005,
} media_status_t;

typedef struct {
	int32_t offset;
	int32_t size;
	int64_t presentationTimeUs;
	uint32_t flags;
} AMediaCodecBufferInfo;

enum {
	AMEDIACODEC_INFO_TRY_AGAIN_LATER = -1,
};

typedef enum {
	AMEDIACODECRYPTOINFO_MODE_CLEAR = 0,
	AMEDIACODECRYPTOINFO_MODE_AES_CTR = 1,
	AMEDIACODECRYPTOINFO_MODE_AES_WV = 2,
	AMEDIACODECRYPTOINFO_MODE_AES_CBC = 3,
} cryptoinfo_mode_t;

typedef struct {
	int32_t encryptBlocks;
	int32_t skipBlocks;
} cryptoinfo_pattern_t;

// as in MediaFormat.java
const char *AMEDIAFORMAT_KEY_AAC_PROFILE = "aac-profile";
const char *AMEDIAFORMAT_KEY_BIT_RATE = "bitrate";
const char *AMEDIAFORMAT_KEY_CHANNEL_COUNT = "channel-count";
const char *AMEDIAFORMAT_KEY_CHANNEL_MASK = "channel-mask";
const char *AMEDIAFORMAT_KEY_COLOR_FORMAT = "color-format";
const char *AMEDIAFORMAT_KEY_DURATION = "durationUs";
const char *AMEDIAFORMAT_KEY_FLAC_COMPRESSION_LEVEL = "flac-compression-level";
const char *AMEDIAFORMAT_KEY_FRAME_RATE = "frame-rate";
const char *AMEDIAFORMAT_KEY_HEIGHT = "height";
const char *AMEDIAFORMAT_KEY_IS_ADTS = "is-adts";
const char *AMEDIAFORMAT_KEY_IS_AUTOSELECT = "is-autoselect";
const char *AMEDIAFORMAT_KEY_IS_DEFAULT = "is-default";
const char *AMEDIAFORMAT_KEY_IS_FORCED_SUBTITLE = "is-forced-subtitle";
const char *AMEDIAFORMAT_KEY_I_FRAME_INTERVAL = "i-frame-interval";
const char *AMEDIAFORMAT_KEY_LANGUAGE = "language";
const char *AMEDIAFORMAT_KEY_MAX_HEIGHT = "max-height";
const char *AMEDIAFORMAT_KEY_MAX_INPUT_SIZE = "max-input-size";
const char *AMEDIAFORMAT_KEY_MAX_WIDTH = "max-width";
const char *AMEDIAFORMAT_KEY_MIME = "mime";
const char *AMEDIAFORMAT_KEY_PUSH_BLANK_BUFFERS_ON_STOP = "push-blank-buffers-on-shutdown";
const char *AMEDIAFORMAT_KEY_REPEAT_PREVIOUS_FRAME_AFTER = "repeat-previous-frame-after";
const char *AMEDIAFORMAT_KEY_SAMPLE_RATE = "sample-rate";
const char *AMEDIAFORMAT_KEY_STRIDE = "stride";
const char *AMEDIAFORMAT_KEY_WIDTH = "width";

AMediaFormat *AMediaFormat_new(void)
{
	return NULL;
}

media_status_t AMediaFormat_delete(AMediaFormat *format)
{
	return AMEDIA_OK;
}

const char *AMediaFormat_toString(AMediaFormat *format)
{
	return NULL;
}

bool AMediaFormat_getInt32(AMediaFormat *format, const char *key, int32_t *out)
{
	return false;
}

bool AMediaFormat_getInt64(AMediaFormat *format, const char *key, int64_t *out)
{
	return false;
}

bool AMediaFormat_getFloat(AMediaFormat *format, const char *key, float *out)
{
	return false;
}

bool AMediaFormat_getString(AMediaFormat *format, const char *key, const char **out)
{
	return false;
}

bool AMediaFormat_getBuffer(AMediaFormat *format, const char *key, void **data, size_t *size)
{
	return false;
}

void AMediaFormat_setInt32(AMediaFormat *format, const char *key, int32_t value)
{
}

void AMediaFormat_setInt64(AMediaFormat *format, const char *key, int64_t value)
{
}

void AMediaFormat_setFloat(AMediaFormat *format, const char *key, float value)
{
}

void AMediaFormat_setString(AMediaFormat *format, const char *key, const char *value)
{
}

void AMediaFormat_setBuffer(AMediaFormat *format, const char *key, const void *data, size_t size)
{
}

AMediaCodec *AMediaCodec_createCodecByName(const char *name)
{
	return NULL;
}

AMediaCodec *AMediaCodec_createDecoderByType(const char *mime)
{
	return NULL;
}

AMediaCodec *AMediaCodec_createEncoderByType(const char *mime)
{
	return NULL;
}

media_status_t AMediaCodec_delete(AMediaCodec *codec)
{
	return AMEDIA_OK;
}

media_status_t AMediaCodec_configure(AMediaCodec *codec, const AMediaFormat *format, ANativeWindow *surface, AMediaCrypto *crypto, uint32_t flags)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

media_status_t AMediaCodec_start(AMediaCodec *codec)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

media_status_t AMediaCodec_stop(AMediaCodec *codec)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

media_status_t AMediaCodec_flush(AMediaCodec *codec)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

media_status_t AMediaCodec_signalEndOfInputStream(AMediaCodec *codec)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

uint8_t *AMediaCodec_getInputBuffer(AMediaCodec *codec, size_t index, size_t *size)
{
	return NULL;
}

uint8_t *AMediaCodec_getOutputBuffer(AMediaCodec *codec, size_t index, size_t *size)
{
	return NULL;
}

ssize_t AMediaCodec_dequeueInputBuffer(AMediaCodec *codec, int64_t timeout_us)
{
	return AMEDIACODEC_INFO_TRY_AGAIN_LATER;
}

ssize_t AMediaCodec_dequeueOutputBuffer(AMediaCodec *codec, AMediaCodecBufferInfo *info, int64_t timeout_us)
{
	return AMEDIACODEC_INFO_TRY_AGAIN_LATER;
}

media_status_t AMediaCodec_queueInputBuffer(AMediaCodec *codec, size_t index, long offset, size_t size, uint64_t time, uint32_t flags)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

media_status_t AMediaCodec_queueSecureInputBuffer(AMediaCodec *codec, size_t index, long offset, AMediaCodecCryptoInfo *info, uint64_t time, uint32_t flags)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

AMediaFormat *AMediaCodec_getOutputFormat(AMediaCodec *codec)
{
	return NULL;
}

media_status_t AMediaCodec_releaseOutputBuffer(AMediaCodec *codec, size_t index, bool render)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

media_status_t AMediaCodec_releaseOutputBufferAtTime(AMediaCodec *codec, size_t index, int64_t timestamp_ns)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

media_status_t AMediaCodec_setOutputSurface(AMediaCodec *codec, ANativeWindow *surface)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

media_status_t AMediaCodec_setInputSurface(AMediaCodec *codec, ANativeWindow *surface)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

media_status_t AMediaCodec_createInputSurface(AMediaCodec *codec, ANativeWindow **surface)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

media_status_t AMediaCodec_createPersistentInputSurface(ANativeWindow **surface)
{
	return AMEDIA_ERROR_UNSUPPORTED;
}

media_status_t AMediaCodec_setParameters(AMediaCodec *codec, const AMediaFormat *params)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

AMediaCodecCryptoInfo *AMediaCodecCryptoInfo_new(int count, uint8_t key[16], uint8_t iv[16], cryptoinfo_mode_t mode,
                                                 size_t *clear_bytes, size_t *encrypted_bytes)
{
	return NULL;
}

media_status_t AMediaCodecCryptoInfo_delete(AMediaCodecCryptoInfo *info)
{
	return AMEDIA_OK;
}

void AMediaCodecCryptoInfo_setPattern(AMediaCodecCryptoInfo *info, cryptoinfo_pattern_t *pattern)
{
}

size_t AMediaCodecCryptoInfo_getNumSubSamples(AMediaCodecCryptoInfo *info)
{
	return 0;
}

media_status_t AMediaCodecCryptoInfo_getKey(AMediaCodecCryptoInfo *info, uint8_t *out)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

media_status_t AMediaCodecCryptoInfo_getIV(AMediaCodecCryptoInfo *info, uint8_t *out)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

cryptoinfo_mode_t AMediaCodecCryptoInfo_getMode(AMediaCodecCryptoInfo *info)
{
	return AMEDIACODECRYPTOINFO_MODE_CLEAR;
}

media_status_t AMediaCodecCryptoInfo_getClearBytes(AMediaCodecCryptoInfo *info, size_t *out)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

media_status_t AMediaCodecCryptoInfo_getEncryptedBytes(AMediaCodecCryptoInfo *info, size_t *out)
{
	return AMEDIA_ERROR_INVALID_OBJECT;
}

AMediaExtractor *AMediaExtractor_new(void)
{
	return NULL;
}
