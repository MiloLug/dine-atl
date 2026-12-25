// SPDX-License-Identifier: MIT

package android.view;

import android.os.SystemClock;

import java.util.ArrayList;

/** What the keys of a US keyboard type. It serves every device: no key map files are here. */
final class ATLKeyMap {
	private static final int NOT_TYPING = KeyEvent.META_CTRL_MASK | KeyEvent.META_ALT_MASK | KeyEvent.META_META_MASK;
	private static final String PHONE_KEYS = "22233344455566677778889999"; // the digit of each letter
	private static final String SHIFTED_DIGITS = ")!@#$%^&*(";

	// a key's code, its character and the one with shift
	private static final int[] SYMBOLS = {
		KeyEvent.KEYCODE_COMMA, ',', '<',
		KeyEvent.KEYCODE_PERIOD, '.', '>',
		KeyEvent.KEYCODE_SLASH, '/', '?',
		KeyEvent.KEYCODE_GRAVE, '`', '~',
		KeyEvent.KEYCODE_MINUS, '-', '_',
		KeyEvent.KEYCODE_EQUALS, '=', '+',
		KeyEvent.KEYCODE_LEFT_BRACKET, '[', '{',
		KeyEvent.KEYCODE_RIGHT_BRACKET, ']', '}',
		KeyEvent.KEYCODE_BACKSLASH, '\\', '|',
		KeyEvent.KEYCODE_SEMICOLON, ';', ':',
		KeyEvent.KEYCODE_APOSTROPHE, '\'', '"',
		KeyEvent.KEYCODE_SPACE, ' ', ' ',
		KeyEvent.KEYCODE_TAB, '\t', '\t',
		KeyEvent.KEYCODE_ENTER, '\n', '\n',
		KeyEvent.KEYCODE_AT, '@', '@',
		KeyEvent.KEYCODE_STAR, '*', '*',
		KeyEvent.KEYCODE_POUND, '#', '#',
		KeyEvent.KEYCODE_PLUS, '+', '+',
		KeyEvent.KEYCODE_NUMPAD_DIVIDE, '/', '/',
		KeyEvent.KEYCODE_NUMPAD_MULTIPLY, '*', '*',
		KeyEvent.KEYCODE_NUMPAD_SUBTRACT, '-', '-',
		KeyEvent.KEYCODE_NUMPAD_ADD, '+', '+',
		KeyEvent.KEYCODE_NUMPAD_COMMA, ',', ',',
		KeyEvent.KEYCODE_NUMPAD_EQUALS, '=', '=',
		KeyEvent.KEYCODE_NUMPAD_LEFT_PAREN, '(', '(',
		KeyEvent.KEYCODE_NUMPAD_RIGHT_PAREN, ')', ')',
		KeyEvent.KEYCODE_NUMPAD_ENTER, '\n', '\n',
	};

	private ATLKeyMap() {
	}

	private static boolean isLetter(int code) {
		return code >= KeyEvent.KEYCODE_A && code <= KeyEvent.KEYCODE_Z;
	}

	private static boolean isNumpadDigit(int code) {
		return code >= KeyEvent.KEYCODE_NUMPAD_0 && code <= KeyEvent.KEYCODE_NUMPAD_9;
	}

	private static char typed(int code, boolean shift) {
		if (isLetter(code))
			return (char)((shift ? 'A' : 'a') + code - KeyEvent.KEYCODE_A);
		if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) {
			int digit = code - KeyEvent.KEYCODE_0;
			return shift ? SHIFTED_DIGITS.charAt(digit) : (char)('0' + digit);
		}
		for (int i = 0; i < SYMBOLS.length; i += 3) {
			if (SYMBOLS[i] == code)
				return (char)SYMBOLS[shift ? i + 2 : i + 1];
		}
		return 0;
	}

	/** Returns the character of a key with modifiers, 0 for none. */
	static char character(int code, int meta) {
		if ((meta & NOT_TYPING) != 0)
			return 0;
		if (isNumpadDigit(code) || code == KeyEvent.KEYCODE_NUMPAD_DOT)
			return (meta & KeyEvent.META_NUM_LOCK_ON) != 0 ? label(code) : 0;
		boolean shift = (meta & KeyEvent.META_SHIFT_MASK) != 0;
		if (isLetter(code) && (meta & KeyEvent.META_CAPS_LOCK_ON) != 0)
			shift = !shift;
		return typed(code, shift);
	}

	/** Returns what is printed on the key, 0 for a key that types nothing. */
	static char label(int code) {
		if (isNumpadDigit(code))
			return (char)('0' + code - KeyEvent.KEYCODE_NUMPAD_0);
		if (code == KeyEvent.KEYCODE_NUMPAD_DOT)
			return '.';
		return typed(code, isLetter(code));
	}

	/** Returns the digit or symbol that the key stands for on a phone's keypad, 0 for none. */
	static char number(int code) {
		if (isLetter(code))
			return PHONE_KEYS.charAt(code - KeyEvent.KEYCODE_A);
		char label = label(code);
		return label >= '0' && label <= '9' || label == '*' || label == '#' || label == '+' ? label : 0;
	}

	/** Returns the one of chars that the key types with the modifiers, else the first that it can type at all. */
	static char match(int code, char[] chars, int meta) {
		char exact = character(code, meta);
		char any = 0;
		for (char c : chars) {
			if (c == 0)
				continue;
			if (c == exact)
				return c;
			if (any == 0 && (c == typed(code, false) || c == typed(code, true) || c == label(code)))
				any = c;
		}
		return any;
	}

	private static int keyFor(char c, boolean shift) {
		if (c == 0)
			return 0;
		for (int code = KeyEvent.KEYCODE_0; code <= KeyEvent.getMaxKeyCode(); code++) {
			if (typed(code, shift) == c)
				return code;
		}
		return 0;
	}

	/** Returns the key presses that type the text, or null when a character has no key. */
	static KeyEvent[] events(char[] chars, int device_id) {
		ArrayList<KeyEvent> events = new ArrayList<>();
		long now = SystemClock.uptimeMillis();
		for (char c : chars) {
			int meta = 0;
			int code = keyFor(c, false);
			if (code == 0) {
				code = keyFor(c, true);
				meta = KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON;
			}
			if (code == 0)
				return null;
			if (meta != 0)
				events.add(event(now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, meta, device_id));
			events.add(event(now, KeyEvent.ACTION_DOWN, code, meta, device_id));
			events.add(event(now, KeyEvent.ACTION_UP, code, meta, device_id));
			if (meta != 0)
				events.add(event(now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0, device_id));
		}
		return events.toArray(new KeyEvent[0]);
	}

	private static KeyEvent event(long time, int action, int code, int meta, int device_id) {
		return new KeyEvent(time, time, action, code, 0, meta, device_id, 0, 0, InputDevice.SOURCE_KEYBOARD);
	}
}
