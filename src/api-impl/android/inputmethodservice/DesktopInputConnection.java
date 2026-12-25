// SPDX-License-Identifier: MIT
package android.inputmethodservice;

import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.CompletionInfo;
import android.view.inputmethod.CorrectionInfo;
import android.view.inputmethod.EditorInfo;

import java.nio.charset.StandardCharsets;

/** The text field of another program that has the compositor's focus. */
final class DesktopInputConnection extends BaseInputConnection {
	// a Wayland message holds 4000 bytes of text, a char at most 3
	private static final int MAX_CHARS = 1300;

	// what the field told, with our edits since; text null: it doesn't tell
	private StringBuilder text;
	private int cursor;
	private int anchor;
	private String composing = "";
	private int composingCursor;

	DesktopInputConnection() {
		super(null, false);
	}

	/** Another text field, or none: the compositor has dropped the preedit. */
	void dropComposing() {
		composing = "";
		composingCursor = 0;
	}

	/** The offsets are bytes of UTF-8. */
	void setSurroundingText(byte[] utf8, int cursor, int anchor) {
		if (utf8 == null) {
			text = null;
			this.cursor = this.anchor = 0;
			return;
		}
		text = new StringBuilder(new String(utf8, StandardCharsets.UTF_8));
		this.cursor = chars(utf8, cursor);
		this.anchor = chars(utf8, anchor);
	}

	private static int chars(byte[] utf8, int bytes) {
		return new String(utf8, 0, Math.min(bytes, utf8.length), StandardCharsets.UTF_8).length();
	}

	private static byte[] utf8(CharSequence s) {
		return s.toString().getBytes(StandardCharsets.UTF_8);
	}

	EditorInfo editorInfo() {
		EditorInfo info = new EditorInfo();
		info.inputType = InputType.TYPE_CLASS_TEXT;
		if (text != null) {
			info.initialSelStart = Math.min(cursor, anchor);
			info.initialSelEnd = Math.max(cursor, anchor);
		}
		return info;
	}

	// a commit drops the preedit unless it is set again
	private void send(String commit, int before, int after) {
		byte[] preedit = composing.isEmpty() ? null : utf8(composing);
		InputMethodService.nativeSend(commit.isEmpty() ? null : utf8(commit), preedit,
		                              utf8(composing.substring(0, composingCursor)).length, before, after);
	}

	private void insert(CharSequence inserted) {
		if (text == null)
			return;
		int start = Math.min(cursor, anchor);
		text.replace(start, Math.max(cursor, anchor), inserted.toString());
		cursor = anchor = start + inserted.length();
	}

	@Override
	public boolean commitText(CharSequence committed, int newCursorPosition) {
		dropComposing();
		String rest = committed.toString();
		do {
			int end = Math.min(rest.length(), MAX_CHARS);
			if (end < rest.length() && Character.isLowSurrogate(rest.charAt(end)))
				end--;
			send(rest.substring(0, end), 0, 0);
			rest = rest.substring(end);
		} while (!rest.isEmpty());
		insert(committed);
		return true;
	}

	@Override
	public boolean commitCompletion(CompletionInfo completion) {
		return commitText(completion.getText(), 1);
	}

	// only tells of a correction that commitText made
	@Override
	public boolean commitCorrection(CorrectionInfo correction) {
		return true;
	}

	@Override
	public boolean setComposingText(CharSequence composed, int newCursorPosition) {
		composing = composed.length() <= MAX_CHARS ? composed.toString() : composed.subSequence(0, MAX_CHARS).toString();
		composingCursor = newCursorPosition > 0 ? composing.length() : 0;
		if (text != null && cursor != anchor)
			insert(""); // a preedit replaces the selection
		send("", 0, 0);
		return true;
	}

	/** The protocol can only turn text around the cursor into a preedit, by a deletion. */
	@Override
	public boolean setComposingRegion(int start, int end) {
		finishComposingText();
		int from = Math.min(start, end);
		int to = Math.max(start, end);
		if (text == null || from == to || cursor != anchor || from < 0 || from > cursor || to < cursor || to > text.length()
		    || to - from > MAX_CHARS)
			return true;
		composing = text.substring(from, to);
		composingCursor = cursor - from;
		send("", utf8(text.substring(from, cursor)).length, utf8(text.substring(cursor, to)).length);
		text.delete(from, to);
		cursor = anchor = from;
		return true;
	}

	@Override
	public boolean finishComposingText() {
		return composing.isEmpty() || commitText(composing, 1);
	}

