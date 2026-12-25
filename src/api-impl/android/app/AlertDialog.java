/*
 * Copyright (C) 2007 The Android Open Source Project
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
 * From core/java/android/app/AlertDialog.java at android-17.0.0_r2, modified: the platform draws the alert, through
 * the ui slot; AlertController.AlertParams and what is needed of AlertController
 * (core/java/com/android/internal/app/AlertController.java) are nested here.
 */

package android.app;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.database.Cursor;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Message;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Checkable;
import android.widget.CursorAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;

import com.android.internal.R;

/**
 * A subclass of Dialog that can display one, two or three buttons. If you only want to
 * display a String in this dialog box, use the setMessage() method.  If you
 * want to display a more complex view, look up the FrameLayout called "custom"
 * and add your view to it:
 *
 * <pre>
 * FrameLayout fl = findViewById(android.R.id.custom);
 * fl.addView(myView, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
 * </pre>
 *
 * <p>The AlertDialog class takes care of automatically setting
 * {@link android.view.WindowManager.LayoutParams#FLAG_ALT_FOCUSABLE_IM
 * WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM} for you based on whether
 * any views in the dialog return true from {@link View#onCheckIsTextEditor()
 * View.onCheckIsTextEditor()}.  Generally you want this set for a Dialog
 * without text editors, so that it will be placed on top of the current
 * input method UI.  You can modify this behavior by forcing the flag to your
 * desired mode after calling {@link #onCreate}.
 *
 * <div class="special reference">
 * <h3>Developer Guides</h3>
 * <p>For more information about creating dialogs, read the
 * <a href="{@docRoot}guide/topics/ui/dialogs.html">Dialogs</a> developer guide.</p>
 * </div>
 */
public class AlertDialog extends Dialog implements DialogInterface {
    /** The rows' marks: enum ui_alert_check in src/slots/ui.h. */
    private static final int CHECK_NONE = 0;
    private static final int CHECK_SINGLE = 1;
    private static final int CHECK_MULTI = 2;

    /** What the alert shows as progress: enum ui_alert_progress in src/slots/ui.h. */
    static final int PROGRESS_NONE = 0;
    static final int PROGRESS_SPINNER = 1;
    static final int PROGRESS_BAR = 2;

    // tests read message by name
    private CharSequence message;
    private CharSequence title;
    private View customTitle;
    private View view;
    private int viewLayout;
    private int[] viewSpacing;
    private final CharSequence[] buttonTexts = new CharSequence[3];
    private final Object[] buttonActions = new Object[3]; // an OnClickListener, a Message or null

    private ListView list;
    private ListAdapter adapter;
    private int checkedItem = -1;
    private boolean[] checkedItems;
    private CharSequence[] rows; // the ones the platform draws
    private int check = CHECK_NONE;

    // Stand-ins for the views of AOSP's alert layout, from onCreate on: what an app changes on them
    // reaches the platform's alert.
    private Text titleView;
    private Text messageView;
    private final AlertButton[] buttons = new AlertButton[3];

    // from onCreate on
    private boolean panel;
    private boolean rowsShown;
    private boolean hasContent;
    private boolean ownContent; // the app's setContentView replaced the whole alert
    private boolean installing;

    /**
     * Special theme constant for {@link #AlertDialog(Context, int)}: use
     * the traditional (pre-Holo) alert dialog theme.
     *
     * @deprecated Use {@link android.R.style#Theme_Material_Dialog_Alert}.
     */
    @Deprecated
    public static final int THEME_TRADITIONAL = 1;

    /**
     * Special theme constant for {@link #AlertDialog(Context, int)}: use
     * the holographic alert theme with a dark background.
     *
     * @deprecated Use {@link android.R.style#Theme_Material_Dialog_Alert}.
     */
    @Deprecated
    public static final int THEME_HOLO_DARK = 2;

    /**
     * Special theme constant for {@link #AlertDialog(Context, int)}: use
     * the holographic alert theme with a light background.
     *
     * @deprecated Use {@link android.R.style#Theme_Material_Light_Dialog_Alert}.
     */
    @Deprecated
    public static final int THEME_HOLO_LIGHT = 3;

    /**
     * Special theme constant for {@link #AlertDialog(Context, int)}: use
     * the device's default alert theme with a dark background.
     *
     * @deprecated Use {@link android.R.style#Theme_DeviceDefault_Dialog_Alert}.
     */
    @Deprecated
    public static final int THEME_DEVICE_DEFAULT_DARK = 4;

    /**
     * Special theme constant for {@link #AlertDialog(Context, int)}: use
     * the device's default alert theme with a light background.
     *
     * @deprecated Use {@link android.R.style#Theme_DeviceDefault_Light_Dialog_Alert}.
     */
    @Deprecated
    public static final int THEME_DEVICE_DEFAULT_LIGHT = 5;

    /**
     * Creates an alert dialog that uses the default alert dialog theme.
     * <p>
     * The default alert dialog theme is defined by
     * {@link android.R.attr#alertDialogTheme} within the parent
     * {@code context}'s theme.
     *
     * @param context the parent context
     * @see android.R.styleable#Theme_alertDialogTheme
     */
    public AlertDialog(Context context) {
        this(context, 0);
    }

    /**
     * Creates an alert dialog that uses the default alert dialog theme and a
     * custom cancel listener.
     * <p>
     * This is functionally identical to:
     * <pre>
     *     AlertDialog dialog = new AlertDialog(context);
     *     alertDialog.setCancelable(cancelable);
     *     alertDialog.setOnCancelListener(cancelListener);
     * </pre>
     * <p>
     * The default alert dialog theme is defined by
     * {@link android.R.attr#alertDialogTheme} within the parent
     * {@code context}'s theme.
     *
     * @param context the parent context
     * @see android.R.styleable#Theme_alertDialogTheme
     */
    protected AlertDialog(Context context, boolean cancelable, OnCancelListener cancelListener) {
        this(context, 0);

        setCancelable(cancelable);
        setOnCancelListener(cancelListener);
    }

