/*
 * Portions Copyright (C) 2007 The Android Open Source Project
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
 * The constants and the API of core/java/android/app/Notification.java at android-17.0.0_r2.
 */

package android.app;

import android.content.Context;
import android.content.LocusId;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.session.MediaSession;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * What an app posts. The desktop shows the title, the text, the icon, the actions and whether it is
 * ongoing (NotificationManager); the rest is only kept, and no template or RemoteViews is drawn.
 */
public class Notification implements Parcelable {
    public static final int FOREGROUND_SERVICE_DEFAULT = 0;
    public static final int FOREGROUND_SERVICE_IMMEDIATE = 1;
    public static final int FOREGROUND_SERVICE_DEFERRED = 2;
    public static final String INTENT_CATEGORY_NOTIFICATION_PREFERENCES =
            "android.intent.category.NOTIFICATION_PREFERENCES";
    public static final String ACTION_BRIDGED_NOTIFICATION_PREFERENCES =
            "android.app.action.BRIDGED_NOTIFICATION_PREFERENCES";
    public static final String EXTRA_CHANNEL_ID = "android.intent.extra.CHANNEL_ID";
    public static final String EXTRA_CHANNEL_GROUP_ID = "android.intent.extra.CHANNEL_GROUP_ID";
    public static final String EXTRA_NOTIFICATION_TAG = "android.intent.extra.NOTIFICATION_TAG";
    public static final String EXTRA_NOTIFICATION_ID = "android.intent.extra.NOTIFICATION_ID";
    public static final int DEFAULT_ALL = ~0;
    public static final int DEFAULT_SOUND = 1;
    public static final int DEFAULT_VIBRATE = 2;
    public static final int DEFAULT_LIGHTS = 4;
    public static final String EXTRA_REMOTE_INPUT_DRAFT = "android.remoteInputDraft";
    public static final String EXTRA_PREFER_SMALL_ICON = "android.app.preferSmallIcon";
    public static final int STREAM_DEFAULT = -1;
    public static final int FLAG_SHOW_LIGHTS = 0x00000001;
    public static final int FLAG_ONGOING_EVENT = 0x00000002;
    public static final int FLAG_INSISTENT = 0x00000004;
    public static final int FLAG_ONLY_ALERT_ONCE = 0x00000008;
    public static final int FLAG_AUTO_CANCEL = 0x00000010;
    public static final int FLAG_NO_CLEAR = 0x00000020;
    public static final int FLAG_FOREGROUND_SERVICE = 0x00000040;
    public static final int FLAG_HIGH_PRIORITY = 0x00000080;
    public static final int FLAG_LOCAL_ONLY = 0x00000100;
    public static final int FLAG_GROUP_SUMMARY = 0x00000200;
    public static final int FLAG_AUTOGROUP_SUMMARY = 0x00000400;
    public static final int FLAG_BUBBLE = 0x00001000;
    public static final int FLAG_USER_INITIATED_JOB = 0x00008000;
    public static final int FLAG_PROMOTED_ONGOING = 0x00040000;
    public static final int PRIORITY_DEFAULT = 0;
    public static final int PRIORITY_LOW = -1;
    public static final int PRIORITY_MIN = -2;
    public static final int PRIORITY_HIGH = 1;
    public static final int PRIORITY_MAX = 2;
    public static final int SEMANTIC_STYLE_UNSPECIFIED = 0;
    public static final int SEMANTIC_STYLE_INFO = 1;
    public static final int SEMANTIC_STYLE_SAFE = 2;
    public static final int SEMANTIC_STYLE_CAUTION = 3;
    public static final int SEMANTIC_STYLE_DANGER = 4;
    public static final int COLOR_DEFAULT = 0;
    public static final int VISIBILITY_PUBLIC = 1;
    public static final int VISIBILITY_PRIVATE = 0;
    public static final int VISIBILITY_SECRET = -1;
    public static final String CATEGORY_CALL = "call";
    public static final String CATEGORY_NAVIGATION = "navigation";
    public static final String CATEGORY_MESSAGE = "msg";
    public static final String CATEGORY_EMAIL = "email";
    public static final String CATEGORY_EVENT = "event";
    public static final String CATEGORY_PROMO = "promo";
    public static final String CATEGORY_ALARM = "alarm";
    public static final String CATEGORY_PROGRESS = "progress";
    public static final String CATEGORY_SOCIAL = "social";
    public static final String CATEGORY_ERROR = "err";
    public static final String CATEGORY_TRANSPORT = "transport";
    public static final String CATEGORY_SYSTEM = "sys";
    public static final String CATEGORY_SERVICE = "service";
    public static final String CATEGORY_RECOMMENDATION = "recommendation";
    public static final String CATEGORY_STATUS = "status";
    public static final String CATEGORY_REMINDER = "reminder";
    public static final String CATEGORY_CAR_EMERGENCY = "car_emergency";
    public static final String CATEGORY_CAR_WARNING = "car_warning";
    public static final String CATEGORY_CAR_INFORMATION = "car_information";
    public static final String CATEGORY_WORKOUT = "workout";
    public static final String CATEGORY_LOCATION_SHARING = "location_sharing";
    public static final String CATEGORY_STOPWATCH = "stopwatch";
    public static final String CATEGORY_MISSED_CALL = "missed_call";
    public static final String CATEGORY_VOICEMAIL = "voicemail";
    public static final String EXTRA_TITLE = "android.title";
    public static final String EXTRA_TITLE_BIG = EXTRA_TITLE + ".big";
    public static final String EXTRA_TEXT = "android.text";
    public static final String EXTRA_SUB_TEXT = "android.subText";
    public static final String EXTRA_REMOTE_INPUT_HISTORY = "android.remoteInputHistory";
    public static final String EXTRA_INFO_TEXT = "android.infoText";
    public static final String EXTRA_SUMMARY_TEXT = "android.summaryText";
    public static final String EXTRA_BIG_TEXT = "android.bigText";
    public static final String EXTRA_SMALL_ICON = "android.icon";
    public static final String EXTRA_LARGE_ICON = "android.largeIcon";
    public static final String EXTRA_LARGE_ICON_BIG = EXTRA_LARGE_ICON + ".big";
    public static final String EXTRA_PROGRESS = "android.progress";
    public static final String EXTRA_PROGRESS_MAX = "android.progressMax";
    public static final String EXTRA_PROGRESS_INDETERMINATE = "android.progressIndeterminate";
    public static final String EXTRA_SHOW_CHRONOMETER = "android.showChronometer";
    public static final String EXTRA_CHRONOMETER_COUNT_DOWN = "android.chronometerCountDown";
    public static final String EXTRA_SHOW_WHEN = "android.showWhen";
    public static final String EXTRA_PICTURE = "android.picture";
    public static final String EXTRA_PICTURE_ICON = "android.pictureIcon";
    public static final String EXTRA_PICTURE_CONTENT_DESCRIPTION =
            "android.pictureContentDescription";
    public static final String EXTRA_SHOW_BIG_PICTURE_WHEN_COLLAPSED =
            "android.showBigPictureWhenCollapsed";
    public static final String EXTRA_TEXT_LINES = "android.textLines";
    public static final String EXTRA_TEMPLATE = "android.template";
    public static final String EXTRA_PEOPLE = "android.people";
    public static final String EXTRA_PEOPLE_LIST = "android.people.list";
    public static final String EXTRA_ALLOW_DURING_SETUP = "android.allowDuringSetup";
    public static final String EXTRA_BACKGROUND_IMAGE_URI = "android.backgroundImageUri";
    public static final String EXTRA_MEDIA_SESSION = "android.mediaSession";
    public static final String EXTRA_MEDIA_REMOTE_DEVICE = "android.mediaRemoteDevice";
    public static final String EXTRA_MEDIA_REMOTE_ICON = "android.mediaRemoteIcon";
    public static final String EXTRA_MEDIA_REMOTE_INTENT = "android.mediaRemoteIntent";
    public static final String EXTRA_COMPACT_ACTIONS = "android.compactActions";
    public static final String EXTRA_SELF_DISPLAY_NAME = "android.selfDisplayName";
    public static final String EXTRA_MESSAGING_PERSON = "android.messagingUser";
    public static final String EXTRA_CONVERSATION_TITLE = "android.conversationTitle";
    public static final String EXTRA_MESSAGES = "android.messages";
    public static final String EXTRA_HISTORIC_MESSAGES = "android.messages.historic";
    public static final String EXTRA_IS_GROUP_CONVERSATION = "android.isGroupConversation";
    public static final String EXTRA_CALL_TYPE = "android.callType";
    public static final String EXTRA_CALL_IS_VIDEO = "android.callIsVideo";
    public static final String EXTRA_CALL_PERSON = "android.callPerson";
    public static final String EXTRA_VERIFICATION_ICON = "android.verificationIcon";
    public static final String EXTRA_VERIFICATION_TEXT = "android.verificationText";
    public static final String EXTRA_ANSWER_INTENT = "android.answerIntent";
    public static final String EXTRA_DECLINE_INTENT = "android.declineIntent";
    public static final String EXTRA_HANG_UP_INTENT = "android.hangUpIntent";
    public static final String EXTRA_ANSWER_COLOR = "android.answerColor";
    public static final String EXTRA_DECLINE_COLOR = "android.declineColor";
    public static final String EXTRA_COLORIZED = "android.colorized";
    public static final String EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing";
    public static final String EXTRA_AUDIO_CONTENTS_URI = "android.audioContents";
    public static final String EXTRA_SUBSTITUTE_APP_NAME = "android.substName";
    public static final String EXTRA_HIDE_STATUS_BAR_NOTIFICATION =
            "android.hideStatusBarNotification";
    public static final int GROUP_ALERT_ALL = 0;
    public static final int GROUP_ALERT_SUMMARY = 1;
    public static final int GROUP_ALERT_CHILDREN = 2;
    public static final int BADGE_ICON_NONE = 0;
    public static final int BADGE_ICON_SMALL = 1;
    public static final int BADGE_ICON_LARGE = 2;

