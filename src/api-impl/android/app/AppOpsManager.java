/*
 * Portions Copyright (C) 2012 The Android Open Source Project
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
 * The API of core/java/android/app/AppOpsManager.java at android-17.0.0_r2.
 */

package android.app;

/** Nothing is ever denied, so a mode never changes and no listener is called. */
public class AppOpsManager {
    public static final int MODE_ALLOWED = 0;
    public static final int MODE_IGNORED = 1;
    public static final int MODE_ERRORED = 2;
    public static final int MODE_DEFAULT = 3;
    public static final int MODE_FOREGROUND = 4;
    public static final int WATCH_FOREGROUND_CHANGES = 1 << 0;
    public static final String OPSTR_COARSE_LOCATION = "android:coarse_location";
    public static final String OPSTR_FINE_LOCATION = "android:fine_location";
    public static final String OPSTR_MONITOR_LOCATION = "android:monitor_location";
    public static final String OPSTR_MONITOR_HIGH_POWER_LOCATION = "android:monitor_location_high_power";
    public static final String OPSTR_GET_USAGE_STATS = "android:get_usage_stats";
    public static final String OPSTR_ACTIVATE_VPN = "android:activate_vpn";
    public static final String OPSTR_READ_CONTACTS = "android:read_contacts";
    public static final String OPSTR_WRITE_CONTACTS = "android:write_contacts";
    public static final String OPSTR_READ_CALL_LOG = "android:read_call_log";
    public static final String OPSTR_WRITE_CALL_LOG = "android:write_call_log";
    public static final String OPSTR_READ_CALENDAR = "android:read_calendar";
    public static final String OPSTR_WRITE_CALENDAR = "android:write_calendar";
    public static final String OPSTR_CALL_PHONE = "android:call_phone";
    public static final String OPSTR_READ_SMS = "android:read_sms";
    public static final String OPSTR_RECEIVE_SMS = "android:receive_sms";
    public static final String OPSTR_RECEIVE_MMS = "android:receive_mms";
    public static final String OPSTR_RECEIVE_WAP_PUSH = "android:receive_wap_push";
    public static final String OPSTR_SEND_SMS = "android:send_sms";
    public static final String OPSTR_CAMERA = "android:camera";
    public static final String OPSTR_RECORD_AUDIO = "android:record_audio";
    public static final String OPSTR_READ_PHONE_STATE = "android:read_phone_state";
    public static final String OPSTR_ADD_VOICEMAIL = "android:add_voicemail";
    public static final String OPSTR_USE_SIP = "android:use_sip";
    public static final String OPSTR_PROCESS_OUTGOING_CALLS = "android:process_outgoing_calls";
    public static final String OPSTR_USE_FINGERPRINT = "android:use_fingerprint";
    public static final String OPSTR_BODY_SENSORS = "android:body_sensors";
    public static final String OPSTR_READ_CELL_BROADCASTS = "android:read_cell_broadcasts";
    public static final String OPSTR_MOCK_LOCATION = "android:mock_location";
    public static final String OPSTR_READ_EXTERNAL_STORAGE = "android:read_external_storage";
    public static final String OPSTR_WRITE_EXTERNAL_STORAGE = "android:write_external_storage";
    public static final String OPSTR_SYSTEM_ALERT_WINDOW = "android:system_alert_window";
    public static final String OPSTR_WRITE_SETTINGS = "android:write_settings";
    public static final String OPSTR_GET_ACCOUNTS = "android:get_accounts";
    public static final String OPSTR_READ_PHONE_NUMBERS = "android:read_phone_numbers";
    public static final String OPSTR_PICTURE_IN_PICTURE = "android:picture_in_picture";
    public static final String OPSTR_INSTANT_APP_START_FOREGROUND = "android:instant_app_start_foreground";
    public static final String OPSTR_ANSWER_PHONE_CALLS = "android:answer_phone_calls";
    public static final String OPSTR_ACCEPT_HANDOVER = "android:accept_handover";
    public static final String OPSTR_GPS = "android:gps";
    public static final String OPSTR_VIBRATE = "android:vibrate";
    public static final String OPSTR_WIFI_SCAN = "android:wifi_scan";
    public static final String OPSTR_POST_NOTIFICATION = "android:post_notification";
    public static final String OPSTR_NEIGHBORING_CELLS = "android:neighboring_cells";
    public static final String OPSTR_WRITE_SMS = "android:write_sms";
    public static final String OPSTR_RECEIVE_EMERGENCY_BROADCAST = "android:receive_emergency_broadcast";
    public static final String OPSTR_READ_ICC_SMS = "android:read_icc_sms";
    public static final String OPSTR_WRITE_ICC_SMS = "android:write_icc_sms";
    public static final String OPSTR_ACCESS_NOTIFICATIONS = "android:access_notifications";
    public static final String OPSTR_PLAY_AUDIO = "android:play_audio";
    public static final String OPSTR_READ_CLIPBOARD = "android:read_clipboard";
    public static final String OPSTR_WRITE_CLIPBOARD = "android:write_clipboard";
    public static final String OPSTR_TAKE_MEDIA_BUTTONS = "android:take_media_buttons";
    public static final String OPSTR_TAKE_AUDIO_FOCUS = "android:take_audio_focus";
    public static final String OPSTR_AUDIO_MASTER_VOLUME = "android:audio_master_volume";
    public static final String OPSTR_AUDIO_VOICE_VOLUME = "android:audio_voice_volume";
    public static final String OPSTR_AUDIO_RING_VOLUME = "android:audio_ring_volume";
    public static final String OPSTR_AUDIO_MEDIA_VOLUME = "android:audio_media_volume";
    public static final String OPSTR_AUDIO_ALARM_VOLUME = "android:audio_alarm_volume";
    public static final String OPSTR_AUDIO_NOTIFICATION_VOLUME = "android:audio_notification_volume";
    public static final String OPSTR_AUDIO_BLUETOOTH_VOLUME = "android:audio_bluetooth_volume";
    public static final String OPSTR_WAKE_LOCK = "android:wake_lock";
    public static final String OPSTR_MUTE_MICROPHONE = "android:mute_microphone";
    public static final String OPSTR_TOAST_WINDOW = "android:toast_window";
    public static final String OPSTR_PROJECT_MEDIA = "android:project_media";
    public static final String OPSTR_WRITE_WALLPAPER = "android:write_wallpaper";
    public static final String OPSTR_ASSIST_STRUCTURE = "android:assist_structure";
    public static final String OPSTR_ASSIST_SCREENSHOT = "android:assist_screenshot";
    public static final String OPSTR_TURN_SCREEN_ON = "android:turn_screen_on";
    public static final String OPSTR_RUN_IN_BACKGROUND = "android:run_in_background";
    public static final String OPSTR_AUDIO_ACCESSIBILITY_VOLUME = "android:audio_accessibility_volume";
    public static final String OPSTR_REQUEST_INSTALL_PACKAGES = "android:request_install_packages";
    public static final String OPSTR_RUN_ANY_IN_BACKGROUND = "android:run_any_in_background";
    public static final String OPSTR_CHANGE_WIFI_STATE = "android:change_wifi_state";
    public static final String OPSTR_REQUEST_DELETE_PACKAGES = "android:request_delete_packages";
    public static final String OPSTR_BIND_ACCESSIBILITY_SERVICE = "android:bind_accessibility_service";
    public static final String OPSTR_MANAGE_IPSEC_TUNNELS = "android:manage_ipsec_tunnels";
    public static final String OPSTR_START_FOREGROUND = "android:start_foreground";
    public static final String OPSTR_ACTIVITY_RECOGNITION = "android:activity_recognition";
    public static final String OPSTR_READ_MEDIA_AUDIO = "android:read_media_audio";
    public static final String OPSTR_WRITE_MEDIA_AUDIO = "android:write_media_audio";
    public static final String OPSTR_READ_MEDIA_VIDEO = "android:read_media_video";
    public static final String OPSTR_WRITE_MEDIA_VIDEO = "android:write_media_video";
    public static final String OPSTR_READ_MEDIA_IMAGES = "android:read_media_images";
    public static final String OPSTR_WRITE_MEDIA_IMAGES = "android:write_media_images";
    public static final String OPSTR_LEGACY_STORAGE = "android:legacy_storage";
    public static final String OPSTR_ACCESS_ACCESSIBILITY = "android:access_accessibility";
    public static final String OPSTR_MANAGE_EXTERNAL_STORAGE = "android:manage_external_storage";
    public static final String OPSTR_AUTO_REVOKE_PERMISSIONS_IF_UNUSED = "android:auto_revoke_permissions_if_unused";
    public static final String OPSTR_AUTO_REVOKE_MANAGED_BY_INSTALLER = "android:auto_revoke_managed_by_installer";
    public static final String OPSTR_INTERACT_ACROSS_PROFILES = "android:interact_across_profiles";
    public static final String OPSTR_ACTIVATE_PLATFORM_VPN = "android:activate_platform_vpn";
    public static final String OPSTR_LOADER_USAGE_STATS = "android:loader_usage_stats";
    public static final String OPSTR_MANAGE_ONGOING_CALLS = "android:manage_ongoing_calls";
    public static final String OPSTR_MEDIA_ROUTING_CONTROL = "android:media_routing_control";
    public static final String OPSTR_NO_ISOLATED_STORAGE = "android:no_isolated_storage";
    public static final String OPSTR_PHONE_CALL_MICROPHONE = "android:phone_call_microphone";
    public static final String OPSTR_PHONE_CALL_CAMERA = "android:phone_call_camera";
    public static final String OPSTR_RECORD_AUDIO_HOTWORD = "android:record_audio_hotword";
    public static final String OPSTR_USE_ICC_AUTH_WITH_DEVICE_IDENTIFIER = "android:use_icc_auth_with_device_identifier";
    public static final String OPSTR_ACTIVITY_RECOGNITION_SOURCE = "android:activity_recognition_source";
    public static final String OPSTR_ESTABLISH_VPN_SERVICE = "android:establish_vpn_service";
    public static final String OPSTR_ESTABLISH_VPN_MANAGER = "android:establish_vpn_manager";
    public static final String OPSTR_ACCESS_RESTRICTED_SETTINGS = "android:access_restricted_settings";
    public static final String OPSTR_RECEIVE_AMBIENT_TRIGGER_AUDIO = "android:receive_ambient_trigger_audio";
    public static final String OPSTR_READ_MEDIA_VISUAL_USER_SELECTED = "android:read_media_visual_user_selected";
    public static final String OPSTR_READ_WRITE_HEALTH_DATA = "android:read_write_health_data";
    public static final String OPSTR_RECEIVE_EXPLICIT_USER_INTERACTION_AUDIO = "android:receive_explicit_user_interaction_audio";
    public static final String OPSTR_SYSTEM_EXEMPT_FROM_HIBERNATION = "android:system_exempt_from_hibernation";
    public static final String OPSTR_SYSTEM_EXEMPT_FROM_ACTIVITY_BG_START_RESTRICTION = "android:system_exempt_from_activity_bg_start_restriction";
    public static final String OPSTR_CAPTURE_CONSENTLESS_BUGREPORT_ON_USERDEBUG_BUILD = "android:capture_consentless_bugreport_on_userdebug_build";
    public static final String OPSTR_CREATE_ACCESSIBILITY_OVERLAY = "android:create_accessibility_overlay";
    public static final String OPSTR_ENABLE_MOBILE_DATA_BY_USER = "android:enable_mobile_data_by_user";
    public static final String OPSTR_RESERVED_FOR_TESTING = "android:reserved_for_testing";
    public static final String OPSTR_RAPID_CLEAR_NOTIFICATIONS_BY_LISTENER = "android:rapid_clear_notifications_by_listener";
    public static final String OPSTR_EMERGENCY_LOCATION = "android:emergency_location";
    public static final String OPSTR_RECEIVE_SENSITIVE_NOTIFICATIONS = "android:receive_sensitive_notifications";
    public static final String OPSTR_READ_HEART_RATE = "android:read_heart_rate";
    public static final String OPSTR_READ_OXYGEN_SATURATION = "android:read_oxygen_saturation";
    public static final String OPSTR_READ_SKIN_TEMPERATURE = "android:read_skin_temperature";
    public static final String OPSTR_RANGING = "android:ranging";
    public static final String OPSTR_READ_BLOOD_PRESSURE = "android:read_blood_pressure";
    public static final String OPSTR_READ_HEART_RATE_VARIABILITY = "android:read_heart_rate_variability";
    public static final String OPSTR_READ_RESPIRATORY_RATE = "android:read_respiratory_rate";
    public static final String OPSTR_READ_VO2_MAX = "android:read_vo2_max";
    public static final String OPSTR_CONTINUE_ACROSS_DEVICES = "android:continue_across_devices";
    public static final String OPSTR_READ_SCREEN_CONTEXT = "android:read_screen_context";
    public static final String OPSTR_READ_RESTRICTED_MESSAGES = "android:read_restricted_messages";
    public static final String OPSTR_WRITE_RESTRICTED_MESSAGES = "android:write_restricted_messages";
    public static final String OPSTR_MANAGE_CONTACTS = "android:manage_contacts";

