/*
 * Copyright (C) 2009 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 *
 * From core/java/android/speech/tts/TextToSpeech.java at android-security-10.0.0_r75, modified for
 * ATL: the constants, the parameter checks and the language rules are AOSP's; the natives of the
 * app's speech service (src/shared/speech_service.h) take the place of an engine's service
 * connection, so there is one engine, the host's. addEarcon, addSpeech and synthesizeToFile's Uri
 * and ParcelFileDescriptor overloads are android-15.0.0_r36's.
 */

package android.speech.tts;

import android.annotation.IntDef;
import android.annotation.SdkConstant;
import android.annotation.SdkConstant.SdkConstantType;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.util.Log;

import java.io.File;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.Set;

/**
 *
 * Synthesizes speech from text for immediate playback or to create a sound file.
 * <p>A TextToSpeech instance can only be used to synthesize text once it has completed its
 * initialization. Implement the {@link TextToSpeech.OnInitListener} to be
 * notified of the completion of the initialization.<br>
 * When you are done using the TextToSpeech instance, call the {@link #shutdown()} method
 * to release the native resources used by the TextToSpeech engine.
 */
public class TextToSpeech {

    private static final String TAG = "TextToSpeech";

    /**
     * Denotes a successful operation.
     */
    public static final int SUCCESS = 0;
    /**
     * Denotes a generic operation failure.
     */
    public static final int ERROR = -1;

    /**
     * Denotes a stop requested by a client. It's used only on the service side of the API,
     * client should never expect to see this result code.
     */
    public static final int STOPPED = -2;