    public static final AudioAttributes AUDIO_ATTRIBUTES_DEFAULT = new AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .build();

    private static final int MAX_CHARSEQUENCE_LENGTH = 1024;

    /** Never null. */
    List<Action> actions = new ArrayList<>();
    String title;
    String text;
    /** The small icon's file inside the app's APK, or null. */
    String iconPath;
    PendingIntent intent;
    boolean ongoing;
    Style style;

    public AudioAttributes audioAttributes = AUDIO_ATTRIBUTES_DEFAULT;
    public int audioStreamType = STREAM_DEFAULT;
    public RemoteViews bigContentView;
    public String category;
    public int color = COLOR_DEFAULT;
    public RemoteViews contentView;
    public int defaults;
    public PendingIntent deleteIntent;
    public Bundle extras = new Bundle();
    public int flags;
    public PendingIntent fullScreenIntent;
    public RemoteViews headsUpContentView;
    public int icon;
    public int iconLevel;
    public Bitmap largeIcon;
    public int ledARGB;
    public int ledOffMS;
    public int ledOnMS;
    public int number;
    public int priority;
    public Notification publicVersion;
    public Uri sound;
    public CharSequence tickerText;
    public RemoteViews tickerView;
    public long[] vibrate;
    public int visibility;
    public long when;