	@Override
	public boolean deleteSurroundingText(int beforeLength, int afterLength) {
		if (text == null) {
			for (int i = 0; i < beforeLength; i++)
				pressKey(KeyEvent.KEYCODE_DEL, 0);
			for (int i = 0; i < afterLength; i++)
				pressKey(KeyEvent.KEYCODE_FORWARD_DEL, 0);
			return true;
		}
		// a selection stays, so only the side at the cursor can go
		int from = cursor > anchor ? cursor : Math.max(cursor - Math.max(beforeLength, 0), 0);
		int to = cursor < anchor ? cursor : Math.min(cursor + Math.max(afterLength, 0), text.length());
		if (from > 0 && from < cursor && Character.isLowSurrogate(text.charAt(from)))
			from--;
		if (to > cursor && to < text.length() && Character.isLowSurrogate(text.charAt(to)))
			to++;
		if (from == to)
			return true;
		send("", utf8(text.substring(from, cursor)).length, utf8(text.substring(cursor, to)).length);
		text.delete(from, to);
		if (anchor >= cursor)
			anchor -= cursor - from;
		cursor = from;
		return true;
	}

	/** The protocol has no cursor request: the arrow keys move it, and select nothing. */
	@Override
	public boolean setSelection(int start, int end) {
		if (text == null || start != end || start < 0 || start > text.length())
			return true;
		if (cursor != anchor) { // the first arrow only goes to the selection's edge
			boolean left = start <= Math.min(cursor, anchor);
			if (!pressKey(left ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT, 0))
				return true;
			cursor = anchor = left ? Math.min(cursor, anchor) : Math.max(cursor, anchor);
		}
		int steps = text.codePointCount(Math.min(cursor, start), Math.max(cursor, start));
		for (int i = 0; i < steps; i++)
			if (!pressKey(start < cursor ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT, 0))
				return true;
		cursor = anchor = start;
		return true;
	}

	private static boolean pressKey(int keyCode, int metaState) {
		return InputMethodService.nativeSendKey(keyCode, metaState, true)
		    && InputMethodService.nativeSendKey(keyCode, metaState, false);
	}

	@Override
	public boolean performEditorAction(int actionCode) {
		pressKey(KeyEvent.KEYCODE_ENTER, 0);
		return true;
	}

	@Override
	public boolean sendKeyEvent(KeyEvent event) {
		int keyCode = event.getKeyCode();
		if (event.getAction() == KeyEvent.ACTION_MULTIPLE) {
			if (keyCode == KeyEvent.KEYCODE_UNKNOWN && event.getCharacters() != null)
				return commitText(event.getCharacters(), 1);
			for (int i = 0; i < event.getRepeatCount(); i++)
				pressKey(keyCode, event.getMetaState());
			return true;
		}
		boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
		if (InputMethodService.nativeSendKey(keyCode, event.getMetaState(), down)) {
			if (down && keyCode == KeyEvent.KEYCODE_DEL)
				deleted();
		} else if (down && keyCode == KeyEvent.KEYCODE_DEL) {
			if (text != null)
				deleteSurroundingText(1, 0);
		} else if (down) {
			int character = keyCode == KeyEvent.KEYCODE_ENTER ? '\n' : event.getUnicodeChar();
			if (character > 0) // negative: a dead key's accent
				commitText(new String(Character.toChars(character)), 1);
		}
		return true;
	}

	// what the field does on a backspace
	private void deleted() {
		if (text == null)
			return;
		if (cursor != anchor)
			insert("");
		else if (cursor > 0) {
			int from = text.offsetByCodePoints(cursor, -1);
			text.delete(from, cursor);
			cursor = anchor = from;
		}
	}

	@Override
	public CharSequence getTextBeforeCursor(int length, int flags) {
		if (text == null)
			return composing.isEmpty() ? null : tail(composing.substring(0, composingCursor), length);
		return tail(text.substring(0, Math.min(cursor, anchor)) + composing.substring(0, composingCursor), length);
	}

	private static String tail(String s, int length) {
		return s.substring(Math.max(s.length() - length, 0));
	}

	@Override
	public CharSequence getTextAfterCursor(int length, int flags) {
		if (text == null)
			return null;
		String after = composing.substring(composingCursor) + text.substring(Math.max(cursor, anchor));
		return after.substring(0, Math.min(length, after.length()));
	}

	@Override
	public CharSequence getSelectedText(int flags) {
		return text == null || cursor == anchor ? null : text.substring(Math.min(cursor, anchor), Math.max(cursor, anchor));
	}

	@Override
	public int getCursorCapsMode(int reqModes) {
		CharSequence before = getTextBeforeCursor(Integer.MAX_VALUE, 0);
		return before == null ? 0 : TextUtils.getCapsMode(before, before.length(), reqModes);
	}

	@Override
	public boolean clearMetaKeyStates(int states) {
		return true;
	}

	@Override
	public boolean performContextMenuAction(int id) {
		return true;
	}

	@Override
	public boolean performPrivateCommand(String action, Bundle data) {
		return true;
	}

	@Override
	public boolean beginBatchEdit() {
		return true;
	}

	@Override
	public boolean endBatchEdit() {
		return true;
	}
}
