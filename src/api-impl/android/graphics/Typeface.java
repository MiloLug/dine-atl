// SPDX-License-Identifier: MIT
package android.graphics;

import android.content.res.AssetManager;
import android.graphics.fonts.FontVariationAxis;
import java.io.File;
import java.io.FileDescriptor;
import java.util.HashMap;
import java.util.Map;

/* Three families the gfx slot draws (sans, serif, monospace), one instance per family and style,
 * which every factory returns and every app shares. App fonts from files, assets and builders
 * aren't loaded and fall back to a family (general-todo ATL-133). */
public class Typeface {
	public static final int NORMAL = 0;
	public static final int BOLD = 1;
	public static final int ITALIC = 2;
	public static final int BOLD_ITALIC = 3;

	// enum gfx_font_family (src/slots/gfx.h)
	private static final int FAMILY_SANS = 0;
	private static final int FAMILY_SERIF = 1;
	private static final int FAMILY_MONO = 2;

	private static final int WEIGHT_NORMAL = 400;
	private static final int WEIGHT_BOLD = 700;

	private static final Typeface[][] SHARED = new Typeface[3][4];
	static {
		for (int family = 0; family < 3; family++)
			for (int style = 0; style < 4; style++)
				SHARED[family][style] = new Typeface(family, style, (style & BOLD) != 0 ? WEIGHT_BOLD : WEIGHT_NORMAL);
	}

	public static final Typeface DEFAULT = SHARED[FAMILY_SANS][NORMAL];
	public static final Typeface DEFAULT_BOLD = SHARED[FAMILY_SANS][BOLD];
	public static final Typeface SANS_SERIF = SHARED[FAMILY_SANS][NORMAL];
	public static final Typeface SERIF = SHARED[FAMILY_SERIF][NORMAL];
	public static final Typeface MONOSPACE = SHARED[FAMILY_MONO][NORMAL];

	// AOSP 10's data/fonts/fonts.xml families and aliases, by the family each draws in; an alias's
	// weight is not kept, and other names are the default family, as in AOSP.
	private static final Map<String, Integer> FAMILY_NAMES = new HashMap<>();
	static {
		for (String name : new String[] {"serif", "serif-bold", "times", "times new roman", "palatino",
		                                 "georgia", "baskerville", "goudy", "fantasy", "ITC Stone Serif"})
			FAMILY_NAMES.put(name, FAMILY_SERIF);
		for (String name : new String[] {"monospace", "sans-serif-monospace", "monaco",
		                                 "serif-monospace", "courier", "courier new"})
			FAMILY_NAMES.put(name, FAMILY_MONO);
	}

	/** @hide the family as an enum gfx_font_family value; Paint passes it to its native */
	final int family;
	private final int style;
	private final int weight;

	/** @hide app code may read it; no native typeface stands behind these */
	public long native_instance;

	private Typeface(int family, int style, int weight) {
		this.family = family;
		this.style = style;
		this.weight = weight;
	}

	/** @hide the family as an enum gfx_font_family value */
	public int atlFamily() {
		return family;
	}

	public int getStyle() {
		return style;
	}

	public int getWeight() {
		return weight;
	}

	public final boolean isBold() {
		return (style & BOLD) != 0;
	}

	public final boolean isItalic() {
		return (style & ITALIC) != 0;
	}

	public static Typeface create(String familyName, int style) {
		Integer family = familyName != null ? FAMILY_NAMES.get(familyName) : null;
		return styled(family != null ? family : FAMILY_SANS, style);
	}

	public static Typeface create(Typeface family, int style) {
		return styled(family != null ? family.family : FAMILY_SANS, style);
	}

	public static Typeface create(Typeface family, int weight, boolean italic) {
		if (weight < 0)
			throw new IllegalArgumentException("weight is out of range of [0, 1000] (too low)");
		if (weight > 1000)
			throw new IllegalArgumentException("weight is out of range of [0, 1000] (too high)");
		int base = family != null ? family.family : FAMILY_SANS;
		return SHARED[base][(weight >= 600 ? BOLD : NORMAL) | (italic ? ITALIC : NORMAL)];
	}

	public static Typeface defaultFromStyle(int style) {
		return styled(FAMILY_SANS, style);
	}

	private static Typeface styled(int family, int style) {
		if (style < NORMAL || style > BOLD_ITALIC)
			style = NORMAL;
		return SHARED[family][style];
	}

	public static Typeface createFromAsset(AssetManager mgr, String path) {
		if (path == null)
			throw new NullPointerException();
		return DEFAULT;
	}

	public static Typeface createFromFile(File file) {
		return DEFAULT;
	}

	public static Typeface createFromFile(String path) {
		return DEFAULT;
	}

	/** @hide AOSP 6 and 7's form */
	public static Typeface createFromFamiliesWithDefault(FontFamily[] families) {
		return DEFAULT;
	}

	/** @hide AOSP 8.1 and 10's form */
	public static Typeface createFromFamiliesWithDefault(FontFamily[] families, int weight, int italic) {
		return DEFAULT;
	}

	/* Never loads the font (ATL-133): it builds the fallback family with the weight and slant asked
	 * for, as AOSP's does for a font it can't load, and DEFAULT with no fallback, where AOSP's is null. */
	public static final class Builder {
		private int weight = -1;
		private int italic = -1;
		private String fallbackName;

		public Builder(File path) {}

		public Builder(FileDescriptor fd) {}

		public Builder(String path) {}

		public Builder(AssetManager assetManager, String path) {}

		public Builder setWeight(int weight) {
			this.weight = weight;
			return this;
		}

		public Builder setItalic(boolean italic) {
			this.italic = italic ? 1 : 0;
			return this;
		}

		public Builder setTtcIndex(int ttcIndex) {
			return this;
		}

		public Builder setFontVariationSettings(String variationSettings) {
			return this;
		}

		public Builder setFontVariationSettings(FontVariationAxis[] axes) {
			return this;
		}

		public Builder setFallback(String familyName) {
			fallbackName = familyName;
			return this;
		}

		public Typeface build() {
			Typeface base = create(fallbackName, NORMAL);
			if (weight == -1 && italic == -1)
				return base;
			return create(base, weight != -1 ? weight : base.weight, italic != -1 ? italic == 1 : base.isItalic());
		}
	}
}
