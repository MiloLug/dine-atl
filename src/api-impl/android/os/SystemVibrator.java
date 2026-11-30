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
 * From core/java/android/os/SystemVibrator.java at android-security-10.0.0_r75, modified for ATL:
 * one per app (ATLLoadedApp.vibrator); its binder calls become calls into the shared vibrator
 * service (src/shared/vibrator_service.c), and the Java parts of
 * services/core/java/com/android/server/VibratorService.java (Copyright (C) 2008) and of
 * services/core/java/com/android/server/policy/PhoneWindowManager.java (Copyright (C) 2006) at the
 * same tag run here, the intensity settings at their defaults.
 */

package android.os;

import android.atl.ATLLoadedApp;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.media.AudioAttributes;
import android.provider.Settings;
import android.util.Slog;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Vibrator implementation that controls the main system vibrator.
 *
 * @hide
 */
public class SystemVibrator extends Vibrator {
    private static final String TAG = "Vibrator";
    private static final String SERVICE_TAG = "VibratorService";

    // what PhoneWindowManager's haptic feedback vibrates with: system_server's own SystemVibrator's,
    // which no app's cancel or end stops
    private static final long SYSTEM_TOKEN = 0;
    private static final AtomicLong sTokens = new AtomicLong(SYSTEM_TOKEN + 1);

    private static final long[] DOUBLE_CLICK_EFFECT_FALLBACK_TIMINGS = { 0, 30, 100, 30 };
    private static final long MAX_HAPTIC_FEEDBACK_DURATION = 5000;
    // config_calendarDateVibePattern at the tag: ATL's framework-res has no such array
    private static final long[] CALENDAR_DATE_VIBE_PATTERN = { 125, 30 };

    private static SparseArray<VibrationEffect> sFallbackEffects; // under SystemVibrator.class
    private static int sDefaultVibrationAmplitude;
    private static boolean sHapticTextHandleEnabled;
    private static long[] sSafeModeEnabledVibePattern;

    private final ATLLoadedApp mApp;
    private final long mToken = sTokens.getAndIncrement();

    /** @hide the app's, ATLLoadedApp.vibrator's */
    public SystemVibrator(ATLLoadedApp app) {
        super(app.pkg.packageName, app.default_resources);
        mApp = app;
    }

    @Override
    public boolean hasVibrator() {
        return nativeHasVibrator();
    }

    @Override
    public boolean hasAmplitudeControl() {
        return nativeHasAmplitudeControl();
    }

    @Override
    public void vibrate(int uid, String opPkg, VibrationEffect effect,
            String reason, AudioAttributes attributes) {
        /* Copyright (C) 2008 The Android Open Source Project */
        if (mApp.checkPermission(android.Manifest.permission.VIBRATE)
                != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("Requires VIBRATE permission");
        }
        play(mApp, mToken, effect, usageForAttributes(attributes));
    }

    private static int usageForAttributes(AudioAttributes attributes) {
        return attributes != null ? attributes.getUsage() : AudioAttributes.USAGE_UNKNOWN;
    }

    @Override
    public void cancel() {
        /* Copyright (C) 2008 The Android Open Source Project */
        mApp.enforcePermission(android.Manifest.permission.VIBRATE, "cancelVibrate");
        nativeCancel(mToken);
    }

    /**
     * View.performHapticFeedback's: PhoneWindowManager's, which vibrates as the system, so the app
     * needs no VIBRATE; the settings are read through context.
     *
     * @hide
     */
    public boolean performHapticFeedback(Context context, int effectId, boolean always) {
        /* Copyright (C) 2006 The Android Open Source Project */
        if (!hasVibrator()) {
            return false;
        }
        final boolean hapticsDisabled = Settings.System.getInt(context.getContentResolver(),
                Settings.System.HAPTIC_FEEDBACK_ENABLED, 0) == 0;
        if (hapticsDisabled && !always) {
            return false;
        }

        VibrationEffect effect = getVibrationEffect(effectId);
        if (effect == null) {
            return false;
        }

        play(null, SYSTEM_TOKEN, effect, AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);
        return true;
    }