    /**
     * Creates an alert dialog that uses an explicit theme resource.
     * <p>
     * The specified theme resource ({@code themeResId}) is applied on top of
     * the parent {@code context}'s theme. It may be specified as a style
     * resource containing a fully-populated theme, such as
     * {@link android.R.style#Theme_Material_Dialog}, to replace all attributes
     * in the parent {@code context}'s theme including primary and accent
     * colors.
     * <p>
     * To preserve attributes such as primary and accent colors, the
     * {@code themeResId} may instead be specified as an overlay theme such as
     * {@link android.R.style#ThemeOverlay_Material_Dialog}. This will override
     * only the window attributes necessary to style the alert window as a
     * dialog.
     * <p>
     * Alternatively, the {@code themeResId} may be specified as {@code 0} to
     * use the parent {@code context}'s resolved value for
     * {@link android.R.attr#alertDialogTheme}.
     *
     * @param context the parent context
     * @param themeResId the resource ID of the theme against which to inflate
     *                   this dialog, or {@code 0} to use the parent
     *                   {@code context}'s default alert dialog theme
     * @see android.R.styleable#Theme_alertDialogTheme
     */
    public AlertDialog(Context context, int themeResId) {
        this(context, themeResId, true);
    }

    AlertDialog(Context context, int themeResId, boolean createContextThemeWrapper) {
        super(context, createContextThemeWrapper ? resolveDialogTheme(context, themeResId) : 0,
                createContextThemeWrapper);
    }

    static int resolveDialogTheme(Context context, int themeResId) {
        if (themeResId >= 0x00010000 || themeResId < 0) {
            return themeResId;
        }
        // 0, or a THEME_* number: the theme's own alert, since the platform draws it
        final TypedValue outValue = new TypedValue();
        context.getTheme().resolveAttribute(R.attr.alertDialogTheme, outValue, true);
        return outValue.resourceId;
    }

    /**
     * Gets one of the buttons used in the dialog. Returns null if the specified
     * button does not exist or the dialog has not yet been fully created (for
     * example, via {@link #show()} or {@link #create()}).
     *
     * @param whichButton The identifier of the button that should be returned.
     *            For example, this can be
     *            {@link DialogInterface#BUTTON_POSITIVE}.
     * @return The button from the dialog, or null if a button does not exist.
     */
    public Button getButton(int whichButton) {
        final int i = -1 - whichButton;
        return i >= 0 && i < buttons.length ? buttons[i] : null;
    }

    /**
     * Gets the list view used in the dialog.
     *
     * @return The {@link ListView} from the dialog.
     */
    public ListView getListView() {
        return list;
    }

    @Override
    public void setTitle(CharSequence title) {
        super.setTitle(title);
        this.title = title;
        if (titleView != null) {
            titleView.show(title);
        }
        refresh();
    }

    /**
     * @see Builder#setCustomTitle(View)
     */
    public void setCustomTitle(View customTitleView) {
        customTitle = customTitleView;
    }

    public void setMessage(CharSequence message) {
        this.message = message;
        if (messageView != null) {
            messageView.show(message);
        }
        refresh();
    }

    /**
     * Set the view to display in that dialog.
     */
    public void setView(View view) {
        this.view = view;
        viewLayout = 0;
        viewSpacing = null;
    }

    /**
     * Set the view to display in that dialog, specifying the spacing to appear around that
     * view.
     *
     * @param view The view to show in the content area of the dialog
     * @param viewSpacingLeft Extra space to appear to the left of {@code view}
     * @param viewSpacingTop Extra space to appear above {@code view}
     * @param viewSpacingRight Extra space to appear to the right of {@code view}
     * @param viewSpacingBottom Extra space to appear below {@code view}
     */
    public void setView(View view, int viewSpacingLeft, int viewSpacingTop, int viewSpacingRight,
            int viewSpacingBottom) {
        this.view = view;
        viewLayout = 0;
        viewSpacing = new int[] {viewSpacingLeft, viewSpacingTop, viewSpacingRight, viewSpacingBottom};
    }

    /**
     * Set a message to be sent when a button is pressed.
     *
     * @param whichButton Which button to set the message for, can be one of
     *            {@link DialogInterface#BUTTON_POSITIVE},
     *            {@link DialogInterface#BUTTON_NEGATIVE}, or
     *            {@link DialogInterface#BUTTON_NEUTRAL}
     * @param text The text to display in positive button.
     * @param msg The {@link Message} to be sent when clicked.
     */
    public void setButton(int whichButton, CharSequence text, Message msg) {
        setButtonAction(whichButton, text, msg);
    }

    /**
     * Set a listener to be invoked when the specified button of the dialog is pressed.
     *
     * @param whichButton Which button to set the listener on, can be one of
     *            {@link DialogInterface#BUTTON_POSITIVE},
     *            {@link DialogInterface#BUTTON_NEGATIVE}, or
     *            {@link DialogInterface#BUTTON_NEUTRAL}
     * @param text The text to display in positive button.
     * @param listener The {@link DialogInterface.OnClickListener} to use.
     */
    public void setButton(int whichButton, CharSequence text, OnClickListener listener) {
        setButtonAction(whichButton, text, listener);
    }

    /**
     * @deprecated Use {@link #setButton(int, CharSequence, Message)} with
     *             {@link DialogInterface#BUTTON_POSITIVE}.
     */
    @Deprecated
    public void setButton(CharSequence text, Message msg) {
        setButton(BUTTON_POSITIVE, text, msg);
    }

    /**
     * @deprecated Use {@link #setButton(int, CharSequence, Message)} with
     *             {@link DialogInterface#BUTTON_NEGATIVE}.
     */
    @Deprecated
    public void setButton2(CharSequence text, Message msg) {
        setButton(BUTTON_NEGATIVE, text, msg);
    }

    /**
     * @deprecated Use {@link #setButton(int, CharSequence, Message)} with
     *             {@link DialogInterface#BUTTON_NEUTRAL}.
     */
    @Deprecated
    public void setButton3(CharSequence text, Message msg) {
        setButton(BUTTON_NEUTRAL, text, msg);
    }

    /**
     * Set a listener to be invoked when button 1 of the dialog is pressed.
     *
     * @param text The text to display in button 1.
     * @param listener The {@link DialogInterface.OnClickListener} to use.
     * @deprecated Use
     *             {@link #setButton(int, CharSequence, android.content.DialogInterface.OnClickListener)}
     *             with {@link DialogInterface#BUTTON_POSITIVE}
     */
    @Deprecated
    public void setButton(CharSequence text, final OnClickListener listener) {
        setButton(BUTTON_POSITIVE, text, listener);
    }

    /**
     * Set a listener to be invoked when button 2 of the dialog is pressed.
     * @param text The text to display in button 2.
     * @param listener The {@link DialogInterface.OnClickListener} to use.
     * @deprecated Use
     *             {@link #setButton(int, CharSequence, android.content.DialogInterface.OnClickListener)}
     *             with {@link DialogInterface#BUTTON_NEGATIVE}
     */
    @Deprecated
    public void setButton2(CharSequence text, final OnClickListener listener) {
        setButton(BUTTON_NEGATIVE, text, listener);
    }

