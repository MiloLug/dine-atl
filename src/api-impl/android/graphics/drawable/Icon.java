/* Portions Copyright (C) 2015 The Android Open Source Project, from graphics/java/android/graphics/drawable/Icon.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.graphics.drawable;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PorterDuff;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;

/* Not Parcelable and no content URIs: Bitmap has no parceling, and a file path is the one URI kind
 * (general-todo ATL-296). */
public final class Icon {
	private static final String TAG = "Icon";

	public static final int TYPE_BITMAP = 1;
	public static final int TYPE_RESOURCE = 2;
	public static final int TYPE_DATA = 3;
	public static final int TYPE_URI = 4;
	public static final int TYPE_ADAPTIVE_BITMAP = 5;

	private static final PorterDuff.Mode DEFAULT_TINT_MODE = PorterDuff.Mode.SRC_IN;

	private final int type;
	private ColorStateList tintList;
	private PorterDuff.Mode tintMode = DEFAULT_TINT_MODE;

	// By type: bitmap, data or resources; file path or resource package; resource id or data
	// length; data offset.
	private Object obj1;
	private String string1;
	private int int1;
	private int int2;

	private Icon(int type) {
		this.type = type;
	}

	public int getType() {
		return type;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	/** @hide */
	public Bitmap getBitmap() {
		if (type != TYPE_BITMAP && type != TYPE_ADAPTIVE_BITMAP) {
			throw new IllegalStateException("called getBitmap() on " + this);
		}
		return (Bitmap)obj1;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	/** @hide */
	public int getDataLength() {
		if (type != TYPE_DATA) {
			throw new IllegalStateException("called getDataLength() on " + this);
		}
		return int1;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	/** @hide */
	public int getDataOffset() {
		if (type != TYPE_DATA) {
			throw new IllegalStateException("called getDataOffset() on " + this);
		}
		return int2;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	/** @hide */
	public byte[] getDataBytes() {
		if (type != TYPE_DATA) {
			throw new IllegalStateException("called getDataBytes() on " + this);
		}
		return (byte[])obj1;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	/** @hide */
	public Resources getResources() {
		if (type != TYPE_RESOURCE) {
			throw new IllegalStateException("called getResources() on " + this);
		}
		return (Resources)obj1;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	public String getResPackage() {
		if (type != TYPE_RESOURCE) {
			throw new IllegalStateException("called getResPackage() on " + this);
		}
		return string1;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	public int getResId() {
		if (type != TYPE_RESOURCE) {
			throw new IllegalStateException("called getResId() on " + this);
		}
		return int1;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	private static String typeToString(int x) {
		switch (x) {
			case TYPE_BITMAP: return "BITMAP";
			case TYPE_ADAPTIVE_BITMAP: return "BITMAP_MASKABLE";
			case TYPE_DATA: return "DATA";
			case TYPE_RESOURCE: return "RESOURCE";
			case TYPE_URI: return "URI";
			default: return "UNKNOWN";
		}
	}

	public Drawable loadDrawable(Context context) {
		final Drawable result = loadDrawableInner(context);
		if (result != null && (tintList != null || tintMode != DEFAULT_TINT_MODE)) {
			result.mutate();
			result.setTintList(tintList);
			result.setTintMode(tintMode);
		}
		return result;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	private Drawable loadDrawableInner(Context context) {
		switch (type) {
			case TYPE_BITMAP:
				return new BitmapDrawable(context.getResources(), getBitmap());
			case TYPE_ADAPTIVE_BITMAP:
				return new AdaptiveIconDrawable(null,
				                                new BitmapDrawable(context.getResources(), getBitmap()));
			case TYPE_RESOURCE:
				if (getResources() == null) {
					String resPackage = getResPackage();
					if (resPackage == null || resPackage.isEmpty()) {
						resPackage = context.getPackageName();
					}
					if ("android".equals(resPackage)) {
						obj1 = Resources.getSystem();
					} else {
						final PackageManager pm = context.getPackageManager();
						try {
							obj1 = pm.getResourcesForApplication(resPackage);
						} catch (PackageManager.NameNotFoundException e) {
							Log.e(TAG, String.format("Unable to find pkg=%s for icon %s",
							                         resPackage, this), e);
							break;
						}
					}
				}
				try {
					return getResources().getDrawable(getResId(), context.getTheme());
				} catch (RuntimeException e) {
					Log.e(TAG, String.format("Unable to load resource 0x%08x from pkg=%s",
					                         getResId(),
					                         getResPackage()),
					      e);
				}
				break;
			case TYPE_DATA:
				return new BitmapDrawable(context.getResources(),
				                          BitmapFactory.decodeByteArray(getDataBytes(), getDataOffset(), getDataLength()));
			case TYPE_URI:
				InputStream is = null;
				try {
					is = new FileInputStream(new File(string1));
				} catch (FileNotFoundException e) {
					Log.w(TAG, "Unable to load image from path: " + string1, e);
				}
				if (is != null) {
					return new BitmapDrawable(context.getResources(),
					                          BitmapFactory.decodeStream(is));
				}
				break;
		}
		return null;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	public static Icon createWithResource(Context context, int resId) {
		if (context == null) {
			throw new IllegalArgumentException("Context must not be null.");
		}
		final Icon rep = new Icon(TYPE_RESOURCE);
		rep.int1 = resId;
		rep.string1 = context.getPackageName();
		return rep;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	public static Icon createWithResource(String resPackage, int resId) {
		if (resPackage == null) {
			throw new IllegalArgumentException("Resource package name must not be null.");
		}
		final Icon rep = new Icon(TYPE_RESOURCE);
		rep.int1 = resId;
		rep.string1 = resPackage;
		return rep;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	public static Icon createWithBitmap(Bitmap bits) {
		if (bits == null) {
			throw new IllegalArgumentException("Bitmap must not be null.");
		}
		final Icon rep = new Icon(TYPE_BITMAP);
		rep.obj1 = bits;
		return rep;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	public static Icon createWithAdaptiveBitmap(Bitmap bits) {
		if (bits == null) {
			throw new IllegalArgumentException("Bitmap must not be null.");
		}
		final Icon rep = new Icon(TYPE_ADAPTIVE_BITMAP);
		rep.obj1 = bits;
		return rep;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	public static Icon createWithData(byte[] data, int offset, int length) {
		if (data == null) {
			throw new IllegalArgumentException("Data must not be null.");
		}
		final Icon rep = new Icon(TYPE_DATA);
		rep.obj1 = data;
		rep.int1 = length;
		rep.int2 = offset;
		return rep;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	public static Icon createWithFilePath(String path) {
		if (path == null) {
			throw new IllegalArgumentException("Path must not be null.");
		}
		final Icon rep = new Icon(TYPE_URI);
		rep.string1 = path;
		return rep;
	}

	public Icon setTint(int tint) {
		return setTintList(ColorStateList.valueOf(tint));
	}

	public Icon setTintList(ColorStateList tintList) {
		this.tintList = tintList;
		return this;
	}

	public Icon setTintMode(PorterDuff.Mode mode) {
		tintMode = mode;
		return this;
	}

	/* Copyright (C) 2015 The Android Open Source Project */
	@Override
	public String toString() {
		final StringBuilder sb = new StringBuilder("Icon(typ=").append(typeToString(type));
		switch (type) {
			case TYPE_BITMAP:
			case TYPE_ADAPTIVE_BITMAP:
				sb.append(" size=")
				    .append(getBitmap().getWidth())
				    .append("x")
				    .append(getBitmap().getHeight());
				break;
			case TYPE_RESOURCE:
				sb.append(" pkg=")
				    .append(getResPackage())
				    .append(" id=")
				    .append(String.format("0x%08x", getResId()));
				break;
			case TYPE_DATA:
				sb.append(" len=").append(getDataLength());
				if (getDataOffset() != 0) {
					sb.append(" off=").append(getDataOffset());
				}
				break;
			case TYPE_URI:
				sb.append(" uri=").append(string1);
				break;
		}
		if (tintList != null) {
			sb.append(" tint=");
			String sep = "";
			for (int c : tintList.getColors()) {
				sb.append(String.format("%s0x%08x", sep, c));
				sep = "|";
			}
		}
		if (tintMode != DEFAULT_TINT_MODE)
			sb.append(" mode=").append(tintMode);
		sb.append(")");
		return sb.toString();
	}
}
