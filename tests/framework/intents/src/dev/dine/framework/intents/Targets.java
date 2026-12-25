// SPDX-License-Identifier: MIT
package dev.dine.framework.intents;

import android.app.Activity;

/** Activities ResolutionTest resolves; their filters are in the manifest, nothing starts them. */
public final class Targets {
	public static class Link extends Activity {}
	public static class Note extends Activity {}
	public static class Text extends Activity {}
	public static class Image extends Activity {}
}