    public interface OnOpChangedListener {
        void onOpChanged(String op, String packageName);
    }

    /** Null for a permission with no op. */
    public static String permissionToOp(String permission) {
        if (permission == null) {
            return null;
        }
        switch (permission) {
            case "android.permission.READ_CONTACTS":
                return OPSTR_READ_CONTACTS;
            case "android.permission.WRITE_CONTACTS":
                return OPSTR_WRITE_CONTACTS;
            case "android.permission.GET_ACCOUNTS":
                return OPSTR_GET_ACCOUNTS;
            case "android.permission.READ_CALENDAR":
                return OPSTR_READ_CALENDAR;
            case "android.permission.WRITE_CALENDAR":
                return OPSTR_WRITE_CALENDAR;
            case "android.permission.SEND_SMS":
                return OPSTR_SEND_SMS;
            case "android.permission.RECEIVE_SMS":
                return OPSTR_RECEIVE_SMS;
            case "android.permission.READ_SMS":
                return OPSTR_READ_SMS;
            case "android.permission.RECEIVE_WAP_PUSH":
                return OPSTR_RECEIVE_WAP_PUSH;
            case "android.permission.RECEIVE_MMS":
                return OPSTR_RECEIVE_MMS;
            case "android.permission.READ_CELL_BROADCASTS":
                return OPSTR_READ_CELL_BROADCASTS;
            case "android.permission.READ_EXTERNAL_STORAGE":
                return OPSTR_READ_EXTERNAL_STORAGE;
            case "android.permission.WRITE_EXTERNAL_STORAGE":
                return OPSTR_WRITE_EXTERNAL_STORAGE;
            case "android.permission.ACCESS_MEDIA_LOCATION":
                return "android:access_media_location";
            case "android.permission.ACCESS_COARSE_LOCATION":
                return OPSTR_COARSE_LOCATION;
            case "android.permission.ACCESS_FINE_LOCATION":
                return OPSTR_FINE_LOCATION;
            case "android.permission.READ_PHONE_STATE":
                return OPSTR_READ_PHONE_STATE;
            case "android.permission.READ_PHONE_NUMBERS":
                return OPSTR_READ_PHONE_NUMBERS;
            case "android.permission.CALL_PHONE":
                return OPSTR_CALL_PHONE;
            case "android.permission.READ_CALL_LOG":
                return OPSTR_READ_CALL_LOG;
            case "android.permission.WRITE_CALL_LOG":
                return OPSTR_WRITE_CALL_LOG;
            case "com.android.voicemail.permission.ADD_VOICEMAIL":
                return OPSTR_ADD_VOICEMAIL;
            case "android.permission.USE_SIP":
                return OPSTR_USE_SIP;
            case "android.permission.PROCESS_OUTGOING_CALLS":
                return OPSTR_PROCESS_OUTGOING_CALLS;
            case "android.permission.ANSWER_PHONE_CALLS":
                return OPSTR_ANSWER_PHONE_CALLS;
            case "android.permission.ACCEPT_HANDOVER":
                return OPSTR_ACCEPT_HANDOVER;
            case "android.permission.RECORD_AUDIO":
                return OPSTR_RECORD_AUDIO;
            case "android.permission.CAMERA":
                return OPSTR_CAMERA;
            case "android.permission.BODY_SENSORS":
                return OPSTR_BODY_SENSORS;
            case "android.permission.ACTIVITY_RECOGNITION":
                return OPSTR_ACTIVITY_RECOGNITION;
            case "android.permission.READ_MEDIA_AUDIO":
                return OPSTR_READ_MEDIA_AUDIO;
            case "android.permission.READ_MEDIA_VIDEO":
                return OPSTR_READ_MEDIA_VIDEO;
            case "android.permission.READ_MEDIA_IMAGES":
                return OPSTR_READ_MEDIA_IMAGES;
            case "android.permission.READ_MEDIA_VISUAL_USER_SELECTED":
                return OPSTR_READ_MEDIA_VISUAL_USER_SELECTED;
            case "android.permission.BLUETOOTH_SCAN":
                return "android:bluetooth_scan";
            case "android.permission.BLUETOOTH_CONNECT":
                return "android:bluetooth_connect";
            case "android.permission.BLUETOOTH_ADVERTISE":
                return "android:bluetooth_advertise";
            case "android.permission.UWB_RANGING":
                return "android:uwb_ranging";
            case "android.permission.NEARBY_WIFI_DEVICES":
                return "android:nearby_wifi_devices";
            case "android.permission.POST_NOTIFICATIONS":
                return OPSTR_POST_NOTIFICATION;
            case "android.permission.READ_HEART_RATE":
                return OPSTR_READ_HEART_RATE;
            case "android.permission.READ_SKIN_TEMPERATURE":
                return OPSTR_READ_SKIN_TEMPERATURE;
            case "android.permission.READ_OXYGEN_SATURATION":
                return OPSTR_READ_OXYGEN_SATURATION;
            case "android.permission.READ_BLOOD_PRESSURE":
                return OPSTR_READ_BLOOD_PRESSURE;
            case "android.permission.READ_HEART_RATE_VARIABILITY":
                return OPSTR_READ_HEART_RATE_VARIABILITY;
            case "android.permission.READ_RESPIRATORY_RATE":
                return OPSTR_READ_RESPIRATORY_RATE;
            case "android.permission.READ_VO2_MAX":
                return OPSTR_READ_VO2_MAX;
            case "android.permission.ACCESS_NOTIFICATIONS":
                return OPSTR_ACCESS_NOTIFICATIONS;
            case "android.permission.SYSTEM_ALERT_WINDOW":
                return OPSTR_SYSTEM_ALERT_WINDOW;
            case "android.permission.WRITE_SETTINGS":
                return OPSTR_WRITE_SETTINGS;
            case "android.permission.PACKAGE_USAGE_STATS":
                return OPSTR_GET_USAGE_STATS;
            case "android.permission.REQUEST_INSTALL_PACKAGES":
                return OPSTR_REQUEST_INSTALL_PACKAGES;
            case "android.permission.FOREGROUND_SERVICE":
                return OPSTR_START_FOREGROUND;
            case "android.permission.SMS_FINANCIAL_TRANSACTIONS":
                return "android:sms_financial_transactions";
            case "android.permission.MANAGE_IPSEC_TUNNELS":
                return OPSTR_MANAGE_IPSEC_TUNNELS;
            case "android.permission.INSTANT_APP_FOREGROUND_SERVICE":
                return OPSTR_INSTANT_APP_START_FOREGROUND;
            case "android.permission.LOADER_USAGE_STATS":
                return OPSTR_LOADER_USAGE_STATS;
            case "android.permission.MANAGE_EXTERNAL_STORAGE":
                return OPSTR_MANAGE_EXTERNAL_STORAGE;
            case "android.permission.INTERACT_ACROSS_PROFILES":
                return OPSTR_INTERACT_ACROSS_PROFILES;
            case "android.permission.MANAGE_ONGOING_CALLS":
                return OPSTR_MANAGE_ONGOING_CALLS;
            case "android.permission.USE_ICC_AUTH_WITH_DEVICE_IDENTIFIER":
                return OPSTR_USE_ICC_AUTH_WITH_DEVICE_IDENTIFIER;
            case "android.permission.SCHEDULE_EXACT_ALARM":
                return "android:schedule_exact_alarm";
            case "android.permission.MANAGE_MEDIA":
                return "android:manage_media";
            case "android.permission.TURN_SCREEN_ON":
                return OPSTR_TURN_SCREEN_ON;
            case "android.permission.FOREGROUND_SERVICE_SPECIAL_USE":
                return "android:foreground_service_special_use";
            case "android.permission.CAPTURE_CONSENTLESS_BUGREPORT_ON_USERDEBUG_BUILD":
                return OPSTR_CAPTURE_CONSENTLESS_BUGREPORT_ON_USERDEBUG_BUILD;
            case "android.permission.USE_FULL_SCREEN_INTENT":
                return "android:use_full_screen_intent";
            case "android.permission.RECEIVE_SANDBOX_TRIGGER_AUDIO":
                return "android:receive_sandbox_trigger_audio";
            case "android.permission.MEDIA_ROUTING_CONTROL":
                return OPSTR_MEDIA_ROUTING_CONTROL;
            case "android.permission.READ_SYSTEM_GRAMMATICAL_GENDER":
                return "android:read_system_grammatical_gender";
            case "android.permission.POST_PROMOTED_NOTIFICATIONS":
                return "android:post_promoted_notifications";
            case "android.permission.SYSTEM_APPLICATION_OVERLAY":
                return "android:system_application_overlay";
            default:
                return null;
        }
    }