    /* Copyright (C) 2006 The Android Open Source Project */
    private static VibrationEffect getVibrationEffect(int effectId) {
        long[] pattern;
        switch (effectId) {
            case HapticFeedbackConstants.CONTEXT_CLICK:
                return VibrationEffect.get(VibrationEffect.EFFECT_TICK);
            case HapticFeedbackConstants.TEXT_HANDLE_MOVE:
                if (!hapticTextHandleEnabled()) {
                    return null;
                }
                // fallthrough
            case HapticFeedbackConstants.CLOCK_TICK:
                return VibrationEffect.get(VibrationEffect.EFFECT_TEXTURE_TICK);
            case HapticFeedbackConstants.KEYBOARD_RELEASE:
            case HapticFeedbackConstants.VIRTUAL_KEY_RELEASE:
            case HapticFeedbackConstants.ENTRY_BUMP:
            case HapticFeedbackConstants.DRAG_CROSSING:
            case HapticFeedbackConstants.GESTURE_END:
                return VibrationEffect.get(VibrationEffect.EFFECT_TICK, false);
            case HapticFeedbackConstants.KEYBOARD_TAP: // == KEYBOARD_PRESS
            case HapticFeedbackConstants.VIRTUAL_KEY:
            case HapticFeedbackConstants.EDGE_RELEASE:
            case HapticFeedbackConstants.CONFIRM:
            case HapticFeedbackConstants.GESTURE_START:
                return VibrationEffect.get(VibrationEffect.EFFECT_CLICK);
            case HapticFeedbackConstants.LONG_PRESS:
            case HapticFeedbackConstants.EDGE_SQUEEZE:
                return VibrationEffect.get(VibrationEffect.EFFECT_HEAVY_CLICK);
            case HapticFeedbackConstants.REJECT:
                return VibrationEffect.get(VibrationEffect.EFFECT_DOUBLE_CLICK);

            case HapticFeedbackConstants.CALENDAR_DATE:
                pattern = CALENDAR_DATE_VIBE_PATTERN;
                break;
            case HapticFeedbackConstants.SAFE_MODE_ENABLED:
                pattern = safeModeEnabledVibePattern();
                break;

            default:
                return null;
        }
        if (pattern.length == 0) {
            // No vibration
            return null;
        } else if (pattern.length == 1) {
            // One-shot vibration
            return VibrationEffect.createOneShot(pattern[0], VibrationEffect.DEFAULT_AMPLITUDE);
        } else {
            // Pattern vibration
            return VibrationEffect.createWaveform(pattern, -1);
        }
    }

    // VibratorService.vibrate's and startVibrationLocked's part that needs no global state, then
    // the shared service
    private void play(ATLLoadedApp owner, long token, VibrationEffect effect, int usageHint) {
        if (!verifyVibrationEffect(effect)) {
            return;
        }
        final int intensity = getCurrentIntensity(usageHint, effect);
        if (intensity == Vibrator.VIBRATION_INTENSITY_OFF) {
            return;
        }
        int[] effects = new int[0];
        int strength = 0;
        VibrationEffect timed = effect;
        if (effect instanceof VibrationEffect.Prebaked) {
            VibrationEffect.Prebaked prebaked = (VibrationEffect.Prebaked) effect;
            // Prebaked effects are always just a direct translation from intensity to
            // EffectStrength.
            strength = intensityToEffectStrength(intensity);
            timed = prebaked.shouldFallback() ? getFallbackEffect(prebaked.getId()) : null;
            if (timed instanceof VibrationEffect.Prebaked) {
                effects = new int[] { prebaked.getId(), ((VibrationEffect.Prebaked) timed).getId() };
                timed = null;
            } else {
                effects = new int[] { prebaked.getId() };
            }
        }
        long[] timings = new long[0];
        int[] amplitudes = new int[0];
        int repeat = -1;
        if (timed instanceof VibrationEffect.OneShot) {
            VibrationEffect.OneShot oneShot = (VibrationEffect.OneShot) timed;
            timings = new long[] { oneShot.getDuration() };
            amplitudes = new int[] { oneShot.getAmplitude() };
        } else if (timed instanceof VibrationEffect.Waveform) {
            VibrationEffect.Waveform waveform = (VibrationEffect.Waveform) timed;
            timings = waveform.getTimings();
            amplitudes = waveform.getAmplitudes();
            repeat = waveform.getRepeatIndex();
        }
        boolean scaled = timed != null && isScaled(usageHint, timed);
        nativeVibrate(owner, token, effects, strength, timings, amplitudes, repeat,
                timed instanceof VibrationEffect.OneShot, scaled, defaultVibrationAmplitude());
    }