    private String mChannelId;
    private String mGroupKey;
    private String mSortKey;
    private String mShortcutId;
    private LocusId mLocusId;
    private CharSequence mSettingsText;
    private Icon mSmallIcon;
    private Icon mLargeIcon;
    private int mBadgeIcon = BADGE_ICON_NONE;
    private int mGroupAlertBehavior = GROUP_ALERT_ALL;
    private long mTimeout;
    private BubbleMetadata mBubbleMetadata;
    private boolean mAllowSystemGeneratedContextualActions = true;

    public Notification() {
        when = System.currentTimeMillis();
    }

    @Deprecated
    public Notification(int icon, CharSequence tickerText, long when) {
        this.icon = icon;
        this.tickerText = tickerText;
        this.when = when;
    }

    /** Gone from Android 6's API; apps for older levels still call it. */
    @Deprecated
    public void setLatestEventInfo(Context context, CharSequence contentTitle,
            CharSequence contentText, PendingIntent contentIntent) {
        new Builder(context, this).setContentTitle(contentTitle).setContentText(contentText)
                .setContentIntent(contentIntent).setSmallIcon(icon, iconLevel).build();
    }

    static CharSequence safeCharSequence(CharSequence cs) {
        if (cs != null && cs.length() > MAX_CHARSEQUENCE_LENGTH) {
            return cs.subSequence(0, MAX_CHARSEQUENCE_LENGTH);
        }
        return cs;
    }

    private static String toString(CharSequence cs) {
        return cs != null ? cs.toString() : null;
    }

    public String getChannelId() {
        return mChannelId;
    }

    public String getGroup() {
        return mGroupKey;
    }

    public String getSortKey() {
        return mSortKey;
    }

    public String getShortcutId() {
        return mShortcutId;
    }

    public LocusId getLocusId() {
        return mLocusId;
    }

    public CharSequence getSettingsText() {
        return mSettingsText;
    }

    public Icon getSmallIcon() {
        return mSmallIcon;
    }

    public Icon getLargeIcon() {
        return mLargeIcon;
    }

    public int getBadgeIconType() {
        return mBadgeIcon;
    }

    public int getGroupAlertBehavior() {
        return mGroupAlertBehavior;
    }

    public long getTimeoutAfter() {
        return mTimeout;
    }

    public BubbleMetadata getBubbleMetadata() {
        return mBubbleMetadata;
    }

    public boolean getAllowSystemGeneratedContextualActions() {
        return mAllowSystemGeneratedContextualActions;
    }

    @Override
    public String toString() {
        return "Notification(channel=" + mChannelId + " title=" + title + " text=" + text
                + " icon=" + iconPath + " flags=0x" + Integer.toHexString(flags)
                + " style=" + style + " actions=" + actions + ")";
    }

    public interface Extender {
        Builder extend(Builder builder);
    }

    public static class Action {
        public static final int SEMANTIC_ACTION_NONE = 0;
        public static final int SEMANTIC_ACTION_REPLY = 1;
        public static final int SEMANTIC_ACTION_MARK_AS_READ = 2;
        public static final int SEMANTIC_ACTION_MARK_AS_UNREAD = 3;
        public static final int SEMANTIC_ACTION_DELETE = 4;
        public static final int SEMANTIC_ACTION_ARCHIVE = 5;
        public static final int SEMANTIC_ACTION_MUTE = 6;
        public static final int SEMANTIC_ACTION_UNMUTE = 7;
        public static final int SEMANTIC_ACTION_THUMBS_UP = 8;
        public static final int SEMANTIC_ACTION_THUMBS_DOWN = 9;
        public static final int SEMANTIC_ACTION_CALL = 10;

        PendingIntent intent;
        String title;
        public int icon;
        private Icon mIcon;
        private Bundle mExtras = new Bundle();
        private RemoteInput[] mRemoteInputs;
        private boolean mAllowGeneratedReplies = true;
        private int mSemanticAction = SEMANTIC_ACTION_NONE;
        private boolean mIsContextual;

        Action() {}

        @Deprecated
        public Action(int icon, CharSequence title, PendingIntent intent) {
            this.icon = icon;
            this.title = Notification.toString(safeCharSequence(title));
            this.intent = intent;
        }

        public Icon getIcon() {
            return mIcon;
        }

        public Bundle getExtras() {
            return mExtras;
        }

        public RemoteInput[] getRemoteInputs() {
            return mRemoteInputs;
        }

        public boolean getAllowGeneratedReplies() {
            return mAllowGeneratedReplies;
        }

        public int getSemanticAction() {
            return mSemanticAction;
        }

        public boolean isContextual() {
            return mIsContextual;
        }

        @Override
        public String toString() {
            return "Action(title=" + title + " intent=" + intent + ")";
        }

        public interface Extender {
            Builder extend(Builder builder);
        }