    public int checkOp(String op, int uid, String packageName) {
        return MODE_ALLOWED;
    }

    public int checkOpNoThrow(String op, int uid, String packageName) {
        return MODE_ALLOWED;
    }

    public int unsafeCheckOp(String op, int uid, String packageName) {
        return MODE_ALLOWED;
    }

    public int unsafeCheckOpNoThrow(String op, int uid, String packageName) {
        return MODE_ALLOWED;
    }

    public int unsafeCheckOpRaw(String op, int uid, String packageName) {
        return MODE_ALLOWED;
    }

    public int unsafeCheckOpRawNoThrow(String op, int uid, String packageName) {
        return MODE_ALLOWED;
    }

    public int noteOp(String op, int uid, String packageName) {
        return MODE_ALLOWED;
    }

    public int noteOp(String op, int uid, String packageName, String attributionTag, String message) {
        return MODE_ALLOWED;
    }

    public int noteOpNoThrow(String op, int uid, String packageName) {
        return MODE_ALLOWED;
    }

    public int noteOpNoThrow(String op, int uid, String packageName, String attributionTag, String message) {
        return MODE_ALLOWED;
    }

    public int noteProxyOp(String op, String proxiedPackageName) {
        return MODE_ALLOWED;
    }

    public int noteProxyOpNoThrow(String op, String proxiedPackageName) {
        return MODE_ALLOWED;
    }