    /* Copyright (C) 2008 The Android Open Source Project */
    private static boolean verifyVibrationEffect(VibrationEffect effect) {
        if (effect == null) {
            // Effect must not be null.
            Slog.wtf(SERVICE_TAG, "effect must not be null");
            return false;
        }
        try {
            effect.validate();
        } catch (Exception e) {
            Slog.wtf(SERVICE_TAG, "Encountered issue when verifying VibrationEffect.", e);
            return false;
        }
        return true;
    }

    /* Copyright (C) 2008 The Android Open Source Project */
    // VibratorService.getCurrentIntensityLocked, each setting at its default
    private int getCurrentIntensity(int usageHint, VibrationEffect effect) {
        if (isRingtone(usageHint)) {
            return getDefaultRingVibrationIntensity();
        } else if (isNotification(usageHint)) {
            return getDefaultNotificationVibrationIntensity();
        } else if (isHapticFeedback(usageHint, effect)) {
            return getDefaultHapticFeedbackIntensity();
        } else if (isAlarm(usageHint)) {
            return Vibrator.VIBRATION_INTENSITY_HIGH;
        } else {
            return Vibrator.VIBRATION_INTENSITY_MEDIUM;
        }
    }

    /* Copyright (C) 2008 The Android Open Source Project */
    // VibratorService.applyVibrationIntensityScalingLocked scales what has a default intensity
    private static boolean isScaled(int usageHint, VibrationEffect effect) {
        return isRingtone(usageHint) || isNotification(usageHint)
                || isHapticFeedback(usageHint, effect) || isAlarm(usageHint);
    }

    /* Copyright (C) 2008 The Android Open Source Project */
    private static int intensityToEffectStrength(int intensity) {
        switch (intensity) {
            case Vibrator.VIBRATION_INTENSITY_LOW:
                return VibrationEffect.EFFECT_STRENGTH_LIGHT;
            case Vibrator.VIBRATION_INTENSITY_MEDIUM:
                return VibrationEffect.EFFECT_STRENGTH_MEDIUM;
            case Vibrator.VIBRATION_INTENSITY_HIGH:
                return VibrationEffect.EFFECT_STRENGTH_STRONG;
            default:
                Slog.w(SERVICE_TAG, "Got unexpected vibration intensity: " + intensity);
                return VibrationEffect.EFFECT_STRENGTH_STRONG;
        }
    }

    /* Copyright (C) 2008 The Android Open Source Project */
    private static boolean isHapticFeedback(int usageHint, VibrationEffect effect) {
        if (usageHint == AudioAttributes.USAGE_ASSISTANCE_SONIFICATION) {
            return true;
        }
        if (effect instanceof VibrationEffect.Prebaked) {
            VibrationEffect.Prebaked prebaked = (VibrationEffect.Prebaked) effect;
            switch (prebaked.getId()) {
                case VibrationEffect.EFFECT_CLICK:
                case VibrationEffect.EFFECT_DOUBLE_CLICK:
                case VibrationEffect.EFFECT_HEAVY_CLICK:
                case VibrationEffect.EFFECT_TEXTURE_TICK:
                case VibrationEffect.EFFECT_TICK:
                case VibrationEffect.EFFECT_POP:
                case VibrationEffect.EFFECT_THUD:
                    return true;
                default:
                    Slog.w(SERVICE_TAG, "Unknown prebaked vibration effect, "
                            + "assuming it isn't haptic feedback.");
                    return false;
            }
        }
        final long duration = effect.getDuration();
        return duration >= 0 && duration < MAX_HAPTIC_FEEDBACK_DURATION;
    }

    /* Copyright (C) 2008 The Android Open Source Project */
    private static boolean isNotification(int usageHint) {
        switch (usageHint) {
            case AudioAttributes.USAGE_NOTIFICATION:
            case AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST:
            case AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT:
            case AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED:
                return true;
            default:
                return false;
        }
    }

    /* Copyright (C) 2008 The Android Open Source Project */
    private static boolean isRingtone(int usageHint) {
        return usageHint == AudioAttributes.USAGE_NOTIFICATION_RINGTONE;
    }