        public static final class Builder {
            private final int mResId;
            private final Icon mIcon;
            private final CharSequence mTitle;
            private final PendingIntent mIntent;
            private final Bundle mExtras = new Bundle();
            private final ArrayList<RemoteInput> mRemoteInputs = new ArrayList<>();
            private boolean mAllowGeneratedReplies = true;
            private int mSemanticAction = SEMANTIC_ACTION_NONE;
            private boolean mIsContextual;

            @Deprecated
            public Builder(int icon, CharSequence title, PendingIntent intent) {
                this(icon, null, title, intent);
            }

            public Builder(Icon icon, CharSequence title, PendingIntent intent) {
                this(icon != null && icon.getType() == Icon.TYPE_RESOURCE ? icon.getResId() : 0,
                        icon, title, intent);
            }

            public Builder(Action action) {
                this(action.icon, action.mIcon, action.title, action.intent);
                mExtras.putAll(action.mExtras);
                if (action.mRemoteInputs != null) {
                    mRemoteInputs.addAll(Arrays.asList(action.mRemoteInputs));
                }
                mAllowGeneratedReplies = action.mAllowGeneratedReplies;
                mSemanticAction = action.mSemanticAction;
                mIsContextual = action.mIsContextual;
            }

            private Builder(int resId, Icon icon, CharSequence title, PendingIntent intent) {
                mResId = resId;
                mIcon = icon;
                mTitle = title;
                mIntent = intent;
            }

            public Builder addExtras(Bundle extras) {
                if (extras != null) {
                    mExtras.putAll(extras);
                }
                return this;
            }

            public Bundle getExtras() {
                return mExtras;
            }

            public Builder addRemoteInput(RemoteInput remoteInput) {
                mRemoteInputs.add(remoteInput);
                return this;
            }

            public Builder setAllowGeneratedReplies(boolean allowGeneratedReplies) {
                mAllowGeneratedReplies = allowGeneratedReplies;
                return this;
            }

            public Builder setSemanticAction(int semanticAction) {
                mSemanticAction = semanticAction;
                return this;
            }

            public Builder setContextual(boolean isContextual) {
                mIsContextual = isContextual;
                return this;
            }

            public Builder setAuthenticationRequired(boolean authenticationRequired) {
                return this;
            }

            public Builder extend(Extender extender) {
                extender.extend(this);
                return this;
            }

            public Action build() {
                Action action = new Action(mResId, mTitle, mIntent);
                action.mIcon = mIcon;
                action.mExtras = new Bundle(mExtras);
                if (!mRemoteInputs.isEmpty()) {
                    action.mRemoteInputs = mRemoteInputs.toArray(new RemoteInput[0]);
                }
                action.mAllowGeneratedReplies = mAllowGeneratedReplies;
                action.mSemanticAction = mSemanticAction;
                action.mIsContextual = mIsContextual;
                return action;
            }
        }
    }

    public static final class BubbleMetadata {
        private final PendingIntent mIntent;
        private final Icon mIcon;
        private final PendingIntent mDeleteIntent;
        private final int mDesiredHeight;
        private final int mDesiredHeightResId;
        private final boolean mAutoExpand;
        private final boolean mSuppressNotification;

        private BubbleMetadata(Builder builder) {
            mIntent = builder.mIntent;
            mIcon = builder.mIcon;
            mDeleteIntent = builder.mDeleteIntent;
            mDesiredHeight = builder.mDesiredHeight;
            mDesiredHeightResId = builder.mDesiredHeightResId;
            mAutoExpand = builder.mAutoExpand;
            mSuppressNotification = builder.mSuppressNotification;
        }

        public PendingIntent getIntent() {
            return mIntent;
        }

        public Icon getIcon() {
            return mIcon;
        }

        public PendingIntent getDeleteIntent() {
            return mDeleteIntent;
        }

        public int getDesiredHeight() {
            return mDesiredHeight;
        }

        public int getDesiredHeightResId() {
            return mDesiredHeightResId;
        }

        public boolean getAutoExpandBubble() {
            return mAutoExpand;
        }

        public boolean isNotificationSuppressed() {
            return mSuppressNotification;
        }

        public static final class Builder {
            private PendingIntent mIntent;
            private Icon mIcon;
            private PendingIntent mDeleteIntent;
            private int mDesiredHeight;
            private int mDesiredHeightResId;
            private boolean mAutoExpand;
            private boolean mSuppressNotification;

            public Builder() {}

            public Builder(PendingIntent intent, Icon icon) {
                mIntent = Objects.requireNonNull(intent, "Bubble requires non-null pending intent");
                mIcon = Objects.requireNonNull(icon, "Bubbles require non-null icon");
            }

            public Builder setIntent(PendingIntent intent) {
                mIntent = Objects.requireNonNull(intent, "Bubble requires non-null pending intent");
                return this;
            }

            public Builder setIcon(Icon icon) {
                mIcon = Objects.requireNonNull(icon, "Bubbles require non-null icon");
                return this;
            }

            public Builder setDesiredHeight(int height) {
                mDesiredHeight = Math.max(height, 0);
                mDesiredHeightResId = 0;
                return this;
            }

            public Builder setDesiredHeightResId(int heightResId) {
                mDesiredHeightResId = heightResId;
                mDesiredHeight = 0;
                return this;
            }

            public Builder setAutoExpandBubble(boolean shouldExpand) {
                mAutoExpand = shouldExpand;
                return this;
            }

            public Builder setSuppressNotification(boolean shouldSuppressNotif) {
                mSuppressNotification = shouldSuppressNotif;
                return this;
            }

