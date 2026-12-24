/*
 * Copyright (C) 2012 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * From media/java/android/media/MediaCodecList.java at android-16.0.0_r4, modified: the codecs are ATLMediaCodec's
 * types, with the limits of frameworks/av's media/libstagefright/data/media_codecs_sw.xml at that tag.
 */

package android.media;

import android.atl.ATLMediaCodec;
import android.media.MediaCodecInfo.CodecCapabilities;
import android.media.MediaCodecInfo.CodecProfileLevel;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

/**
 * Allows you to enumerate available codecs, each specified as a {@link MediaCodecInfo} object,
 * find a codec supporting a given format and query the capabilities
 * of a given codec.
 * <p>See {@link MediaCodecInfo} for sample usage.
 */
final public class MediaCodecList {
    /**
     * Count the number of available (regular) codecs.
     *
     * @deprecated Use {@link #getCodecInfos} instead.
     *
     * @see #REGULAR_CODECS
     */
    public static final int getCodecCount() {
        initCodecList();
        return sRegularCodecInfos.length;
    }

    /**
     * Return the {@link MediaCodecInfo} object for the codec at
     * the given {@code index} in the regular list.
     *
     * @deprecated Use {@link #getCodecInfos} instead.
     *
     * @see #REGULAR_CODECS
     */
    public static final MediaCodecInfo getCodecInfoAt(int index) {
        initCodecList();
        if (index < 0 || index >= sRegularCodecInfos.length) {
            throw new IllegalArgumentException();
        }
        return sRegularCodecInfos[index];
    }

    /* package private */ static final Map<String, Object> getGlobalSettings() {
        return Collections.emptyMap();
    }

    private static Object sInitLock = new Object();
    // every codec here is a regular one
    private static MediaCodecInfo[] sRegularCodecInfos;

    private static final void initCodecList() {
        synchronized (sInitLock) {
            if (sRegularCodecInfos == null) {
                String[] types = ATLMediaCodec.types();
                MediaCodecInfo[] infos = new MediaCodecInfo[types.length / 2];
                for (int i = 0; i < infos.length; i++) {
                    String name = types[2 * i];
                    infos[i] = new MediaCodecInfo(name, name, MediaCodecInfo.FLAG_IS_SOFTWARE_ONLY,
                            new CodecCapabilities[] { getCodecCapabilities(types[2 * i + 1]) });
                }
                sRegularCodecInfos = infos;
            }
        }
    }

    private static CodecProfileLevel profileLevel(int profile, int level) {
        CodecProfileLevel pair = new CodecProfileLevel();
        pair.profile = profile;
        pair.level = level;
        return pair;
    }

    private static CodecCapabilities audio(String mime, int maxChannels, String sampleRates,
            String bitrates, CodecProfileLevel... profiles) {
        MediaFormat info = new MediaFormat();
        info.setString("max-channel-count", String.valueOf(maxChannels));
        info.setString("sample-rate-ranges", sampleRates);
        info.setString("bitrate-range", bitrates);
        return capabilities(mime, new int[0], info, profiles);
    }

    private static CodecCapabilities video(String mime, String alignment, String sizes,
            String blockCounts, String blockRates, String bitrates, CodecProfileLevel... profiles) {
        MediaFormat info = new MediaFormat();
        info.setString("alignment", alignment);
        info.setString("block-size", "16x16");
        info.setString("size-range", sizes);
        info.setString("block-count-range", blockCounts);
        info.setString("blocks-per-second-range", blockRates);
        info.setString("bitrate-range", bitrates);
        return capabilities(mime, new int[] { CodecCapabilities.COLOR_FormatSurface }, info,
                profiles);
    }

    private static CodecCapabilities capabilities(String mime, int[] colorFormats,
            MediaFormat info, CodecProfileLevel[] profiles) {
        MediaFormat format = new MediaFormat();
        format.setString(MediaFormat.KEY_MIME, mime);
        return new CodecCapabilities(profiles, colorFormats, false /* encoder */, format, info);
    }

    private static CodecCapabilities getCodecCapabilities(String mime) {
        switch (mime) {
            case MediaFormat.MIMETYPE_AUDIO_AAC:
                return audio(mime, 8,
                        "7350,8000,11025,12000,16000,22050,24000,32000,44100,48000", "8000-960000",
                        profileLevel(CodecProfileLevel.AACObjectLC, 0),
                        profileLevel(CodecProfileLevel.AACObjectHE, 0),
                        profileLevel(CodecProfileLevel.AACObjectHE_PS, 0));
            case MediaFormat.MIMETYPE_AUDIO_MPEG:
                return audio(mime, 2, "8000,11025,12000,16000,22050,24000,32000,44100,48000",
                        "8000-320000");
            case MediaFormat.MIMETYPE_AUDIO_OPUS:
                return audio(mime, 8, "8000,12000,16000,24000,48000", "6000-510000");
            case MediaFormat.MIMETYPE_AUDIO_FLAC:
                return audio(mime, 8, "1-655350", "1-21000000");
            case MediaFormat.MIMETYPE_VIDEO_AVC:
                return video(mime, "2x2", "2x2-4096x4096", "1-34560", "1-2073600", "1-48000000",
                        profileLevel(CodecProfileLevel.AVCProfileConstrainedBaseline,
                                CodecProfileLevel.AVCLevel52),
                        profileLevel(CodecProfileLevel.AVCProfileBaseline,
                                CodecProfileLevel.AVCLevel52),
                        profileLevel(CodecProfileLevel.AVCProfileMain,
                                CodecProfileLevel.AVCLevel52),
                        profileLevel(CodecProfileLevel.AVCProfileConstrainedHigh,
                                CodecProfileLevel.AVCLevel52),
                        profileLevel(CodecProfileLevel.AVCProfileHigh,
                                CodecProfileLevel.AVCLevel52));
            case MediaFormat.MIMETYPE_VIDEO_VP8:
                return video(mime, "1x1", "2x2-2048x2048", "1-16384", "1-1000000", "1-40000000",
                        profileLevel(CodecProfileLevel.VP8ProfileMain,
                                CodecProfileLevel.VP8Level_Version0));
            case MediaFormat.MIMETYPE_VIDEO_VP9:
                return video(mime, "1x1", "2x2-2048x2048", "1-16384", "1-500000", "1-40000000",
                        profileLevel(CodecProfileLevel.VP9Profile0, CodecProfileLevel.VP9Level5));
            default:
                throw new IllegalArgumentException("no limits for " + mime);
        }
    }