    /* Copyright (C) 2008 The Android Open Source Project */
    private static boolean isAlarm(int usageHint) {
        return usageHint == AudioAttributes.USAGE_ALARM;
    }

    // VibratorService's and PhoneWindowManager's configuration, from the system's resources
    private static synchronized void loadConfig() {
        if (sFallbackEffects != null) {
            return;
        }
        Resources res = Resources.getSystem();
        sDefaultVibrationAmplitude = res.getInteger(
                com.android.internal.R.integer.config_defaultVibrationAmplitude);
        sHapticTextHandleEnabled = res.getBoolean(
                com.android.internal.R.bool.config_enableHapticTextHandle);
        sSafeModeEnabledVibePattern = getLongIntArray(res,
                com.android.internal.R.array.config_safeModeEnabledVibePattern);

        /* Copyright (C) 2008 The Android Open Source Project */
        VibrationEffect clickEffect = createEffectFromResource(res,
                com.android.internal.R.array.config_virtualKeyVibePattern);
        VibrationEffect doubleClickEffect = VibrationEffect.createWaveform(
                DOUBLE_CLICK_EFFECT_FALLBACK_TIMINGS, -1 /*repeatIndex*/);
        VibrationEffect heavyClickEffect = createEffectFromResource(res,
                com.android.internal.R.array.config_longPressVibePattern);
        VibrationEffect tickEffect = createEffectFromResource(res,
                com.android.internal.R.array.config_clockTickVibePattern);

        SparseArray<VibrationEffect> fallbackEffects = new SparseArray<>();
        fallbackEffects.put(VibrationEffect.EFFECT_CLICK, clickEffect);
        fallbackEffects.put(VibrationEffect.EFFECT_DOUBLE_CLICK, doubleClickEffect);
        fallbackEffects.put(VibrationEffect.EFFECT_TICK, tickEffect);
        fallbackEffects.put(VibrationEffect.EFFECT_HEAVY_CLICK, heavyClickEffect);

        fallbackEffects.put(VibrationEffect.EFFECT_TEXTURE_TICK,
                VibrationEffect.get(VibrationEffect.EFFECT_TICK, false));
        sFallbackEffects = fallbackEffects;
    }

    private static synchronized VibrationEffect getFallbackEffect(int effectId) {
        loadConfig();
        return sFallbackEffects.get(effectId);
    }

    private static synchronized int defaultVibrationAmplitude() {
        loadConfig();
        return sDefaultVibrationAmplitude;
    }

    private static synchronized boolean hapticTextHandleEnabled() {
        loadConfig();
        return sHapticTextHandleEnabled;
    }

    private static synchronized long[] safeModeEnabledVibePattern() {
        loadConfig();
        return sSafeModeEnabledVibePattern;
    }

    /* Copyright (C) 2008 The Android Open Source Project */
    private static VibrationEffect createEffectFromResource(Resources res, int resId) {
        long[] timings = getLongIntArray(res, resId);
        return createEffectFromTimings(timings);
    }

    /* Copyright (C) 2008 The Android Open Source Project */
    private static VibrationEffect createEffectFromTimings(long[] timings) {
        if (timings == null || timings.length == 0) {
            return null;
        } else if (timings.length == 1) {
            return VibrationEffect.createOneShot(timings[0], VibrationEffect.DEFAULT_AMPLITUDE);
        } else {
            return VibrationEffect.createWaveform(timings, -1);
        }
    }

    /* Copyright (C) 2008 The Android Open Source Project */
    private static long[] getLongIntArray(Resources r, int resid) {
        int[] ar = r.getIntArray(resid);
        if (ar == null) {
            return null;
        }
        long[] out = new long[ar.length];
        for (int i = 0; i < ar.length; i++) {
            out[i] = ar[i];
        }
        return out;
    }

    private static native boolean nativeHasVibrator();
    private static native boolean nativeHasAmplitudeControl();
    private static native void nativeVibrate(ATLLoadedApp owner, long token, int[] effects,
            int strength, long[] timings, int[] amplitudes, int repeat, boolean oneShot,
            boolean scaled, int defaultAmplitude);
    private static native void nativeCancel(long token);
}