            public Builder setDeleteIntent(PendingIntent deleteIntent) {
                mDeleteIntent = deleteIntent;
                return this;
            }

            public BubbleMetadata build() {
                if (mIntent == null) {
                    throw new IllegalStateException("Must supply pending intent to bubble");
                }
                if (mIcon == null) {
                    throw new IllegalStateException("Must supply an icon for the bubble");
                }
                return new BubbleMetadata(this);
            }
        }
    }

    /** The notification it builds is one object, updated at each build() as in AOSP. */
    public static class Builder {
        private final Context mContext;
        private final Notification mN;
        private final ArrayList<Person> mPersonList = new ArrayList<>();
        private Bundle mUserExtras = new Bundle();
        private Style mStyle;

        public Builder(Context context, String channelId) {
            this(context, new Notification());
            mN.extras.putBoolean(EXTRA_SHOW_WHEN, true);
            mN.mChannelId = channelId;
        }

        @Deprecated
        public Builder(Context context) {
            this(context, (String) null);
        }

        private Builder(Context context, Notification n) {
            mContext = context;
            mN = n;
            mStyle = n.style;
        }

        public static Builder recoverBuilder(Context context, Notification n) {
            return new Builder(context, n);
        }

        public Builder setChannelId(String channelId) {
            mN.mChannelId = channelId;
            return this;
        }

        public Builder setShortcutId(String shortcutId) {
            mN.mShortcutId = shortcutId;
            return this;
        }

        public Builder setLocusId(LocusId locusId) {
            mN.mLocusId = locusId;
            return this;
        }

        public Builder setBadgeIconType(int icon) {
            mN.mBadgeIcon = icon;
            return this;
        }

        public Builder setGroupAlertBehavior(int groupAlertBehavior) {
            mN.mGroupAlertBehavior = groupAlertBehavior;
            return this;
        }

        public Builder setBubbleMetadata(BubbleMetadata data) {
            mN.mBubbleMetadata = data;
            return this;
        }

        public Builder setTimeoutAfter(long durationMs) {
            mN.mTimeout = durationMs;
            return this;
        }

        public Builder setWhen(long when) {
            mN.when = when;
            return this;
        }

        public Builder setShowWhen(boolean show) {
            mN.extras.putBoolean(EXTRA_SHOW_WHEN, show);
            return this;
        }

        public Builder setUsesChronometer(boolean b) {
            mN.extras.putBoolean(EXTRA_SHOW_CHRONOMETER, b);
            return this;
        }

        public Builder setChronometerCountDown(boolean countDown) {
            mN.extras.putBoolean(EXTRA_CHRONOMETER_COUNT_DOWN, countDown);
            return this;
        }

        public Builder setSmallIcon(int icon) {
            mN.icon = icon;
            mN.mSmallIcon = icon != 0 ? Icon.createWithResource(mContext, icon) : null;
            mN.iconPath = path(mContext.getResources(), icon);
            return this;
        }

        public Builder setSmallIcon(int icon, int level) {
            mN.iconLevel = level;
            return setSmallIcon(icon);
        }

        public Builder setSmallIcon(Icon icon) {
            mN.mSmallIcon = icon;
            boolean resource = icon != null && icon.getType() == Icon.TYPE_RESOURCE;
            mN.icon = resource ? icon.getResId() : 0;
            // NotificationManager looks in the app's own APK only.
            String pkg = resource ? icon.getResPackage() : null;
            mN.iconPath = pkg == null || pkg.isEmpty() || pkg.equals(mContext.getPackageName())
                    ? path(mContext.getResources(), mN.icon) : null;
            return this;
        }

        private static String path(Resources resources, int id) {
            try {
                return id != 0 ? resources.getString(id) : null;
            } catch (Resources.NotFoundException e) {
                return null;
            }
        }

        public Builder setContentTitle(CharSequence title) {
            mN.title = Notification.toString(safeCharSequence(title));
            mN.extras.putCharSequence(EXTRA_TITLE, safeCharSequence(title));
            return this;
        }

        public Builder setContentText(CharSequence text) {
            mN.text = Notification.toString(safeCharSequence(text));
            mN.extras.putCharSequence(EXTRA_TEXT, safeCharSequence(text));
            return this;
        }

        public Builder setSubText(CharSequence text) {
            mN.extras.putCharSequence(EXTRA_SUB_TEXT, safeCharSequence(text));
            return this;
        }

        public Builder setSettingsText(CharSequence text) {
            mN.mSettingsText = safeCharSequence(text);
            return this;
        }

        public Builder setRemoteInputHistory(CharSequence[] text) {
            mN.extras.putCharSequenceArray(EXTRA_REMOTE_INPUT_HISTORY, text);
            return this;
        }

        public Builder setNumber(int number) {
            mN.number = number;
            return this;
        }

        @Deprecated
        public Builder setContentInfo(CharSequence info) {
            mN.extras.putCharSequence(EXTRA_INFO_TEXT, safeCharSequence(info));
            return this;
        }

        public Builder setProgress(int max, int progress, boolean indeterminate) {
            mN.extras.putInt(EXTRA_PROGRESS, progress);
            mN.extras.putInt(EXTRA_PROGRESS_MAX, max);
            mN.extras.putBoolean(EXTRA_PROGRESS_INDETERMINATE, indeterminate);
            return this;
        }

        @Deprecated
        public Builder setContent(RemoteViews views) {
            return setCustomContentView(views);
        }