    /**
     * Set a listener to be invoked when button 3 of the dialog is pressed.
     * @param text The text to display in button 3.
     * @param listener The {@link DialogInterface.OnClickListener} to use.
     * @deprecated Use
     *             {@link #setButton(int, CharSequence, android.content.DialogInterface.OnClickListener)}
     *             with {@link DialogInterface#BUTTON_NEUTRAL}
     */
    @Deprecated
    public void setButton3(CharSequence text, final OnClickListener listener) {
        setButton(BUTTON_NEUTRAL, text, listener);
    }

    /**
     * Set resId to 0 if you don't want an icon.
     * @param resId the resourceId of the drawable to use as the icon or 0
     * if you don't want an icon.
     */
    public void setIcon(int resId) {
    }

    public void setIcon(Drawable icon) {
    }

    /**
     * Set an icon as supplied by a theme attribute. e.g. android.R.attr.alertDialogIcon
     *
     * @param attrId ID of a theme attribute that points to a drawable resource.
     */
    public void setIconAttribute(int attrId) {
    }

    public void setInverseBackgroundForced(boolean forceInverseBackground) {
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        installContent();
    }

    /** What ProgressDialog shows, asked in onCreate. */
    int progressKind() {
        return PROGRESS_NONE;
    }

    boolean progressIndeterminate() {
        return false;
    }

    int progressValue() {
        return 0;
    }

    int progressMax() {
        return 0;
    }