    public int noteProxyOpNoThrow(String op, String proxiedPackageName, int proxiedUid) {
        return MODE_ALLOWED;
    }

    public int noteProxyOp(String op, String proxiedPackageName, int proxiedUid, String proxiedAttributionTag, String message) {
        return MODE_ALLOWED;
    }

    public int noteProxyOpNoThrow(String op, String proxiedPackageName, int proxiedUid, String proxiedAttributionTag, String message) {
        return MODE_ALLOWED;
    }

    public int startOp(String op, int uid, String packageName) {
        return MODE_ALLOWED;
    }

    public int startOp(String op, int uid, String packageName, String attributionTag, String message) {
        return MODE_ALLOWED;
    }

    public int startOpNoThrow(String op, int uid, String packageName) {
        return MODE_ALLOWED;
    }

    public int startOpNoThrow(String op, int uid, String packageName, String attributionTag, String message) {
        return MODE_ALLOWED;
    }

    public void finishOp(String op, int uid, String packageName) {
    }

    public void finishOp(String op, int uid, String packageName, String attributionTag) {
    }

    public boolean isOpActive(String op, int uid, String packageName) {
        return false;
    }

    public void startWatchingMode(String op, String packageName, OnOpChangedListener callback) {
    }

    public void startWatchingMode(String op, String packageName, int flags, OnOpChangedListener callback) {
    }

    public void stopWatchingMode(OnOpChangedListener callback) {
    }
}