        public Builder setCustomContentView(RemoteViews contentView) {
            mN.contentView = contentView;
            return this;
        }

        public Builder setCustomBigContentView(RemoteViews contentView) {
            mN.bigContentView = contentView;
            return this;
        }

        public Builder setCustomHeadsUpContentView(RemoteViews contentView) {
            mN.headsUpContentView = contentView;
            return this;
        }

        public Builder setContentIntent(PendingIntent intent) {
            mN.intent = intent;
            return this;
        }

        public Builder setDeleteIntent(PendingIntent intent) {
            mN.deleteIntent = intent;
            return this;
        }

        public Builder setFullScreenIntent(PendingIntent intent, boolean highPriority) {
            mN.fullScreenIntent = intent;
            setFlag(FLAG_HIGH_PRIORITY, highPriority);
            return this;
        }

        public Builder setTicker(CharSequence tickerText) {
            mN.tickerText = safeCharSequence(tickerText);
            return this;
        }

        @Deprecated
        public Builder setTicker(CharSequence tickerText, RemoteViews views) {
            return setTicker(tickerText);
        }

        public Builder setLargeIcon(Bitmap b) {
            return setLargeIcon(b != null ? Icon.createWithBitmap(b) : null);
        }

        public Builder setLargeIcon(Icon icon) {
            mN.mLargeIcon = icon;
            mN.largeIcon = icon != null && icon.getType() == Icon.TYPE_BITMAP
                    ? icon.getBitmap() : null;
            return this;
        }

        @Deprecated
        public Builder setSound(Uri sound) {
            return setSound(sound, AUDIO_ATTRIBUTES_DEFAULT);
        }

        @Deprecated
        public Builder setSound(Uri sound, int streamType) {
            mN.sound = sound;
            mN.audioStreamType = streamType;
            return this;
        }

        @Deprecated
        public Builder setSound(Uri sound, AudioAttributes audioAttributes) {
            mN.sound = sound;
            mN.audioAttributes = audioAttributes;
            return this;
        }

        @Deprecated
        public Builder setVibrate(long[] pattern) {
            mN.vibrate = pattern;
            return this;
        }

        @Deprecated
        public Builder setLights(int argb, int onMs, int offMs) {
            mN.ledARGB = argb;
            mN.ledOnMS = onMs;
            mN.ledOffMS = offMs;
            setFlag(FLAG_SHOW_LIGHTS, onMs != 0 || offMs != 0);
            return this;
        }

        public Builder setOngoing(boolean ongoing) {
            mN.ongoing = ongoing;
            setFlag(FLAG_ONGOING_EVENT, ongoing);
            return this;
        }

        public Builder setColorized(boolean colorize) {
            mN.extras.putBoolean(EXTRA_COLORIZED, colorize);
            return this;
        }

        public Builder setOnlyAlertOnce(boolean onlyAlertOnce) {
            setFlag(FLAG_ONLY_ALERT_ONCE, onlyAlertOnce);
            return this;
        }

        public Builder setAutoCancel(boolean autoCancel) {
            setFlag(FLAG_AUTO_CANCEL, autoCancel);
            return this;
        }

        public Builder setLocalOnly(boolean localOnly) {
            setFlag(FLAG_LOCAL_ONLY, localOnly);
            return this;
        }

        @Deprecated
        public Builder setDefaults(int defaults) {
            mN.defaults = defaults;
            return this;
        }

        @Deprecated
        public Builder setPriority(int pri) {
            mN.priority = pri;
            return this;
        }

        public Builder setCategory(String category) {
            mN.category = category;
            return this;
        }

        @Deprecated
        public Builder addPerson(String uri) {
            return addPerson(new Person.Builder().setUri(uri).build());
        }

        public Builder addPerson(Person person) {
            mPersonList.add(person);
            return this;
        }

        public Builder setGroup(String groupKey) {
            mN.mGroupKey = groupKey;
            return this;
        }

        public Builder setGroupSummary(boolean isGroupSummary) {
            setFlag(FLAG_GROUP_SUMMARY, isGroupSummary);
            return this;
        }

        public Builder setSortKey(String sortKey) {
            mN.mSortKey = sortKey;
            return this;
        }

        public Builder addExtras(Bundle extras) {
            if (extras != null) {
                mUserExtras.putAll(extras);
            }
            return this;
        }

        public Builder setExtras(Bundle extras) {
            if (extras != null) {
                mUserExtras = extras;
            }
            return this;
        }

        public Bundle getExtras() {
            return mUserExtras;
        }

        @Deprecated
        public Builder addAction(int icon, CharSequence title, PendingIntent intent) {
            return addAction(new Action(icon, title, intent));
        }

        public Builder addAction(Action action) {
            if (action != null) {
                mN.actions.add(action);
            }
            return this;
        }

        public Builder setActions(Action... actions) {
            mN.actions.clear();
            for (Action action : actions) {
                addAction(action);
            }
            return this;
        }

        public Builder setStyle(Style style) {
            if (mStyle != style) {
                mStyle = style;
                if (style != null) {
                    style.setBuilder(this);
                    mN.extras.putString(EXTRA_TEMPLATE, style.getClass().getName());
                } else {
                    mN.extras.remove(EXTRA_TEMPLATE);
                }
            }
            return this;
        }

        public Style getStyle() {
            return mStyle;
        }

        public Builder setVisibility(int visibility) {
            mN.visibility = visibility;
            return this;
        }

        public Builder setPublicVersion(Notification n) {
            mN.publicVersion = n;
            return this;
        }