    // AlertController.setupView
    private void installContent() {
        final Context context = getContext();
        titleView = new Text(context, true);
        titleView.setId(R.id.alertTitle);
        titleView.show(title);
        messageView = new Text(context, false);
        messageView.setId(R.id.message);
        messageView.show(message);
        final int[] ids = {R.id.button1, R.id.button2, R.id.button3};
        for (int i = 0; i < buttons.length; i++) {
            buttons[i] = new AlertButton(context, -1 - i);
            buttons[i].setId(ids[i]);
            buttons[i].show(buttonTexts[i]);
        }

        final LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        if (customTitle != null) {
            content.addView(customTitle, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            if (message != null) {
                content.addView(messageView, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            }
        }
        if (list != null) {
            list.setAdapter(adapter);
            if (checkedItem > -1) {
                list.setItemChecked(checkedItem, true);
                list.setSelection(checkedItem);
            }
            for (int i = 0; checkedItems != null && i < checkedItems.length; i++) {
                if (checkedItems[i]) {
                    list.setItemChecked(i, true);
                }
            }
            rowsShown = message == null && rows != null;
            if (message == null && rows == null) {
                // shrinks for the view under it
                content.addView(list, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1));
            }
        }

        View custom = view;
        if (custom == null && viewLayout != 0) {
            custom = LayoutInflater.from(context).inflate(viewLayout, content, false);
        }
        if (custom == null || !canTextInput(custom)) {
            getWindow().setFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
                    WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        }
        if (custom != null) {
            final FrameLayout frame = new FrameLayout(context);
            frame.setId(R.id.custom);
            if (viewSpacing != null) {
                frame.setPadding(viewSpacing[0], viewSpacing[1], viewSpacing[2], viewSpacing[3]);
            }
            frame.addView(custom, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            content.addView(frame, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }

        hasContent = content.getChildCount() > 0;
        panel = hasContent || rowsShown && check != CHECK_NONE || progressKind() != PROGRESS_NONE;
        if (panel) {
            installing = true;
            setContentView(content);
            installing = false;
            getWindow().setBackgroundDrawable(null); // the platform's panel is drawn around it
            if (hasContent && !content.isInTouchMode()) {
                content.requestFocus();
            }
        }

        if (label(0) == null && label(1) == null && label(2) == null) {
            closeOnTouchOutsideIfNotSet();
        }
    }

    // AlertController's
    private static boolean canTextInput(View v) {
        if (v.onCheckIsTextEditor()) {
            return true;
        }
        if (!(v instanceof ViewGroup)) {
            return false;
        }
        final ViewGroup vg = (ViewGroup) v;
        for (int i = vg.getChildCount() - 1; i >= 0; i--) {
            if (canTextInput(vg.getChildAt(i))) {
                return true;
            }
        }
        return false;
    }

    /** The app's own content takes the whole window, in place of the platform's alert. */
    @Override
    public void setContentView(View view, ViewGroup.LayoutParams params) {
        if (installing || ownContent) {
            super.setContentView(view, params);
            return;
        }
        final boolean showing = isShowing();
        if (showing) {
            getWindow().atlHideSubwindow();
        }
        ownContent = true; // after the hide, which closes the platform's alert
        super.setContentView(view, params);
        if (panel) { // which took the theme's background off
            final TypedArray a = getContext().obtainStyledAttributes(new int[] {R.attr.windowBackground});
            getWindow().setBackgroundDrawable(a.getDrawable(0));
            a.recycle();
        }
        if (showing) {
            getWindow().atlSetSubwindowRoot(atlHasRoot(), atlChrome());
            getWindow().atlShowSubwindow();
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends View> T findViewById(int id) {
        if (messageView != null && !ownContent) {
            if (id == R.id.message) {
                return (T) messageView;
            }
            if (id == R.id.alertTitle) {
                return (T) titleView;
            }
            for (Button button : buttons) {
                if (id == button.getId()) {
                    return (T) button;
                }
            }
        }
        return super.findViewById(id);
    }

    private void setButtonAction(int which, CharSequence text, Object action) {
        if (which > BUTTON_POSITIVE || which < BUTTON_NEUTRAL) {
            throw new IllegalArgumentException("Button does not exist");
        }
        final int i = -1 - which;
        buttonTexts[i] = text;
        buttonActions[i] = action;
        if (buttons[i] != null) {
            buttons[i].show(text);
        }
    }

    private String label(int i) {
        final Button button = buttons[i];
        return button.getVisibility() == View.VISIBLE ? string(button.getText()) : null;
    }

    private static String string(CharSequence text) {
        return TextUtils.isEmpty(text) ? null : text.toString();
    }

    /** No platform alert: the app's own content, or a subclass's onCreate that didn't call ours. */
    private boolean drawsItself() {
        return ownContent || messageView == null;
    }

    /** Shows the alert's present state when it is up. Any thread. */
    void refresh() {
        onMainThread(() -> {
            if (nativeShown()) {
                showNative();
            }
        });
    }

    /** The shown progress changed; restyled: between a bar and a spinner. The main thread. */
    void progressChanged(boolean restyled) {
        if (nativeShown() && !drawsItself()) {
            nativeSetProgress(nativePtr, progressValue(), progressMax(), progressIndeterminate(), restyled);
        }
    }

    private void buttonChanged(int which) {
        if (nativeShown() && !drawsItself()) {
            nativeSetButton(nativePtr, which, label(-1 - which), buttons[-1 - which].isEnabled());
        }
    }

    @Override
    public void setCancelable(boolean flag) {
        final boolean changed = mCancelable != flag;
        super.setCancelable(flag);
        if (changed) {
            refresh();
        }
    }

    @Override
    protected boolean atlNativeAlert() {
        return true;
    }

    @Override
    protected boolean atlHasRoot() {
        return panel || drawsItself();
    }

    @Override
    protected long atlChrome() {
        return drawsItself() ? 0 : nativePtr;
    }

    @Override
    protected void showNative() {
        if (drawsItself()) {
            return;
        }
        final String[] labels = new String[buttons.length];
        final boolean[] disabled = new boolean[buttons.length];
        for (int i = 0; i < buttons.length; i++) {
            labels[i] = label(i);
            disabled[i] = !buttons[i].isEnabled();
        }
        String[] items = null;
        boolean[] checked = null;
        if (rowsShown) {
            items = new String[rows.length];
            checked = new boolean[rows.length];
            for (int i = 0; i < rows.length; i++) {
                items[i] = String.valueOf(rows[i]);
                checked[i] = list.isItemChecked(i);
            }
        }
        final TypedValue light = new TypedValue();
        getContext().getTheme().resolveAttribute(R.attr.isLightTheme, light, true);
        nativeShow(nativePtr, customTitle == null ? string(title) : null,
                rowsShown || customTitle != null ? null : string(message),
                items, rowsShown ? check : CHECK_NONE, checked,
                progressKind(), progressIndeterminate(), progressValue(), progressMax(),
                panel, hasContent, light.data != 0, labels, disabled, mCancelable);
    }

    @Override
    protected void closeNative() {
        if (!drawsItself()) {
            nativeClose(nativePtr);
        }
    }

    @Override
    protected void destroyNative() {
        nativeFree(nativePtr);
    }

    @Override
    protected void setCanceledOnTouchOutsideNative(boolean cancel) {
        if (!drawsItself()) {
            nativeSetCanceledOnTouchOutside(nativePtr, cancel);
        }
    }

    @Override
    boolean atlDialogResult(int which) {
        if (which == RESULT_CANCEL || drawsItself() || !nativeShown() || !isShowing()) {
            return super.atlDialogResult(which);
        }
        if (which >= 0) {
            if (rowsShown && which < rows.length) {
                // The platform draws the rows; the listener gets a view of its row, as the click leaves it.
                final View row = adapter.getView(which, null, list);
                if (row instanceof Checkable) {
                    ((Checkable) row).setChecked(check == CHECK_SINGLE
                            || check == CHECK_MULTI && !list.isItemChecked(which));
                }
                list.performItemClick(row, which, list.getItemIdAtPosition(which));
            }
        } else if (which >= BUTTON_NEUTRAL) {
            final Button button = buttons[-1 - which];
            if (button.isEnabled() && label(-1 - which) != null) {
                button.performClick();
            }
        }
        return nativeShown() && isShowing();
    }

    // progress and check: the PROGRESS_* and CHECK_* values; checked has a value per item
    private native void nativeShow(long alert, String title, String message, String[] items, int check, boolean[] checked,
            int progress, boolean indeterminate, int value, int max, boolean panel, boolean content, boolean light,
            String[] buttons, boolean[] disabled, boolean cancelable);

    private native void nativeSetButton(long alert, int which, String label, boolean enabled);

    private native void nativeSetProgress(long alert, int value, int max, boolean indeterminate, boolean restyled);

    private native void nativeSetCanceledOnTouchOutside(long alert, boolean cancel);

    private native void nativeClose(long alert);

    private static native void nativeFree(long alert);

    private final class Text extends TextView {
        private final boolean isTitle;
        private boolean showing;

        Text(Context context, boolean isTitle) {
            super(context);
            this.isTitle = isTitle;
        }

        void show(CharSequence text) {
            showing = true;
            setText(text);
            showing = false;
        }

        @Override
        public void setText(CharSequence text, BufferType type) {
            super.setText(text, type);
            if (messageView == null || showing) { // the constructors', or the dialog's own call
                return;
            }
            if (isTitle) {
                title = getText();
            } else {
                message = getText();
            }
            refresh();
        }
    }

    private final class AlertButton extends Button implements View.OnClickListener {
        private int which;

        AlertButton(Context context, int which) {
            super(context);
            this.which = which;
            setOnClickListener(this);
        }

        void show(CharSequence text) {
            final boolean shown = !TextUtils.isEmpty(text);
            if (shown) {
                setText(text);
            }
            setVisibility(shown ? VISIBLE : GONE);
        }

        // 0: a base constructor's call
        private void changed() {
            if (which != 0) {
                onMainThread(() -> buttonChanged(which));
            }
        }

        @Override
        public void setText(CharSequence text, BufferType type) {
            super.setText(text, type);
            changed();
        }

        @Override
        public void setEnabled(boolean enabled) {
            final boolean change = enabled != isEnabled();
            super.setEnabled(enabled);
            if (change) {
                changed();
            }
        }

        @Override
        public void setVisibility(int visibility) {
            final boolean change = visibility != getVisibility();
            super.setVisibility(visibility);
            if (change) {
                changed();
            }
        }

        @Override
        public void onClick(View v) {
            final Object action = buttonActions[-1 - which];
            if (action instanceof DialogInterface.OnClickListener) {
                ((DialogInterface.OnClickListener) action).onClick(AlertDialog.this, which);
            } else if (action != null) {
                Message.obtain((Message) action).sendToTarget();
            }
            dismiss();
        }
    }

    // its rows are the platform's: a check the app sets has to reach them
    private final class RowList extends ListView {
        RowList(Context context) {
            super(context);
        }

        @Override
        public void setItemChecked(int position, boolean value) {
            final boolean change = isItemChecked(position) != value;
            super.setItemChecked(position, value);
            if (change && rowsShown) {
                refresh();
            }
        }

        @Override
        public void clearChoices() {
            super.clearChoices();
            if (rowsShown) {
                refresh();
            }
        }
    }

    public static class Builder {
        private final Params P;

        /**
         * Creates a builder for an alert dialog that uses the default alert
         * dialog theme.
         * <p>
         * The default alert dialog theme is defined by
         * {@link android.R.attr#alertDialogTheme} within the parent
         * {@code context}'s theme.
         *
         * @param context the parent context
         */
        public Builder(Context context) {
            this(context, resolveDialogTheme(context, Resources.ID_NULL));
        }

        /**
         * Creates a builder for an alert dialog that uses an explicit theme
         * resource.
         * <p>
         * The specified theme resource ({@code themeResId}) is applied on top
         * of the parent {@code context}'s theme. It may be specified as a
         * style resource containing a fully-populated theme, such as
         * {@link android.R.style#Theme_Material_Dialog}, to replace all
         * attributes in the parent {@code context}'s theme including primary
         * and accent colors.
         * <p>
         * To preserve attributes such as primary and accent colors, the
         * {@code themeResId} may instead be specified as an overlay theme such
         * as {@link android.R.style#ThemeOverlay_Material_Dialog}. This will
         * override only the window attributes necessary to style the alert
         * window as a dialog.
         * <p>
         * Alternatively, the {@code themeResId} may be specified as {@code 0}
         * to use the parent {@code context}'s resolved value for
         * {@link android.R.attr#alertDialogTheme}.
         *
         * @param context the parent context
         * @param themeResId the resource ID of the theme against which to inflate
         *                   this dialog, or {@code 0} to use the parent
         *                   {@code context}'s default alert dialog theme
         */
        public Builder(Context context, int themeResId) {
            P = new Params(new ContextThemeWrapper(
                    context, resolveDialogTheme(context, themeResId)));
        }

        /**
         * Returns a {@link Context} with the appropriate theme for dialogs created by this Builder.
         * Applications should use this Context for obtaining LayoutInflaters for inflating views
         * that will be used in the resulting dialogs, as it will cause views to be inflated with
         * the correct theme.
         *
         * @return A Context for built Dialogs.
         */
        public Context getContext() {
            return P.mContext;
        }

        /**
         * Set the title using the given resource id.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setTitle(int titleId) {
            P.mTitle = P.mContext.getText(titleId);
            return this;
        }

        /**
         * Set the title displayed in the {@link Dialog}.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setTitle(CharSequence title) {
            P.mTitle = title;
            return this;
        }

        /**
         * Set the title using the custom view {@code customTitleView}.
         * <p>
         * The methods {@link #setTitle(int)} and {@link #setIcon(int)} should
         * be sufficient for most titles, but this is provided if the title
         * needs more customization. Using this will replace the title and icon
         * set via the other methods.
         * <p>
         * <strong>Note:</strong> To ensure consistent styling, the custom view
         * should be inflated or constructed using the alert dialog's themed
         * context obtained via {@link #getContext()}.
         *
         * @param customTitleView the custom view to use as the title
         * @return this Builder object to allow for chaining of calls to set
         *         methods
         */
        public Builder setCustomTitle(View customTitleView) {
            P.mCustomTitleView = customTitleView;
            return this;
        }

        /**
         * Set the message to display using the given resource id.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setMessage(int messageId) {
            P.mMessage = P.mContext.getText(messageId);
            return this;
        }

        /**
         * Set the message to display.
          *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setMessage(CharSequence message) {
            P.mMessage = message;
            return this;
        }

        /**
         * Set the resource id of the {@link Drawable} to be used in the title.
         * <p>
         * Takes precedence over values set using {@link #setIcon(Drawable)}.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setIcon(int iconId) {
            return this;
        }

        /**
         * Set the {@link Drawable} to be used in the title.
         * <p>
         * <strong>Note:</strong> To ensure consistent styling, the drawable
         * should be inflated or constructed using the alert dialog's themed
         * context obtained via {@link #getContext()}.
         *
         * @return this Builder object to allow for chaining of calls to set
         *         methods
         */
        public Builder setIcon(Drawable icon) {
            return this;
        }

        /**
         * Set an icon as supplied by a theme attribute. e.g.
         * {@link android.R.attr#alertDialogIcon}.
         * <p>
         * Takes precedence over values set using {@link #setIcon(int)} or
         * {@link #setIcon(Drawable)}.
         *
         * @param attrId ID of a theme attribute that points to a drawable resource.
         */
        public Builder setIconAttribute(int attrId) {
            return this;
        }

        /**
         * Set a listener to be invoked when the positive button of the dialog is pressed.
         * @param textId The resource id of the text to display in the positive button
         * @param listener The {@link DialogInterface.OnClickListener} to use.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setPositiveButton(int textId, final OnClickListener listener) {
            P.mPositiveButtonText = P.mContext.getText(textId);
            P.mPositiveButtonListener = listener;
            return this;
        }

        /**
         * Set a listener to be invoked when the positive button of the dialog is pressed.
         * @param text The text to display in the positive button
         * @param listener The {@link DialogInterface.OnClickListener} to use.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setPositiveButton(CharSequence text, final OnClickListener listener) {
            P.mPositiveButtonText = text;
            P.mPositiveButtonListener = listener;
            return this;
        }

        /**
         * Set a listener to be invoked when the negative button of the dialog is pressed.
         * @param textId The resource id of the text to display in the negative button
         * @param listener The {@link DialogInterface.OnClickListener} to use.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setNegativeButton(int textId, final OnClickListener listener) {
            P.mNegativeButtonText = P.mContext.getText(textId);
            P.mNegativeButtonListener = listener;
            return this;
        }

        /**
         * Set a listener to be invoked when the negative button of the dialog is pressed.
         * @param text The text to display in the negative button
         * @param listener The {@link DialogInterface.OnClickListener} to use.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setNegativeButton(CharSequence text, final OnClickListener listener) {
            P.mNegativeButtonText = text;
            P.mNegativeButtonListener = listener;
            return this;
        }

        /**
         * Set a listener to be invoked when the neutral button of the dialog is pressed.
         * @param textId The resource id of the text to display in the neutral button
         * @param listener The {@link DialogInterface.OnClickListener} to use.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setNeutralButton(int textId, final OnClickListener listener) {
            P.mNeutralButtonText = P.mContext.getText(textId);
            P.mNeutralButtonListener = listener;
            return this;
        }

        /**
         * Set a listener to be invoked when the neutral button of the dialog is pressed.
         * @param text The text to display in the neutral button
         * @param listener The {@link DialogInterface.OnClickListener} to use.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setNeutralButton(CharSequence text, final OnClickListener listener) {
            P.mNeutralButtonText = text;
            P.mNeutralButtonListener = listener;
            return this;
        }

        /**
         * Sets whether the dialog is cancelable or not.  Default is true.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setCancelable(boolean cancelable) {
            P.mCancelable = cancelable;
            return this;
        }

        /**
         * Sets the callback that will be called if the dialog is canceled.
         *
         * <p>Even in a cancelable dialog, the dialog may be dismissed for reasons other than
         * being canceled or one of the supplied choices being selected.
         * If you are interested in listening for all cases where the dialog is dismissed
         * and not just when it is canceled, see
         * {@link #setOnDismissListener(android.content.DialogInterface.OnDismissListener) setOnDismissListener}.</p>
         * @see #setCancelable(boolean)
         * @see #setOnDismissListener(android.content.DialogInterface.OnDismissListener)
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setOnCancelListener(OnCancelListener onCancelListener) {
            P.mOnCancelListener = onCancelListener;
            return this;
        }

        /**
         * Sets the callback that will be called when the dialog is dismissed for any reason.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setOnDismissListener(OnDismissListener onDismissListener) {
            P.mOnDismissListener = onDismissListener;
            return this;
        }

        /**
         * Sets the callback that will be called if a key is dispatched to the dialog.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setOnKeyListener(OnKeyListener onKeyListener) {
            P.mOnKeyListener = onKeyListener;
            return this;
        }

        /**
         * Set a list of items to be displayed in the dialog as the content, you will be notified of the
         * selected item via the supplied listener. This should be an array type i.e. R.array.foo
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setItems(int itemsId, final OnClickListener listener) {
            P.mItems = P.mContext.getResources().getTextArray(itemsId);
            P.mOnClickListener = listener;
            return this;
        }

        /**
         * Set a list of items to be displayed in the dialog as the content, you will be notified of the
         * selected item via the supplied listener.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setItems(CharSequence[] items, final OnClickListener listener) {
            P.mItems = items;
            P.mOnClickListener = listener;
            return this;
        }

        /**
         * Set a list of items, which are supplied by the given {@link ListAdapter}, to be
         * displayed in the dialog as the content, you will be notified of the
         * selected item via the supplied listener.
         *
         * @param adapter The {@link ListAdapter} to supply the list of items
         * @param listener The listener that will be called when an item is clicked.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setAdapter(final ListAdapter adapter, final OnClickListener listener) {
            P.mAdapter = adapter;
            P.mOnClickListener = listener;
            return this;
        }

        /**
         * Set a list of items, which are supplied by the given {@link Cursor}, to be
         * displayed in the dialog as the content, you will be notified of the
         * selected item via the supplied listener.
         *
         * @param cursor The {@link Cursor} to supply the list of items
         * @param listener The listener that will be called when an item is clicked.
         * @param labelColumn The column name on the cursor containing the string to display
         *          in the label.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setCursor(final Cursor cursor, final OnClickListener listener,
                String labelColumn) {
            P.mCursor = cursor;
            P.mLabelColumn = labelColumn;
            P.mOnClickListener = listener;
            return this;
        }

        /**
         * Set a list of items to be displayed in the dialog as the content,
         * you will be notified of the selected item via the supplied listener.
         * This should be an array type, e.g. R.array.foo. The list will have
         * a check mark displayed to the right of the text for each checked
         * item. Clicking on an item in the list will not dismiss the dialog.
         * Clicking on a button will dismiss the dialog.
         *
         * @param itemsId the resource id of an array i.e. R.array.foo
         * @param checkedItems specifies which items are checked. It should be null in which case no
         *        items are checked. If non null it must be exactly the same length as the array of
         *        items.
         * @param listener notified when an item on the list is clicked. The dialog will not be
         *        dismissed when an item is clicked. It will only be dismissed if clicked on a
         *        button, if no buttons are supplied it's up to the user to dismiss the dialog.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setMultiChoiceItems(int itemsId, boolean[] checkedItems,
                final OnMultiChoiceClickListener listener) {
            P.mItems = P.mContext.getResources().getTextArray(itemsId);
            P.mOnCheckboxClickListener = listener;
            P.mCheckedItems = checkedItems;
            P.mIsMultiChoice = true;
            return this;
        }

        /**
         * Set a list of items to be displayed in the dialog as the content,
         * you will be notified of the selected item via the supplied listener.
         * The list will have a check mark displayed to the right of the text
         * for each checked item. Clicking on an item in the list will not
         * dismiss the dialog. Clicking on a button will dismiss the dialog.
         *
         * @param items the text of the items to be displayed in the list.
         * @param checkedItems specifies which items are checked. It should be null in which case no
         *        items are checked. If non null it must be exactly the same length as the array of
         *        items.
         * @param listener notified when an item on the list is clicked. The dialog will not be
         *        dismissed when an item is clicked. It will only be dismissed if clicked on a
         *        button, if no buttons are supplied it's up to the user to dismiss the dialog.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setMultiChoiceItems(CharSequence[] items, boolean[] checkedItems,
                final OnMultiChoiceClickListener listener) {
            P.mItems = items;
            P.mOnCheckboxClickListener = listener;
            P.mCheckedItems = checkedItems;
            P.mIsMultiChoice = true;
            return this;
        }

        /**
         * Set a list of items to be displayed in the dialog as the content,
         * you will be notified of the selected item via the supplied listener.
         * The list will have a check mark displayed to the right of the text
         * for each checked item. Clicking on an item in the list will not
         * dismiss the dialog. Clicking on a button will dismiss the dialog.
         *
         * @param cursor the cursor used to provide the items.
         * @param isCheckedColumn specifies the column name on the cursor to use to determine
         *        whether a checkbox is checked or not. It must return an integer value where 1
         *        means checked and 0 means unchecked.
         * @param labelColumn The column name on the cursor containing the string to display in the
         *        label.
         * @param listener notified when an item on the list is clicked. The dialog will not be
         *        dismissed when an item is clicked. It will only be dismissed if clicked on a
         *        button, if no buttons are supplied it's up to the user to dismiss the dialog.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setMultiChoiceItems(Cursor cursor, String isCheckedColumn, String labelColumn,
                final OnMultiChoiceClickListener listener) {
            P.mCursor = cursor;
            P.mOnCheckboxClickListener = listener;
            P.mIsCheckedColumn = isCheckedColumn;
            P.mLabelColumn = labelColumn;
            P.mIsMultiChoice = true;
            return this;
        }

        /**
         * Set a list of items to be displayed in the dialog as the content, you will be notified of
         * the selected item via the supplied listener. This should be an array type i.e.
         * R.array.foo The list will have a check mark displayed to the right of the text for the
         * checked item. Clicking on an item in the list will not dismiss the dialog. Clicking on a
         * button will dismiss the dialog.
         *
         * @param itemsId the resource id of an array i.e. R.array.foo
         * @param checkedItem specifies which item is checked. If -1 no items are checked.
         * @param listener notified when an item on the list is clicked. The dialog will not be
         *        dismissed when an item is clicked. It will only be dismissed if clicked on a
         *        button, if no buttons are supplied it's up to the user to dismiss the dialog.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setSingleChoiceItems(int itemsId, int checkedItem,
                final OnClickListener listener) {
            P.mItems = P.mContext.getResources().getTextArray(itemsId);
            P.mOnClickListener = listener;
            P.mCheckedItem = checkedItem;
            P.mIsSingleChoice = true;
            return this;
        }

        /**
         * Set a list of items to be displayed in the dialog as the content, you will be notified of
         * the selected item via the supplied listener. The list will have a check mark displayed to
         * the right of the text for the checked item. Clicking on an item in the list will not
         * dismiss the dialog. Clicking on a button will dismiss the dialog.
         *
         * @param cursor the cursor to retrieve the items from.
         * @param checkedItem specifies which item is checked. If -1 no items are checked.
         * @param labelColumn The column name on the cursor containing the string to display in the
         *        label.
         * @param listener notified when an item on the list is clicked. The dialog will not be
         *        dismissed when an item is clicked. It will only be dismissed if clicked on a
         *        button, if no buttons are supplied it's up to the user to dismiss the dialog.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setSingleChoiceItems(Cursor cursor, int checkedItem, String labelColumn,
                final OnClickListener listener) {
            P.mCursor = cursor;
            P.mOnClickListener = listener;
            P.mCheckedItem = checkedItem;
            P.mLabelColumn = labelColumn;
            P.mIsSingleChoice = true;
            return this;
        }

        /**
         * Set a list of items to be displayed in the dialog as the content, you will be notified of
         * the selected item via the supplied listener. The list will have a check mark displayed to
         * the right of the text for the checked item. Clicking on an item in the list will not
         * dismiss the dialog. Clicking on a button will dismiss the dialog.
         *
         * @param items the items to be displayed.
         * @param checkedItem specifies which item is checked. If -1 no items are checked.
         * @param listener notified when an item on the list is clicked. The dialog will not be
         *        dismissed when an item is clicked. It will only be dismissed if clicked on a
         *        button, if no buttons are supplied it's up to the user to dismiss the dialog.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setSingleChoiceItems(CharSequence[] items, int checkedItem, final OnClickListener listener) {
            P.mItems = items;
            P.mOnClickListener = listener;
            P.mCheckedItem = checkedItem;
            P.mIsSingleChoice = true;
            return this;
        }

        /**
         * Set a list of items to be displayed in the dialog as the content, you will be notified of
         * the selected item via the supplied listener. The list will have a check mark displayed to
         * the right of the text for the checked item. Clicking on an item in the list will not
         * dismiss the dialog. Clicking on a button will dismiss the dialog.
         *
         * @param adapter The {@link ListAdapter} to supply the list of items
         * @param checkedItem specifies which item is checked. If -1 no items are checked.
         * @param listener notified when an item on the list is clicked. The dialog will not be
         *        dismissed when an item is clicked. It will only be dismissed if clicked on a
         *        button, if no buttons are supplied it's up to the user to dismiss the dialog.
         *
         * @return This Builder object to allow for chaining of calls to set methods
         */
        public Builder setSingleChoiceItems(ListAdapter adapter, int checkedItem, final OnClickListener listener) {
            P.mAdapter = adapter;
            P.mOnClickListener = listener;
            P.mCheckedItem = checkedItem;
            P.mIsSingleChoice = true;
            return this;
        }

        /**
         * Sets a listener to be invoked when an item in the list is selected.
         *
         * @param listener the listener to be invoked
         * @return this Builder object to allow for chaining of calls to set methods
         * @see AdapterView#setOnItemSelectedListener(android.widget.AdapterView.OnItemSelectedListener)
         */
        public Builder setOnItemSelectedListener(final AdapterView.OnItemSelectedListener listener) {
            P.mOnItemSelectedListener = listener;
            return this;
        }

        /**
         * Set a custom view resource to be the contents of the Dialog. The
         * resource will be inflated, adding all top-level views to the screen.
         *
         * @param layoutResId Resource ID to be inflated.
         * @return this Builder object to allow for chaining of calls to set
         *         methods
         */
        public Builder setView(int layoutResId) {
            P.mView = null;
            P.mViewLayoutResId = layoutResId;
            return this;
        }

        /**
         * Sets a custom view to be the contents of the alert dialog.
         * <p>
         * When using a pre-Holo theme, if the supplied view is an instance of
         * a {@link ListView} then the light background will be used.
         * <p>
         * <strong>Note:</strong> To ensure consistent styling, the custom view
         * should be inflated or constructed using the alert dialog's themed
         * context obtained via {@link #getContext()}.
         *
         * @param view the view to use as the contents of the alert dialog
         * @return this Builder object to allow for chaining of calls to set
         *         methods
         */
        public Builder setView(View view) {
            P.mView = view;
            P.mViewLayoutResId = 0;
            return this;
        }

        /**
         * Sets the alert dialog to use the inverse background, regardless of
         * what the contents is.
         *
         * @param useInverseBackground whether to use the inverse background
         * @return this Builder object to allow for chaining of calls to set methods
         * @deprecated This flag is only used for pre-Material themes. Instead,
         *             specify the window background using on the alert dialog
         *             theme.
         */
        @Deprecated
        public Builder setInverseBackgroundForced(boolean useInverseBackground) {
            return this;
        }

        /**
         * Creates an {@link AlertDialog} with the arguments supplied to this
         * builder.
         * <p>
         * Calling this method does not display the dialog. If no additional
         * processing is needed, {@link #show()} may be called instead to both
         * create and display the dialog.
         */
        public AlertDialog create() {
            // Context has already been wrapped with the appropriate theme.
            final AlertDialog dialog = new AlertDialog(P.mContext, 0, false);
            P.apply(dialog);
            dialog.setCancelable(P.mCancelable);
            if (P.mCancelable) {
                dialog.setCanceledOnTouchOutside(true);
            }
            dialog.setOnCancelListener(P.mOnCancelListener);
            dialog.setOnDismissListener(P.mOnDismissListener);
            if (P.mOnKeyListener != null) {
                dialog.setOnKeyListener(P.mOnKeyListener);
            }
            return dialog;
        }

        /**
         * Creates an {@link AlertDialog} with the arguments supplied to this
         * builder and immediately displays the dialog.
         * <p>
         * Calling this method is functionally identical to:
         * <pre>
         *     AlertDialog dialog = builder.create();
         *     dialog.show();
         * </pre>
         */
        public AlertDialog show() {
            final AlertDialog dialog = create();
            dialog.show();
            return dialog;
        }
    }

    // AlertController.AlertParams
    private static final class Params {
        final Context mContext;
        CharSequence mTitle;
        View mCustomTitleView;
        CharSequence mMessage;
        CharSequence mPositiveButtonText;
        OnClickListener mPositiveButtonListener;
        CharSequence mNegativeButtonText;
        OnClickListener mNegativeButtonListener;
        CharSequence mNeutralButtonText;
        OnClickListener mNeutralButtonListener;
        boolean mCancelable = true;
        OnCancelListener mOnCancelListener;
        OnDismissListener mOnDismissListener;
        OnKeyListener mOnKeyListener;
        CharSequence[] mItems;
        ListAdapter mAdapter;
        OnClickListener mOnClickListener;
        int mViewLayoutResId;
        View mView;
        boolean[] mCheckedItems;
        boolean mIsMultiChoice;
        boolean mIsSingleChoice;
        int mCheckedItem = -1;
        OnMultiChoiceClickListener mOnCheckboxClickListener;
        Cursor mCursor;
        String mLabelColumn;
        String mIsCheckedColumn;
        AdapterView.OnItemSelectedListener mOnItemSelectedListener;

        Params(Context context) {
            mContext = context;
        }

        void apply(AlertDialog dialog) {
            if (mCustomTitleView != null) {
                dialog.setCustomTitle(mCustomTitleView);
            } else if (mTitle != null) {
                dialog.setTitle(mTitle);
            }
            if (mMessage != null) {
                dialog.setMessage(mMessage);
            }
            if (mPositiveButtonText != null) {
                dialog.setButton(BUTTON_POSITIVE, mPositiveButtonText, mPositiveButtonListener);
            }
            if (mNegativeButtonText != null) {
                dialog.setButton(BUTTON_NEGATIVE, mNegativeButtonText, mNegativeButtonListener);
            }
            if (mNeutralButtonText != null) {
                dialog.setButton(BUTTON_NEUTRAL, mNeutralButtonText, mNeutralButtonListener);
            }
            if (mItems != null || mCursor != null || mAdapter != null) {
                createListView(dialog);
            }
            if (mView != null) {
                dialog.setView(mView);
            } else {
                dialog.viewLayout = mViewLayoutResId;
            }
        }

        private void createListView(final AlertDialog dialog) {
            final ListView listView = dialog.new RowList(mContext);
            final TypedArray a = mContext.obtainStyledAttributes(null, R.styleable.AlertDialog, R.attr.alertDialogStyle, 0);
            final int layout;
            if (mIsMultiChoice) {
                layout = a.getResourceId(R.styleable.AlertDialog_multiChoiceItemLayout, R.layout.select_dialog_multichoice);
            } else if (mIsSingleChoice) {
                layout = a.getResourceId(R.styleable.AlertDialog_singleChoiceItemLayout, R.layout.select_dialog_singlechoice);
            } else {
                layout = a.getResourceId(R.styleable.AlertDialog_listItemLayout, R.layout.select_dialog_item);
            }
            a.recycle();

            if (mCursor != null) {
                dialog.adapter = new RowCursorAdapter(mContext, layout, listView);
            } else if (mAdapter != null && !mIsMultiChoice) {
                dialog.adapter = mAdapter;
            } else {
                dialog.adapter = new ArrayAdapter<CharSequence>(mContext, layout, R.id.text1, mItems);
                dialog.rows = mItems;
                dialog.check = mIsMultiChoice ? CHECK_MULTI : mIsSingleChoice ? CHECK_SINGLE : CHECK_NONE;
            }
            dialog.checkedItem = mCheckedItem;

            if (mOnClickListener != null) {
                listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                    @Override
                    public void onItemClick(AdapterView<?> parent, View v, int position, long id) {
                        mOnClickListener.onClick(dialog, position);
                        if (!mIsSingleChoice) {
                            dialog.dismiss();
                        }
                    }
                });
            } else if (mOnCheckboxClickListener != null) {
                listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                    @Override
                    public void onItemClick(AdapterView<?> parent, View v, int position, long id) {
                        if (mCheckedItems != null) {
                            mCheckedItems[position] = listView.isItemChecked(position);
                        }
                        mOnCheckboxClickListener.onClick(dialog, position, listView.isItemChecked(position));
                    }
                });
            }
            if (mOnItemSelectedListener != null) {
                listView.setOnItemSelectedListener(mOnItemSelectedListener);
            }

            if (mIsSingleChoice) {
                listView.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
            } else if (mIsMultiChoice) {
                listView.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
            }
            dialog.list = listView;
            if (mIsMultiChoice && mCursor == null) {
                dialog.checkedItems = mCheckedItems;
            }
        }

        private final class RowCursorAdapter extends CursorAdapter {
            private final int mLayout;
            private final ListView mListView;
            private final int mLabelIndex;
            private final int mIsCheckedIndex;

            RowCursorAdapter(Context context, int layout, ListView listView) {
                super(context, Params.this.mCursor, false);
                mLayout = layout;
                mListView = listView;
                mLabelIndex = mCursor.getColumnIndexOrThrow(mLabelColumn);
                mIsCheckedIndex = mIsMultiChoice ? mCursor.getColumnIndexOrThrow(mIsCheckedColumn) : -1;
            }

            @Override
            public View newView(Context context, Cursor cursor, ViewGroup parent) {
                return LayoutInflater.from(mContext).inflate(mLayout, parent, false);
            }

            @Override
            public void bindView(View view, Context context, Cursor cursor) {
                ((TextView) view.findViewById(R.id.text1)).setText(cursor.getString(mLabelIndex));
                if (mIsMultiChoice) {
                    mListView.setItemChecked(cursor.getPosition(), cursor.getInt(mIsCheckedIndex) == 1);
                }
            }
        }
    }
}