    /** @hide */
    public static MediaCodecInfo getInfoFor(String codec) {
        initCodecList();
        for (MediaCodecInfo info : sRegularCodecInfos) {
            if (info.getName().equals(codec)) {
                return info;
            }
        }
        return null;
    }

    /* package private */ static MediaCodecInfo getDecoderOf(String mime) {
        initCodecList();
        for (MediaCodecInfo info : sRegularCodecInfos) {
            if (info.getSupportedTypes()[0].equalsIgnoreCase(mime)) {
                return info;
            }
        }
        return null;
    }

    /**
     * Use in {@link #MediaCodecList} to enumerate only codecs that are suitable
     * for regular (buffer-to-buffer) decoding or encoding.
     *
     * <em>NOTE:</em> These are the codecs that are returned prior to API 21,
     * using the now deprecated static methods.
     */
    public static final int REGULAR_CODECS = 0;

    /**
     * Use in {@link #MediaCodecList} to enumerate all codecs, even ones that are
     * not suitable for regular (buffer-to-buffer) decoding or encoding.  These
     * include codecs, for example, that only work with special input or output
     * surfaces, such as secure-only or tunneled-only codecs.
     *
     * @see MediaCodecInfo.CodecCapabilities#isFormatSupported
     * @see MediaCodecInfo.CodecCapabilities#FEATURE_SecurePlayback
     * @see MediaCodecInfo.CodecCapabilities#FEATURE_TunneledPlayback
     */
    public static final int ALL_CODECS = 1;

    private MediaCodecList() {
        this(REGULAR_CODECS);
    }

    private MediaCodecInfo[] mCodecInfos;

    /**
     * Create a list of media-codecs of a specific kind.
     * @param kind Either {@link MediaCodecList#REGULAR_CODECS} or
     *             {@link MediaCodecList#ALL_CODECS}.
     */
    public MediaCodecList(int kind) {
        initCodecList();
        mCodecInfos = sRegularCodecInfos;
    }

    /**
     * Returns the list of {@link MediaCodecInfo} objects for the list
     * of media-codecs.
     */
    public final MediaCodecInfo[] getCodecInfos() {
        return Arrays.copyOf(mCodecInfos, mCodecInfos.length);
    }

    /**
     * Find a decoder supporting a given {@link MediaFormat} in the list
     * of media-codecs.
     *
     * <p class=note>
     * <strong>Note:</strong> On {@link android.os.Build.VERSION_CODES#LOLLIPOP},
     * {@code format} must not contain a {@linkplain MediaFormat#KEY_FRAME_RATE
     * frame rate}. Use
     * <code class=prettyprint>format.setString(MediaFormat.KEY_FRAME_RATE, null)</code>
     * to clear any existing frame rate setting in the format.
     *
     * @see MediaCodecInfo.CodecCapabilities#isFormatSupported(MediaFormat) for format keys
     * considered per android versions when evaluating suitable codecs.
     *
     * @param format A decoder media format with optional feature directives.
     * @throws IllegalArgumentException if format is not a valid media format.
     * @throws NullPointerException if format is null.
     * @return the name of a decoder that supports the given format and feature
     *         requests, or {@code null} if no such codec has been found.
     */
    public final String findDecoderForFormat(MediaFormat format) {
        return findCodecForFormat(false /* encoder */, format);
    }

    /**
     * Find an encoder supporting a given {@link MediaFormat} in the list
     * of media-codecs.
     *
     * <p class=note>
     * <strong>Note:</strong> On {@link android.os.Build.VERSION_CODES#LOLLIPOP},
     * {@code format} must not contain a {@linkplain MediaFormat#KEY_FRAME_RATE
     * frame rate}. Use
     * <code class=prettyprint>format.setString(MediaFormat.KEY_FRAME_RATE, null)</code>
     * to clear any existing frame rate setting in the format.
     *
     * @see MediaCodecInfo.CodecCapabilities#isFormatSupported(MediaFormat) for format keys
     * considered per android versions when evaluating suitable codecs.
     *
     * @param format An encoder media format with optional feature directives.
     * @throws IllegalArgumentException if format is not a valid media format.
     * @throws NullPointerException if format is null.
     * @return the name of an encoder that supports the given format and feature
     *         requests, or {@code null} if no such codec has been found.
     */
    public final String findEncoderForFormat(MediaFormat format) {
        return findCodecForFormat(true /* encoder */, format);
    }

    private String findCodecForFormat(boolean encoder, MediaFormat format) {
        String mime = format.getString(MediaFormat.KEY_MIME);
        for (MediaCodecInfo info: mCodecInfos) {
            if (info.isEncoder() != encoder) {
                continue;
            }
            try {
                MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(mime);
                if (caps != null && caps.isFormatSupported(format)) {
                    return info.getName();
                }
            } catch (IllegalArgumentException e) {
                // type is not supported
            }
        }
        return null;
    }
}