        public Builder setFlag(int mask, boolean value) {
            if (value) {
                mN.flags |= mask;
            } else {
                mN.flags &= ~mask;
            }
            return this;
        }

        public Builder setColor(int argb) {
            mN.color = argb;
            return this;
        }

        public Builder setAllowSystemGeneratedContextualActions(boolean allowed) {
            mN.mAllowSystemGeneratedContextualActions = allowed;
            return this;
        }

        public Builder setForegroundServiceBehavior(int behavior) {
            return this;
        }

        public Builder extend(Extender extender) {
            extender.extend(this);
            return this;
        }

        /** Null: nothing draws a template, so an app has to make its views itself. */
        public RemoteViews createContentView() {
            return mN.contentView;
        }

        public RemoteViews createBigContentView() {
            return mN.bigContentView;
        }

        public RemoteViews createHeadsUpContentView() {
            return mN.headsUpContentView;
        }

        @Deprecated
        public Notification getNotification() {
            return build();
        }

        public Notification build() {
            mN.extras.putAll(mUserExtras);
            mN.style = mStyle;
            if (mStyle != null) {
                mStyle.addExtras(mN.extras);
            }
            if (!mPersonList.isEmpty()) {
                mN.extras.putParcelableArrayList(EXTRA_PEOPLE_LIST, new ArrayList<>(mPersonList));
            }
            return mN;
        }
    }

    public abstract static class Style {
        protected Builder mBuilder;
        CharSequence mBigContentTitle;
        CharSequence mSummaryText;

        void internalSetBigContentTitle(CharSequence title) {
            mBigContentTitle = safeCharSequence(title);
        }

        void internalSetSummaryText(CharSequence cs) {
            mSummaryText = safeCharSequence(cs);
        }

        public void setBuilder(Builder builder) {
            if (mBuilder != builder) {
                mBuilder = builder;
                if (mBuilder != null) {
                    mBuilder.setStyle(this);
                }
            }
        }

        void addExtras(Bundle extras) {
            if (mSummaryText != null) {
                extras.putCharSequence(EXTRA_SUMMARY_TEXT, mSummaryText);
            }
            if (mBigContentTitle != null) {
                extras.putCharSequence(EXTRA_TITLE_BIG, mBigContentTitle);
            }
        }

        public Notification build() {
            if (mBuilder == null) {
                throw new IllegalArgumentException("Style requires a valid Builder object");
            }
            return mBuilder.build();
        }
    }

    public static class BigPictureStyle extends Style {
        private Bitmap mPicture;

        public BigPictureStyle() {}

        @Deprecated
        public BigPictureStyle(Builder builder) {
            setBuilder(builder);
        }

        public BigPictureStyle setBigContentTitle(CharSequence title) {
            internalSetBigContentTitle(title);
            return this;
        }

        public BigPictureStyle setSummaryText(CharSequence cs) {
            internalSetSummaryText(cs);
            return this;
        }

        public BigPictureStyle bigPicture(Bitmap b) {
            mPicture = b;
            return this;
        }

        public BigPictureStyle bigLargeIcon(Bitmap b) {
            return this;
        }

        public BigPictureStyle bigLargeIcon(Icon icon) {
            return this;
        }

        @Override
        void addExtras(Bundle extras) {
            super.addExtras(extras);
            extras.putParcelable(EXTRA_PICTURE, mPicture);
        }
    }

    public static class BigTextStyle extends Style {
        private CharSequence mBigText;

        public BigTextStyle() {}

        @Deprecated
        public BigTextStyle(Builder builder) {
            setBuilder(builder);
        }

        public BigTextStyle setBigContentTitle(CharSequence title) {
            internalSetBigContentTitle(title);
            return this;
        }

        public BigTextStyle setSummaryText(CharSequence cs) {
            internalSetSummaryText(cs);
            return this;
        }

        public BigTextStyle bigText(CharSequence cs) {
            mBigText = safeCharSequence(cs);
            return this;
        }

        @Override
        void addExtras(Bundle extras) {
            super.addExtras(extras);
            extras.putCharSequence(EXTRA_BIG_TEXT, mBigText);
        }
    }

    public static class InboxStyle extends Style {
        private final ArrayList<CharSequence> mTexts = new ArrayList<>();

        public InboxStyle() {}

        @Deprecated
        public InboxStyle(Builder builder) {
            setBuilder(builder);
        }

        public InboxStyle setBigContentTitle(CharSequence title) {
            internalSetBigContentTitle(title);
            return this;
        }

        public InboxStyle setSummaryText(CharSequence cs) {
            internalSetSummaryText(cs);
            return this;
        }

        public InboxStyle addLine(CharSequence cs) {
            mTexts.add(safeCharSequence(cs));
            return this;
        }

        @Override
        void addExtras(Bundle extras) {
            super.addExtras(extras);
            extras.putCharSequenceArray(EXTRA_TEXT_LINES, mTexts.toArray(new CharSequence[0]));
        }
    }

    public static class MessagingStyle extends Style {
        public static final int MAXIMUM_RETAINED_MESSAGES = 25;

        private final Person mUser;
        private final List<Message> mMessages = new ArrayList<>();
        private final List<Message> mHistoricMessages = new ArrayList<>();
        private CharSequence mConversationTitle;
        private boolean mIsGroupConversation;

        @Deprecated
        public MessagingStyle(CharSequence userDisplayName) {
            this(new Person.Builder().setName(userDisplayName).build());
        }