    /** @hide */
    @IntDef(prefix = { "ERROR_" }, value = {
            ERROR_SYNTHESIS,
            ERROR_SERVICE,
            ERROR_OUTPUT,
            ERROR_NETWORK,
            ERROR_NETWORK_TIMEOUT,
            ERROR_INVALID_REQUEST,
            ERROR_NOT_INSTALLED_YET
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface Error {}

    /**
     * Denotes a failure of a TTS engine to synthesize the given input.
     */
    public static final int ERROR_SYNTHESIS = -3;

    /**
     * Denotes a failure of a TTS service.
     */
    public static final int ERROR_SERVICE = -4;

    /**
     * Denotes a failure related to the output (audio device or a file).
     */
    public static final int ERROR_OUTPUT = -5;

    /**
     * Denotes a failure caused by a network connectivity problems.
     */
    public static final int ERROR_NETWORK = -6;

    /**
     * Denotes a failure caused by network timeout.
     */
    public static final int ERROR_NETWORK_TIMEOUT = -7;

    /**
     * Denotes a failure caused by an invalid request.
     */
    public static final int ERROR_INVALID_REQUEST = -8;

    /**
     * Denotes a failure caused by an unfinished download of the voice data.
     * @see Engine#KEY_FEATURE_NOT_INSTALLED
     */
    public static final int ERROR_NOT_INSTALLED_YET = -9;

    /**
     * Queue mode where all entries in the playback queue (media to be played
     * and text to be synthesized) are dropped and replaced by the new entry.
     * Queues are flushed with respect to a given calling app. Entries in the queue
     * from other callees are not discarded.
     */
    public static final int QUEUE_FLUSH = 0;
    /**
     * Queue mode where the new entry is added at the end of the playback queue.
     */
    public static final int QUEUE_ADD = 1;
    /**
     * Queue mode where the entire playback queue is purged. This is different
     * from {@link #QUEUE_FLUSH} in that all entries are purged, not just entries
     * from a given caller.
     *
     * @hide
     */
    static final int QUEUE_DESTROY = 2;

    /**
     * Denotes the language is available exactly as specified by the locale.
     */
    public static final int LANG_COUNTRY_VAR_AVAILABLE = 2;

    /**
     * Denotes the language is available for the language and country specified
     * by the locale, but not the variant.
     */
    public static final int LANG_COUNTRY_AVAILABLE = 1;

    /**
     * Denotes the language is available for the language by the locale,
     * but not the country and variant.
     */
    public static final int LANG_AVAILABLE = 0;

    /**
     * Denotes the language data is missing.
     */
    public static final int LANG_MISSING_DATA = -1;

    /**
     * Denotes the language is not supported.
     */
    public static final int LANG_NOT_SUPPORTED = -2;

    /**
     * Broadcast Action: The TextToSpeech synthesizer has completed processing
     * of all the text in the speech queue.
     *
     * Note that this notifies callers when the <b>engine</b> has finished has
     * processing text data. Audio playback might not have completed (or even started)
     * at this point. If you wish to be notified when this happens, see
     * {@link OnUtteranceCompletedListener}.
     */
    @SdkConstant(SdkConstantType.BROADCAST_INTENT_ACTION)
    public static final String ACTION_TTS_QUEUE_PROCESSING_COMPLETED =
            "android.speech.tts.TTS_QUEUE_PROCESSING_COMPLETED";

    /**
     * Interface definition of a callback to be invoked indicating the completion of the
     * TextToSpeech engine initialization.
     */
    public interface OnInitListener {
        /**
         * Called to signal the completion of the TextToSpeech engine initialization.
         *
         * @param status {@link TextToSpeech#SUCCESS} or {@link TextToSpeech#ERROR}.
         */
        void onInit(int status);
    }

    /**
     * Listener that will be called when the TTS service has
     * completed synthesizing an utterance. This is only called if the utterance
     * has an utterance ID (see {@link TextToSpeech.Engine#KEY_PARAM_UTTERANCE_ID}).
     *
     * @deprecated Use {@link UtteranceProgressListener} instead.
     */
    @Deprecated
    public interface OnUtteranceCompletedListener {
        /**
         * Called when an utterance has been synthesized.
         *
         * @param utteranceId the identifier of the utterance.
         */
        void onUtteranceCompleted(String utteranceId);
    }

    /**
     * Constants and parameter names for controlling text-to-speech. These include:
     *
     * <ul>
     *     <li>
     *         Intents to ask engine to install data or check its data and
     *         extras for a TTS engine's check data activity.
     *     </li>
     *     <li>
     *         Keys for the parameters passed with speak commands, e.g.
     *         {@link Engine#KEY_PARAM_UTTERANCE_ID}, {@link Engine#KEY_PARAM_STREAM}.
     *     </li>
     *     <li>
     *         A list of feature strings that engines might support, e.g
     *         {@link Engine#KEY_FEATURE_NETWORK_SYNTHESIS}. These values may be passed in to
     *         {@link TextToSpeech#speak} and {@link TextToSpeech#synthesizeToFile} to modify
     *         engine behaviour. The engine can be queried for the set of features it supports
     *         through {@link TextToSpeech#getFeatures(java.util.Locale)}.
     *     </li>
     * </ul>
     */
    public class Engine {

        /**
         * Default speech rate.
         * @hide
         */
        public static final int DEFAULT_RATE = 100;

        /**
         * Default pitch.
         * @hide
         */
        public static final int DEFAULT_PITCH = 100;

        /**
         * Default volume.
         * @hide
         */
        public static final float DEFAULT_VOLUME = 1.0f;

        /**
         * Default pan (centered).
         * @hide
         */
        public static final float DEFAULT_PAN = 0.0f;

        /**
         * Default value for {@link Settings.Secure#TTS_USE_DEFAULTS}.
         * @hide
         */
        public static final int USE_DEFAULTS = 0; // false

        /**
         * Package name of the default TTS engine.
         *
         * @hide
         * @deprecated No longer in use, the default engine is determined by
         *         the sort order defined in {@link TtsEngines}. Note that
         *         this doesn't "break" anything because there is no guarantee that
         *         the engine specified below is installed on a given build, let
         *         alone be the default.
         */
        @Deprecated
        public static final String DEFAULT_ENGINE = "com.svox.pico";

        /**
         * Default audio stream used when playing synthesized speech.
         */
        public static final int DEFAULT_STREAM = AudioManager.STREAM_MUSIC;

        /**
         * Indicates success when checking the installation status of the resources used by the
         * TextToSpeech engine with the {@link #ACTION_CHECK_TTS_DATA} intent.
         */
        public static final int CHECK_VOICE_DATA_PASS = 1;

        /**
         * Indicates failure when checking the installation status of the resources used by the
         * TextToSpeech engine with the {@link #ACTION_CHECK_TTS_DATA} intent.
         */
        public static final int CHECK_VOICE_DATA_FAIL = 0;

        /**
         * Indicates erroneous data when checking the installation status of the resources used by
         * the TextToSpeech engine with the {@link #ACTION_CHECK_TTS_DATA} intent.
         *
         * @deprecated Use CHECK_VOICE_DATA_FAIL instead.
         */
        @Deprecated
        public static final int CHECK_VOICE_DATA_BAD_DATA = -1;

        /**
         * Indicates missing resources when checking the installation status of the resources used
         * by the TextToSpeech engine with the {@link #ACTION_CHECK_TTS_DATA} intent.
         *
         * @deprecated Use CHECK_VOICE_DATA_FAIL instead.
         */
        @Deprecated
        public static final int CHECK_VOICE_DATA_MISSING_DATA = -2;

        /**
         * Indicates missing storage volume when checking the installation status of the resources
         * used by the TextToSpeech engine with the {@link #ACTION_CHECK_TTS_DATA} intent.
         *
         * @deprecated Use CHECK_VOICE_DATA_FAIL instead.
         */
        @Deprecated
        public static final int CHECK_VOICE_DATA_MISSING_VOLUME = -3;

        /**
         * Intent for starting a TTS service. Services that handle this intent must
         * extend {@link TextToSpeechService}. Normal applications should not use this intent
         * directly, instead they should talk to the TTS service using the the methods in this
         * class.
         */
        @SdkConstant(SdkConstantType.SERVICE_ACTION)
        public static final String INTENT_ACTION_TTS_SERVICE =
                "android.intent.action.TTS_SERVICE";

        /**
         * Name under which a text to speech engine publishes information about itself.
         * This meta-data should reference an XML resource containing a
         * <code>&lt;{@link android.R.styleable#TextToSpeechEngine tts-engine}&gt;</code>
         * tag.
         */
        public static final String SERVICE_META_DATA = "android.speech.tts";

        // intents to ask engine to install data or check its data
        /**
         * Activity Action: Triggers the platform TextToSpeech engine to
         * start the activity that installs the resource files on the device
         * that are required for TTS to be operational. Since the installation
         * of the data can be interrupted or declined by the user, the application
         * shouldn't expect successful installation upon return from that intent,
         * and if need be, should check installation status with
         * {@link #ACTION_CHECK_TTS_DATA}.
         */
        @SdkConstant(SdkConstantType.ACTIVITY_INTENT_ACTION)
        public static final String ACTION_INSTALL_TTS_DATA =
                "android.speech.tts.engine.INSTALL_TTS_DATA";

        /**
         * Broadcast Action: broadcast to signal the change in the list of available
         * languages or/and their features.
         */
        @SdkConstant(SdkConstantType.BROADCAST_INTENT_ACTION)
        public static final String ACTION_TTS_DATA_INSTALLED =
                "android.speech.tts.engine.TTS_DATA_INSTALLED";

        /**
         * Activity Action: Starts the activity from the platform TextToSpeech
         * engine to verify the proper installation and availability of the
         * resource files on the system. Upon completion, the activity will
         * return one of the following codes:
         * {@link #CHECK_VOICE_DATA_PASS},
         * {@link #CHECK_VOICE_DATA_FAIL},
         * <p> Moreover, the data received in the activity result will contain the following
         * fields:
         * <ul>
         *   <li>{@link #EXTRA_AVAILABLE_VOICES} which contains an ArrayList<String> of all the
         *   available voices. The format of each voice is: lang-COUNTRY-variant where COUNTRY and
         *   variant are optional (ie, "eng" or "eng-USA" or "eng-USA-FEMALE").</li>
         *   <li>{@link #EXTRA_UNAVAILABLE_VOICES} which contains an ArrayList<String> of all the
         *   unavailable voices (ones that user can install). The format of each voice is:
         *   lang-COUNTRY-variant where COUNTRY and variant are optional (ie, "eng" or
         *   "eng-USA" or "eng-USA-FEMALE").</li>
         * </ul>
         */
        @SdkConstant(SdkConstantType.ACTIVITY_INTENT_ACTION)
        public static final String ACTION_CHECK_TTS_DATA =
                "android.speech.tts.engine.CHECK_TTS_DATA";

        /**
         * Activity intent for getting some sample text to use for demonstrating TTS. Specific
         * locale have to be requested by passing following extra parameters:
         * <ul>
         *   <li>language</li>
         *   <li>country</li>
         *   <li>variant</li>
         * </ul>
         *
         * Upon completion, the activity result may contain the following fields:
         * <ul>
         *   <li>{@link #EXTRA_SAMPLE_TEXT} which contains an String with sample text.</li>
         * </ul>
         */
        @SdkConstant(SdkConstantType.ACTIVITY_INTENT_ACTION)
        public static final String ACTION_GET_SAMPLE_TEXT =
                "android.speech.tts.engine.GET_SAMPLE_TEXT";

        /**
         * Extra information received with the {@link #ACTION_GET_SAMPLE_TEXT} intent result where
         * the TextToSpeech engine returns an String with sample text for requested voice
         */
        public static final String EXTRA_SAMPLE_TEXT = "sampleText";


        // extras for a TTS engine's check data activity
        /**
         * Extra information received with the {@link #ACTION_CHECK_TTS_DATA} intent result where
         * the TextToSpeech engine returns an ArrayList<String> of all the available voices.
         * The format of each voice is: lang-COUNTRY-variant where COUNTRY and variant are
         * optional (ie, "eng" or "eng-USA" or "eng-USA-FEMALE").
         */
        public static final String EXTRA_AVAILABLE_VOICES = "availableVoices";

        /**
         * Extra information received with the {@link #ACTION_CHECK_TTS_DATA} intent result where
         * the TextToSpeech engine returns an ArrayList<String> of all the unavailable voices.
         * The format of each voice is: lang-COUNTRY-variant where COUNTRY and variant are
         * optional (ie, "eng" or "eng-USA" or "eng-USA-FEMALE").
         */
        public static final String EXTRA_UNAVAILABLE_VOICES = "unavailableVoices";

        /**
         * Extra information received with the {@link #ACTION_CHECK_TTS_DATA} intent result where
         * the TextToSpeech engine specifies the path to its resources.
         *
         * It may be used by language packages to find out where to put their data.
         *
         * @deprecated TTS engine implementation detail, this information has no use for
         * text-to-speech API client.
         */
        @Deprecated
        public static final String EXTRA_VOICE_DATA_ROOT_DIRECTORY = "dataRoot";

        /**
         * Extra information received with the {@link #ACTION_CHECK_TTS_DATA} intent result where
         * the TextToSpeech engine specifies the file names of its resources under the
         * resource path.
         *
         * @deprecated TTS engine implementation detail, this information has no use for
         * text-to-speech API client.
         */
        @Deprecated
        public static final String EXTRA_VOICE_DATA_FILES = "dataFiles";

        /**
         * Extra information received with the {@link #ACTION_CHECK_TTS_DATA} intent result where
         * the TextToSpeech engine specifies the locale associated with each resource file.
         *
         * @deprecated TTS engine implementation detail, this information has no use for
         * text-to-speech API client.
         */
        @Deprecated
        public static final String EXTRA_VOICE_DATA_FILES_INFO = "dataFilesInfo";

        /**
         * Extra information sent with the {@link #ACTION_CHECK_TTS_DATA} intent where the
         * caller indicates to the TextToSpeech engine which specific sets of voice data to
         * check for by sending an ArrayList<String> of the voices that are of interest.
         * The format of each voice is: lang-COUNTRY-variant where COUNTRY and variant are
         * optional (ie, "eng" or "eng-USA" or "eng-USA-FEMALE").
         *
         * @deprecated Redundant functionality, checking for existence of specific sets of voice
         * data can be done on client side.
         */
        @Deprecated
        public static final String EXTRA_CHECK_VOICE_DATA_FOR = "checkVoiceDataFor";

        // extras for a TTS engine's data installation
        /**
         * Extra information received with the {@link #ACTION_TTS_DATA_INSTALLED} intent result.
         * It indicates whether the data files for the synthesis engine were successfully
         * installed. The installation was initiated with the  {@link #ACTION_INSTALL_TTS_DATA}
         * intent. The possible values for this extra are
         * {@link TextToSpeech#SUCCESS} and {@link TextToSpeech#ERROR}.
         *
         * @deprecated No longer in use. If client is interested in information about what
         * changed, it should use the ACTION_CHECK_TTS_DATA
         * intent to discover available voices.
         */
        @Deprecated
        public static final String EXTRA_TTS_DATA_INSTALLED = "dataInstalled";

        // keys for the parameters passed with speak commands. Hidden keys are used internally
        // to maintain engine state for each TextToSpeech instance.
        /**
         * @hide
         */
        public static final String KEY_PARAM_RATE = "rate";

        /**
         * @hide
         */
        public static final String KEY_PARAM_VOICE_NAME = "voiceName";

        /**
         * @hide
         */
        public static final String KEY_PARAM_LANGUAGE = "language";

        /**
         * @hide
         */
        public static final String KEY_PARAM_COUNTRY = "country";

        /**
         * @hide
         */
        public static final String KEY_PARAM_VARIANT = "variant";

        /**
         * @hide
         */
        public static final String KEY_PARAM_ENGINE = "engine";

        /**
         * @hide
         */
        public static final String KEY_PARAM_PITCH = "pitch";

        /**
         * Parameter key to specify the audio stream type to be used when speaking text
         * or playing back a file. The value should be one of the STREAM_ constants
         * defined in {@link AudioManager}.
         *
         * @see TextToSpeech#speak(CharSequence, int, Bundle, String)
         * @see TextToSpeech#playEarcon(String, int, HashMap)
         */
        public static final String KEY_PARAM_STREAM = "streamType";

        /**
         * Parameter key to specify the audio attributes to be used when
         * speaking text or playing back a file. The value should be set
         * using {@link TextToSpeech#setAudioAttributes(AudioAttributes)}.
         *
         * @see TextToSpeech#speak(CharSequence, int, Bundle, String)
         * @see TextToSpeech#playEarcon(String, int, HashMap)
         * @hide
         */
        public static final String KEY_PARAM_AUDIO_ATTRIBUTES = "audioAttributes";

        /**
         * Parameter key to identify an utterance in the
         * {@link TextToSpeech.OnUtteranceCompletedListener} after text has been
         * spoken, a file has been played back or a silence duration has elapsed.
         *
         * @see TextToSpeech#speak(CharSequence, int, Bundle, String)
         * @see TextToSpeech#playEarcon(String, int, HashMap)
         * @see TextToSpeech#synthesizeToFile(String, HashMap, String)
         */
        public static final String KEY_PARAM_UTTERANCE_ID = "utteranceId";

        /**
         * Parameter key to specify the speech volume relative to the current stream type
         * volume used when speaking text. Volume is specified as a float ranging from 0 to 1
         * where 0 is silence, and 1 is the maximum volume (the default behavior).
         *
         * @see TextToSpeech#speak(CharSequence, int, Bundle, String)
         * @see TextToSpeech#playEarcon(String, int, HashMap)
         */
        public static final String KEY_PARAM_VOLUME = "volume";

        /**
         * Parameter key to specify how the speech is panned from left to right when speaking text.
         * Pan is specified as a float ranging from -1 to +1 where -1 maps to a hard-left pan,
         * 0 to center (the default behavior), and +1 to hard-right.
         *
         * @see TextToSpeech#speak(CharSequence, int, Bundle, String)
         * @see TextToSpeech#playEarcon(String, int, HashMap)
         */
        public static final String KEY_PARAM_PAN = "pan";

        /**
         * Feature key for network synthesis. See {@link TextToSpeech#getFeatures(Locale)}
         * for a description of how feature keys work. If set (and supported by the engine
         * as per {@link TextToSpeech#getFeatures(Locale)}, the engine must
         * use network based synthesis.
         *
         * @see TextToSpeech#speak(CharSequence, int, Bundle, String)
         * @see TextToSpeech#synthesizeToFile(String, java.util.HashMap, String)
         * @see TextToSpeech#getFeatures(java.util.Locale)
         *
         * @deprecated Starting from API level 21, to select network synthesis, call
         * {@link TextToSpeech#getVoices()}, find a suitable network voice
         * ({@link Voice#isNetworkConnectionRequired()}) and pass it
         * to {@link TextToSpeech#setVoice(Voice)}.
         */
        @Deprecated
        public static final String KEY_FEATURE_NETWORK_SYNTHESIS = "networkTts";

        /**
         * Feature key for embedded synthesis. See {@link TextToSpeech#getFeatures(Locale)}
         * for a description of how feature keys work. If set and supported by the engine
         * as per {@link TextToSpeech#getFeatures(Locale)}, the engine must synthesize
         * text on-device (without making network requests).
         *
         * @see TextToSpeech#speak(CharSequence, int, Bundle, String)
         * @see TextToSpeech#synthesizeToFile(String, java.util.HashMap, String)
         * @see TextToSpeech#getFeatures(java.util.Locale)

         * @deprecated Starting from API level 21, to select embedded synthesis, call
         * ({@link TextToSpeech#getVoices()}, find a suitable embedded voice
         * ({@link Voice#isNetworkConnectionRequired()}) and pass it
         * to {@link TextToSpeech#setVoice(Voice)}).
         */
        @Deprecated
        public static final String KEY_FEATURE_EMBEDDED_SYNTHESIS = "embeddedTts";

        /**
         * Parameter key to specify an audio session identifier (obtained from
         * {@link AudioManager#generateAudioSessionId()}) that will be used by the request audio
         * output. It can be used to associate one of the {@link android.media.audiofx.AudioEffect}
         * objects with the synthesis (or earcon) output.
         *
         * @see TextToSpeech#speak(CharSequence, int, Bundle, String)
         * @see TextToSpeech#playEarcon(String, int, HashMap)
         */
        public static final String KEY_PARAM_SESSION_ID = "sessionId";

        /**
         * Feature key that indicates that the voice may need to download additional data to be fully
         * functional. The download will be triggered by calling
         * {@link TextToSpeech#setVoice(Voice)} or {@link TextToSpeech#setLanguage(Locale)}.
         * Until download is complete, each synthesis request will either report
         * {@link TextToSpeech#ERROR_NOT_INSTALLED_YET} error, or use a different voice to synthesize
         * the request. This feature should NOT be used as a key of a request parameter.
         *
         * @see TextToSpeech#getFeatures(java.util.Locale)
         * @see Voice#getFeatures()
         */
        public static final String KEY_FEATURE_NOT_INSTALLED = "notInstalled";

        /**
         * Feature key that indicate that a network timeout can be set for the request. If set and
         * supported as per {@link TextToSpeech#getFeatures(Locale)} or {@link Voice#getFeatures()},
         * it can be used as request parameter to set the maximum allowed time for a single
         * request attempt, in milliseconds, before synthesis fails. When used as a key of
         * a request parameter, its value should be a string with an integer value.
         *
         * @see TextToSpeech#getFeatures(java.util.Locale)
         * @see Voice#getFeatures()
         */
        public static final String KEY_FEATURE_NETWORK_TIMEOUT_MS = "networkTimeoutMs";

        /**
         * Feature key that indicates that network request retries count can be set for the request.
         * If set and supported as per {@link TextToSpeech#getFeatures(Locale)} or
         * {@link Voice#getFeatures()}, it can be used as a request parameter to set the
         * number of network request retries that are attempted in case of failure. When used as
         * a key of a request parameter, its value should be a string with an integer value.
         *
         * @see TextToSpeech#getFeatures(java.util.Locale)
         * @see Voice#getFeatures()
         */
        public static final String KEY_FEATURE_NETWORK_RETRIES_COUNT = "networkRetriesCount";
    }

    private static final String ENGINE_NAME = "android.atl.speech";
    private static final String ENGINE_LABEL = "System speech";

    // hostEvent's: enum speech_event of src/shared/speech_service.h
    private static final int EVENT_START = 0;
    private static final int EVENT_DONE = 1;
    private static final int EVENT_STOP = 2;
    private static final int EVENT_ERROR = 3;

    private final Handler mMainHandler;
    private final Object mLock = new Object();
    // guarded by mLock, as the rest
    private long mClient; // 0: the open failed, or shutdown
    private boolean mReady;
    private boolean mFailed;
    private OnInitListener mInitListener;
    private List<HostVoice> mVoices = new ArrayList<>();
    private final Bundle mParams = new Bundle();
    private volatile UtteranceProgressListener mUtteranceProgressListener;

    /** A voice with its locale's ISO 639-2/T and ISO 3166 alpha-3 codes, which language requests carry. */
    private static final class HostVoice {
        final Voice voice;
        final String language;
        final String country;
        final boolean preferred;

        HostVoice(Voice voice, boolean preferred) {
            this.voice = voice;
            this.language = iso3Language(voice.getLocale());
            this.country = iso3Country(voice.getLocale());
            this.preferred = preferred;
        }
    }

    // 0: context's app ended, or no host runs it
    private static native long nativeOpen(TextToSpeech self, Context context);
    private static native void nativeShutdown(long client);
    // false, as the next two: the app ended
    private static native boolean nativeSpeak(long client, String text, int queueMode, String utteranceId, String voice, int rate, int pitch, float volume);
    private static native boolean nativeSilence(long client, long durationInMs, int queueMode, String utteranceId);
    private static native boolean nativeStop(long client);
    private static native boolean nativeIsSpeaking(long client);
    // per voice: its id, BCP 47 language, Voice.QUALITY_* and "1" for the host's own choice for the language
    private static native String[] nativeVoices(long client);

    /**
     * The constructor for the TextToSpeech class, using the default TTS engine.
     *
     * @param listener called on the context's main thread once the engine initialized or failed to
     */
    public TextToSpeech(Context context, OnInitListener listener) {
        this(context, listener, null);
    }

    /**
     * As above; an engine that isn't installed falls back to the default one, as in AOSP.
     */
    public TextToSpeech(Context context, OnInitListener listener, String engine) {
        mMainHandler = new Handler(context.getMainLooper());
        synchronized (mLock) {
            mInitListener = listener;
            mClient = nativeOpen(this, context);
            if (mClient == 0)
                mMainHandler.post(() -> hostInit(false));
        }
    }

    // on the app's main thread, once
    private void hostInit(boolean ok) {
        OnInitListener listener;
        synchronized (mLock) {
            if (ok) {
                if (mClient == 0)
                    return; // shut down meanwhile
                mVoices = voicesOf(nativeVoices(mClient));
                mReady = true;
                Voice voice = defaultVoice();
                if (voice == null && !mVoices.isEmpty())
                    voice = mVoices.get(0).voice;
                if (voice != null)
                    useVoice(voice);
            } else {
                mFailed = true;
                close();
            }
            listener = mInitListener;
            mInitListener = null;
        }
        if (listener != null)
            listener.onInit(ok ? SUCCESS : ERROR);
    }

    // on the app's main thread; none comes after shutdown
    private void hostEvent(int event, String utteranceId, int arg) {
        UtteranceProgressListener listener = mUtteranceProgressListener;
        if (listener == null)
            return;
        switch (event) {
            case EVENT_START:
                listener.onStart(utteranceId);
                break;
            case EVENT_DONE:
                listener.onDone(utteranceId);
                break;
            case EVENT_STOP:
                listener.onStop(utteranceId, arg != 0);
                break;
            case EVENT_ERROR:
                listener.onError(utteranceId, arg);
                break;
        }
    }

    private static List<HostVoice> voicesOf(String[] fields) {
        List<HostVoice> voices = new ArrayList<>();
        for (int i = 0; i + 3 < fields.length; i += 4) {
            Voice voice = new Voice(fields[i], Locale.forLanguageTag(fields[i + 1]), Integer.parseInt(fields[i + 2]),
                    Voice.LATENCY_NORMAL, false, new HashSet<String>());
            voices.add(new HostVoice(voice, fields[i + 3].equals("1")));
        }
        return voices;
    }

    private static String iso3Language(Locale locale) {
        try {
            return locale.getISO3Language();
        } catch (MissingResourceException e) {
            return locale.getLanguage();
        }
    }

    private static String iso3Country(Locale locale) {
        try {
            return locale.getISO3Country();
        } catch (MissingResourceException e) {
            return locale.getCountry();
        }
    }

    // under mLock
    private boolean ready(String method) {
        if (mReady)
            return true;
        Log.w(TAG, method + " failed: not bound to TTS engine");
        return false;
    }

    // under mLock
    private void close() {
        mReady = false;
        if (mClient != 0) {
            nativeShutdown(mClient);
            mClient = 0;
        }
    }

    /**
     * Releases the resources used by the TextToSpeech engine. No callback comes after it.
     */
    public void shutdown() {
        synchronized (mLock) {
            mInitListener = null;
            close();
        }
    }

    /**
     * Android plays the sound resource where the text is spoken; here the text itself is spoken.
     */
    public int addSpeech(String text, String packagename, int resourceId) {
        return SUCCESS;
    }

    public int addSpeech(CharSequence text, String packagename, int resourceId) {
        return SUCCESS;
    }

    public int addSpeech(String text, String filename) {
        return SUCCESS;
    }

    public int addSpeech(CharSequence text, File file) {
        return SUCCESS;
    }

    public int addSpeech(CharSequence text, Uri uri) {
        return SUCCESS;
    }

    /**
     * No earcon plays yet (:=general-todo::ATL-347=:).
     */
    public int addEarcon(String earcon, String packagename, int resourceId) {
        return ERROR;
    }

    @Deprecated
    public int addEarcon(String earcon, String filename) {
        return ERROR;
    }

    public int addEarcon(String earcon, File file) {
        return ERROR;
    }

    public int addEarcon(String earcon, Uri uri) {
        return ERROR;
    }

    /**
     * Speaks the text using the specified queuing strategy and speech parameters, after AOSP's
     * checks: a text over {@link #getMaxSpeechInputLength()} is an error, told to the listener too.
     *
     * @param params {@link Engine#KEY_PARAM_VOLUME} is used, and the voice, rate and pitch keys
     */
    public int speak(final CharSequence text,
                     final int queueMode,
                     final Bundle params,
                     final String utteranceId) {
        synchronized (mLock) {
            if (!ready("speak") || text == null)
                return ERROR;
            if (text.length() > getMaxSpeechInputLength()) {
                Log.w(TAG, "Text too long: " + text.length() + " chars");
                if (utteranceId != null)
                    mMainHandler.post(() -> refused(utteranceId));
                return ERROR;
            }
            Bundle all = new Bundle(mParams);
            if (params != null)
                all.putAll(params);
            Object volume = all.get(Engine.KEY_PARAM_VOLUME);
            float gain = volume instanceof Float || volume instanceof Double ? ((Number)volume).floatValue() : Engine.DEFAULT_VOLUME;
            String voice = all.getString(Engine.KEY_PARAM_VOICE_NAME);
            if (voice == null)
                voice = mParams.getString(Engine.KEY_PARAM_VOICE_NAME);
            return nativeSpeak(mClient, text.toString(), queueMode, utteranceId,
                    voice,
                    all.getInt(Engine.KEY_PARAM_RATE, Engine.DEFAULT_RATE),
                    all.getInt(Engine.KEY_PARAM_PITCH, Engine.DEFAULT_PITCH),
                    gain >= 0 ? Math.min(gain, 1) : 0) ? SUCCESS : ERROR;
        }
    }

    private void refused(String utteranceId) {
        synchronized (mLock) {
            if (!mReady)
                return;
        }
        hostEvent(EVENT_ERROR, utteranceId, ERROR_INVALID_REQUEST);
    }

    @Deprecated
    public int speak(final String text, final int queueMode, final HashMap<String, String> params) {
        return speak(text, queueMode, bundleOf(params), utteranceIdOf(params));
    }

    public int playEarcon(final String earcon, final int queueMode,
            final Bundle params, final String utteranceId) {
        return ERROR;
    }

    @Deprecated
    public int playEarcon(final String earcon, final int queueMode,
            final HashMap<String, String> params) {
        return ERROR;
    }

    /**
     * Plays silence for the specified amount of time using the specified queue mode.
     */
    public int playSilentUtterance(final long durationInMs, final int queueMode,
            final String utteranceId) {
        synchronized (mLock) {
            return ready("playSilentUtterance") && nativeSilence(mClient, durationInMs, queueMode, utteranceId) ? SUCCESS : ERROR;
        }
    }

    @Deprecated
    public int playSilence(final long durationInMs, final int queueMode,
            final HashMap<String, String> params) {
        return playSilentUtterance(durationInMs, queueMode, utteranceIdOf(params));
    }

    /**
     * The engine's features for the locale: the host's engine has none. Null before the init.
     */
    @Deprecated
    public Set<String> getFeatures(final Locale locale) {
        synchronized (mLock) {
            return ready("getFeatures") ? new HashSet<String>() : null;
        }
    }

    /**
     * Whether the app's queue holds something said or waiting, of any of its TextToSpeech objects.
     */
    public boolean isSpeaking() {
        synchronized (mLock) {
            return ready("isSpeaking") && nativeIsSpeaking(mClient);
        }
    }

    /**
     * Interrupts this object's current utterance and discards its others in the queue.
     */
    public int stop() {
        synchronized (mLock) {
            return ready("stop") && nativeStop(mClient) ? SUCCESS : ERROR;
        }
    }

    /**
     * Sets the speech rate: 1.0 is the normal one, 2.0 twice as fast.
     */
    public int setSpeechRate(float speechRate) {
        return putPercent(Engine.KEY_PARAM_RATE, speechRate);
    }

    /**
     * Sets the speech pitch: 1.0 is the normal one.
     */
    public int setPitch(float pitch) {
        return putPercent(Engine.KEY_PARAM_PITCH, pitch);
    }

    private int putPercent(String key, float value) {
        int percent = (int)(value * 100);
        if (percent <= 0)
            return ERROR;
        synchronized (mLock) {
            mParams.putInt(key, percent);
        }
        return SUCCESS;
    }

    /**
     * Accepted and unused: speech plays in the host's own session (:=general-todo::ATL-348=:).
     */
    public int setAudioAttributes(AudioAttributes audioAttributes) {
        return audioAttributes != null ? SUCCESS : ERROR;
    }

    /** @hide */
    public String getCurrentEngine() {
        synchronized (mLock) {
            return mClient != 0 ? ENGINE_NAME : null;
        }
    }

    /**
     * The device's locale, by its three-letter codes.
     */
    @Deprecated
    public Locale getDefaultLanguage() {
        synchronized (mLock) {
            if (!ready("getDefaultLanguage"))
                return null;
        }
        Locale locale = Locale.getDefault();
        return new Locale(iso3Language(locale), iso3Country(locale), locale.getVariant());
    }

    // LANG_* for a language in ISO 639-2/T and a country in ISO 3166 alpha-3
    private static int status(HostVoice voice, String language, String country, String variant) {
        if (!voice.language.equals(language))
            return LANG_NOT_SUPPORTED;
        if (country.isEmpty() || !voice.country.equals(country))
            return LANG_AVAILABLE;
        if (variant.isEmpty() || !voice.voice.getLocale().getVariant().equals(variant))
            return LANG_COUNTRY_AVAILABLE;
        return LANG_COUNTRY_VAR_AVAILABLE;
    }

    // under mLock: the voice for the locale, null for none: the nearest locale, for a language alone
    // the device's country, then the host's choice
    private HostVoice bestVoice(String language, String country, String variant) {
        String deviceCountry = iso3Country(Locale.getDefault());
        HostVoice best = null;
        int bestScore = -1;
        for (HostVoice voice : mVoices) {
            int status = status(voice, language, country, variant);
            if (status < LANG_AVAILABLE)
                continue;
            int score = status * 4 + (voice.country.equals(deviceCountry) ? 2 : 0) + (voice.preferred ? 1 : 0);
            if (score > bestScore) {
                best = voice;
                bestScore = score;
            }
        }
        return best;
    }

    // under mLock; null: none for the locale, or a locale without ISO 639-2/T or ISO 3166 codes
    private HostVoice bestVoice(Locale loc) {
        try {
            return bestVoice(loc.getISO3Language(), loc.getISO3Country(), loc.getVariant());
        } catch (MissingResourceException e) {
            Log.w(TAG, "Couldn't retrieve the ISO codes for locale: " + loc, e);
            return null;
        }
    }

    // under mLock
    private void useVoice(Voice voice) {
        mParams.putString(Engine.KEY_PARAM_VOICE_NAME, voice.getName());
        mParams.putString(Engine.KEY_PARAM_LANGUAGE, iso3Language(voice.getLocale()));
        mParams.putString(Engine.KEY_PARAM_COUNTRY, iso3Country(voice.getLocale()));
        mParams.putString(Engine.KEY_PARAM_VARIANT, voice.getLocale().getVariant());
    }

    /**
     * Sets the text-to-speech language, by the voice for it.
     *
     * @return {@link #LANG_AVAILABLE} or above when it is set, else {@link #LANG_NOT_SUPPORTED}
     */
    public int setLanguage(final Locale loc) {
        synchronized (mLock) {
            if (!ready("setLanguage") || loc == null)
                return LANG_NOT_SUPPORTED;
            HostVoice voice = bestVoice(loc);
            if (voice == null)
                return LANG_NOT_SUPPORTED;
            useVoice(voice.voice);
            return status(voice, iso3Language(loc), iso3Country(loc), loc.getVariant());
        }
    }

    /**
     * The voice's locale, by its three-letter codes.
     */
    @Deprecated
    public Locale getLanguage() {
        synchronized (mLock) {
            if (!ready("getLanguage"))
                return null;
            return new Locale(mParams.getString(Engine.KEY_PARAM_LANGUAGE, ""),
                    mParams.getString(Engine.KEY_PARAM_COUNTRY, ""),
                    mParams.getString(Engine.KEY_PARAM_VARIANT, ""));
        }
    }

    public Set<Locale> getAvailableLanguages() {
        synchronized (mLock) {
            if (!ready("getAvailableLanguages"))
                return null;
            Set<Locale> locales = new HashSet<Locale>();
            for (HostVoice voice : mVoices)
                locales.add(voice.voice.getLocale());
            return locales;
        }
    }

    public Set<Voice> getVoices() {
        synchronized (mLock) {
            if (!ready("getVoices"))
                return null;
            Set<Voice> voices = new HashSet<Voice>();
            for (HostVoice voice : mVoices)
                voices.add(voice.voice);
            return voices;
        }
    }

    // under mLock
    private Voice voiceNamed(String name) {
        for (HostVoice voice : mVoices) {
            if (voice.voice.getName().equals(name))
                return voice.voice;
        }
        return null;
    }

    public int setVoice(final Voice voice) {
        synchronized (mLock) {
            if (!ready("setVoice"))
                return LANG_NOT_SUPPORTED;
            if (voiceNamed(voice.getName()) == null)
                return ERROR;
            useVoice(voice);
            return SUCCESS;
        }
    }

    public Voice getVoice() {
        synchronized (mLock) {
            return ready("getVoice") ? voiceNamed(mParams.getString(Engine.KEY_PARAM_VOICE_NAME, "")) : null;
        }
    }

    // under mLock
    private Voice defaultVoice() {
        HostVoice voice = bestVoice(Locale.getDefault());
        return voice != null ? voice.voice : null;
    }

    /**
     * The voice for the device's locale, null when the host has none for its language.
     */
    public Voice getDefaultVoice() {
        synchronized (mLock) {
            return ready("getDefaultVoice") ? defaultVoice() : null;
        }
    }

    public int isLanguageAvailable(final Locale loc) {
        synchronized (mLock) {
            if (!ready("isLanguageAvailable"))
                return LANG_NOT_SUPPORTED;
            HostVoice voice = bestVoice(loc);
            return voice == null ? LANG_NOT_SUPPORTED
                    : status(voice, iso3Language(loc), iso3Country(loc), loc.getVariant());
        }
    }

    /**
     * No speech goes to a file yet (:=general-todo::ATL-347=:).
     */
    public int synthesizeToFile(final CharSequence text, final Bundle params,
            final ParcelFileDescriptor fileDescriptor, final String utteranceId) {
        return ERROR;
    }

    public int synthesizeToFile(final CharSequence text, final Bundle params,
            final File file, final String utteranceId) {
        return ERROR;
    }

    @Deprecated
    public int synthesizeToFile(final String text, final HashMap<String, String> params,
            final String filename) {
        return ERROR;
    }

    private static String utteranceIdOf(HashMap<String, String> params) {
        return params == null ? null : params.get(Engine.KEY_PARAM_UTTERANCE_ID);
    }

    // the parameters speak uses
    private static Bundle bundleOf(HashMap<String, String> params) {
        Bundle bundle = new Bundle();
        String volume = params == null ? null : params.get(Engine.KEY_PARAM_VOLUME);
        if (!TextUtils.isEmpty(volume)) {
            try {
                bundle.putFloat(Engine.KEY_PARAM_VOLUME, Float.parseFloat(volume));
            } catch (NumberFormatException e) {
                // as if it weren't there
            }
        }
        return bundle;
    }

    /**
     * Replaces a listener of either kind; its calls come on the app's main thread.
     */
    @Deprecated
    public int setOnUtteranceCompletedListener(final OnUtteranceCompletedListener listener) {
        mUtteranceProgressListener = UtteranceProgressListener.from(listener);
        return SUCCESS;
    }

    public int setOnUtteranceProgressListener(UtteranceProgressListener listener) {
        mUtteranceProgressListener = listener;
        return SUCCESS;
    }

    /**
     * The host's engine stays, as an engine that isn't installed falls back to the default one.
     */
    @Deprecated
    public int setEngineByPackageName(String enginePackageName) {
        synchronized (mLock) {
            return mClient != 0 ? SUCCESS : ERROR;
        }
    }

    /**
     * The package name of the default engine, null once the init failed.
     */
    public String getDefaultEngine() {
        synchronized (mLock) {
            return mFailed ? null : ENGINE_NAME;
        }
    }

    @Deprecated
    public boolean areDefaultsEnforced() {
        return false;
    }

    /**
     * The host's engine, or none once the init failed.
     */
    public List<EngineInfo> getEngines() {
        List<EngineInfo> engines = new ArrayList<EngineInfo>();
        String name = getDefaultEngine();
        if (name != null) {
            EngineInfo engine = new EngineInfo();
            engine.name = name;
            engine.label = ENGINE_LABEL;
            engine.system = true;
            engines.add(engine);
        }
        return engines;
    }

    /**
     * Information about an installed text-to-speech engine.
     *
     * @see TextToSpeech#getEngines
     */
    public static class EngineInfo {
        /**
         * Engine package name..
         */
        public String name;
        /**
         * Localized label for the engine.
         */
        public String label;
        /**
         * Icon for the engine.
         */
        public int icon;
        /**
         * Whether this engine is a part of the system
         * image.
         *
         * @hide
         */
        public boolean system;
        /**
         * The priority the engine declares for the the intent filter
         * {@code android.intent.action.TTS_SERVICE}
         *
         * @hide
         */
        public int priority;

        @Override
        public String toString() {
            return "EngineInfo{name=" + name + "}";
        }

    }

    /**
     * Limit of length of input string passed to speak and synthesizeToFile.
     *
     * @see #speak
     * @see #synthesizeToFile
     */
    public static int getMaxSpeechInputLength() {
        return 4000;
    }
}