        public MessagingStyle(Person user) {
            mUser = user;
        }

        public Person getUser() {
            return mUser;
        }

        @Deprecated
        public CharSequence getUserDisplayName() {
            return mUser.getName();
        }

        public MessagingStyle setConversationTitle(CharSequence conversationTitle) {
            mConversationTitle = conversationTitle;
            return this;
        }

        public CharSequence getConversationTitle() {
            return mConversationTitle;
        }

        @Deprecated
        public MessagingStyle addMessage(CharSequence text, long timestamp, CharSequence sender) {
            return addMessage(text, timestamp,
                    sender == null ? null : new Person.Builder().setName(sender).build());
        }

        public MessagingStyle addMessage(CharSequence text, long timestamp, Person sender) {
            return addMessage(new Message(text, timestamp, sender));
        }

        public MessagingStyle addMessage(Message message) {
            return add(mMessages, message);
        }

        public MessagingStyle addHistoricMessage(Message message) {
            return add(mHistoricMessages, message);
        }

        private MessagingStyle add(List<Message> messages, Message message) {
            messages.add(message);
            if (messages.size() > MAXIMUM_RETAINED_MESSAGES) {
                messages.remove(0);
            }
            return this;
        }

        public List<Message> getMessages() {
            return mMessages;
        }

        public List<Message> getHistoricMessages() {
            return mHistoricMessages;
        }

        public MessagingStyle setGroupConversation(boolean isGroupConversation) {
            mIsGroupConversation = isGroupConversation;
            return this;
        }

        public boolean isGroupConversation() {
            return mIsGroupConversation;
        }

        @Override
        void addExtras(Bundle extras) {
            super.addExtras(extras);
            extras.putCharSequence(EXTRA_SELF_DISPLAY_NAME, mUser.getName());
            extras.putParcelable(EXTRA_MESSAGING_PERSON, mUser);
            extras.putCharSequence(EXTRA_CONVERSATION_TITLE, mConversationTitle);
            extras.putParcelableArray(EXTRA_MESSAGES, bundles(mMessages));
            extras.putParcelableArray(EXTRA_HISTORIC_MESSAGES, bundles(mHistoricMessages));
            extras.putBoolean(EXTRA_IS_GROUP_CONVERSATION, mIsGroupConversation);
        }

        private static Bundle[] bundles(List<Message> messages) {
            Bundle[] bundles = new Bundle[messages.size()];
            for (int i = 0; i < bundles.length; i++) {
                bundles[i] = messages.get(i).toBundle();
            }
            return bundles;
        }

        public static final class Message {
            private final CharSequence mText;
            private final long mTimestamp;
            private final Person mSender;
            private final Bundle mExtras = new Bundle();
            private String mDataMimeType;
            private Uri mDataUri;

            @Deprecated
            public Message(CharSequence text, long timestamp, CharSequence sender) {
                this(text, timestamp,
                        sender == null ? null : new Person.Builder().setName(sender).build());
            }

            public Message(CharSequence text, long timestamp, Person sender) {
                mText = safeCharSequence(text);
                mTimestamp = timestamp;
                mSender = sender;
            }

            public Message setData(String dataMimeType, Uri dataUri) {
                mDataMimeType = dataMimeType;
                mDataUri = dataUri;
                return this;
            }

            public CharSequence getText() {
                return mText;
            }

            public long getTimestamp() {
                return mTimestamp;
            }

            public Bundle getExtras() {
                return mExtras;
            }

            @Deprecated
            public CharSequence getSender() {
                return mSender == null ? null : mSender.getName();
            }

            public Person getSenderPerson() {
                return mSender;
            }

            public String getDataMimeType() {
                return mDataMimeType;
            }

            public Uri getDataUri() {
                return mDataUri;
            }

            /** With AOSP's keys, which NotificationCompat reads. */
            private Bundle toBundle() {
                Bundle bundle = new Bundle();
                if (mText != null) {
                    bundle.putCharSequence("text", mText);
                }
                bundle.putLong("time", mTimestamp);
                if (mSender != null) {
                    bundle.putCharSequence("sender", mSender.getName());
                    bundle.putParcelable("sender_person", mSender);
                }
                if (mDataMimeType != null) {
                    bundle.putString("type", mDataMimeType);
                }
                if (mDataUri != null) {
                    bundle.putParcelable("uri", mDataUri);
                }
                bundle.putBundle("extras", mExtras);
                return bundle;
            }
        }
    }

    /** Shown as the app's media controls, which take the player from its MediaSession. */
    public static class MediaStyle extends Style {
        private int[] mActionsToShowInCompact;

        public MediaStyle() {}

        @Deprecated
        public MediaStyle(Builder builder) {
            setBuilder(builder);
        }

        public MediaStyle setMediaSession(MediaSession.Token token) {
            return this;
        }

        public MediaStyle setShowActionsInCompactView(int... actions) {
            mActionsToShowInCompact = actions;
            return this;
        }

        @Override
        void addExtras(Bundle extras) {
            super.addExtras(extras);
            if (mActionsToShowInCompact != null) {
                extras.putIntArray(EXTRA_COMPACT_ACTIONS, mActionsToShowInCompact);
            }
        }
    }

    public static class DecoratedCustomViewStyle extends Style {
        public DecoratedCustomViewStyle() {}
    }

    public static class DecoratedMediaCustomViewStyle extends MediaStyle {
        public DecoratedMediaCustomViewStyle() {}
    }
}
