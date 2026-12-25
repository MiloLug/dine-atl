/*
 * Copyright (C) 2006 The Android Open Source Project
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
 * From graphics/java/android/graphics/Region.java at android-security-10.0.0_r75, modified.
 */

package android.graphics;

import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.Pools.SynchronizedPool;

public class Region implements Parcelable {

    private static final int MAX_POOL_SIZE = 10;

    private static final SynchronizedPool<Region> sPool =
            new SynchronizedPool<Region>(MAX_POOL_SIZE);

    /** @hide the struct region */
    public final long region;

    // the native values for these must match up with the enum in SkRegion.h
    public enum Op {
        DIFFERENCE(0),
        INTERSECT(1),
        UNION(2),
        XOR(3),
        REVERSE_DIFFERENCE(4),
        REPLACE(5);

        Op(int nativeInt) {
            this.nativeInt = nativeInt;
        }

        /**
         * @hide
         */
        public final int nativeInt;
    }

    /** Create an empty region
    */
    public Region() {
        region = nativeConstructor();
    }

    /** Return a copy of the specified region
    */
    public Region(@NonNull Region region) {
        this();
        nativeSetRegion(this.region, region.region);
    }

    /** Return a region set to the specified rectangle
    */
    public Region(@NonNull Rect r) {
        this(r.left, r.top, r.right, r.bottom);
    }

    /** Return a region set to the specified rectangle
    */
    public Region(int left, int top, int right, int bottom) {
        region = nativeConstructor();
        nativeSetRect(region, left, top, right, bottom);
    }

    /** Set the region to the empty region
    */
    public void setEmpty() {
        nativeSetRect(region, 0, 0, 0, 0);
    }

    /** Set the region to the specified region.
    */
    public boolean set(@NonNull Region region) {
        nativeSetRegion(this.region, region.region);
        return true;
    }

    /** Set the region to the specified rectangle
    */
    public boolean set(@NonNull Rect r) {
        return nativeSetRect(region, r.left, r.top, r.right, r.bottom);
    }

    /** Set the region to the specified rectangle
    */
    public boolean set(int left, int top, int right, int bottom) {
        return nativeSetRect(region, left, top, right, bottom);
    }

    /**
     * Set the region to the area described by the path and clip.
     * Return true if the resulting region is non-empty. This produces a region
     * that is identical to the pixels that would be drawn by the path
     * (with no antialiasing).
     */
    public boolean setPath(@NonNull Path path, @NonNull Region clip) {
        return setPath(path, clip, path.isInverseFillType());
    }

    /** A null clip is the path's bounds. */
    boolean setPath(Path path, Region clip, boolean inverse) {
        return nativeSetPath(region, path.getNativePath(), clip != null ? clip.region : 0,
                path.getFillType().even_odd, inverse);
    }

    /**
     * Return true if this region is empty
     */
    public boolean isEmpty() {
        return nativeRectCount(region) == 0;
    }

    /**
     * Return true if the region contains a single rectangle
     */
    public boolean isRect() {
        return nativeRectCount(region) == 1;
    }

    /**
     * Return true if the region contains more than one rectangle
     */
    public boolean isComplex() {
        return nativeRectCount(region) > 1;
    }

    /**
     * Return a new Rect set to the bounds of the region. If the region is
     * empty, the Rect will be set to [0, 0, 0, 0]
     */
    @NonNull
    public Rect getBounds() {
        Rect r = new Rect();
        nativeGetBounds(region, r);
        return r;
    }

    /**
     * Set the Rect to the bounds of the region. If the region is empty, the
     * Rect will be set to [0, 0, 0, 0]
     */
    public boolean getBounds(@NonNull Rect r) {
        if (r == null) {
            throw new NullPointerException();
        }
        return nativeGetBounds(region, r);
    }

    /**
     * Return the boundary of the region as a new Path. If the region is empty,
     * the path will also be empty.
     */
    @NonNull
    public Path getBoundaryPath() {
        Path path = new Path();
        getBoundaryPath(path);
        return path;
    }

    /**
     * Set the path to the boundary of the region. If the region is empty, the
     * path will also be empty.
     */
    public boolean getBoundaryPath(@NonNull Path path) {
        int[] rects = atlRects();
        for (int i = 0; i < rects.length; i += 4) {
            path.addRect(rects[i], rects[i + 1], rects[i + 2], rects[i + 3], Path.Direction.CW);
        }
        return rects.length > 0;
    }

    /**
     * Return true if the region contains the specified point
     */
    public boolean contains(int x, int y) {
        return nativeContains(region, x, y);
    }

    /**
     * Return true if the region is a single rectangle (not complex) and it
     * contains the specified rectangle. Returning false is not a guarantee
     * that the rectangle is not contained by this region, but return true is a
     * guarantee that the rectangle is contained by this region.
     */
    public boolean quickContains(@NonNull Rect r) {
        return quickContains(r.left, r.top, r.right, r.bottom);
    }

    /**
     * Return true if the region is a single rectangle (not complex) and it
     * contains the specified rectangle. Returning false is not a guarantee
     * that the rectangle is not contained by this region, but return true is a
     * guarantee that the rectangle is contained by this region.
     */
    public boolean quickContains(int left, int top, int right, int bottom) {
        return isRect() && nativeContainsRect(region, left, top, right, bottom);
    }

    /**
     * Return true if the region is empty, or if the specified rectangle does
     * not intersect the region. Returning false is not a guarantee that they
     * intersect, but returning true is a guarantee that they do not.
     */
    public boolean quickReject(@NonNull Rect r) {
        return quickReject(r.left, r.top, r.right, r.bottom);
    }

    /**
     * Return true if the region is empty, or if the specified rectangle does
     * not intersect the region. Returning false is not a guarantee that they
     * intersect, but returning true is a guarantee that they do not.
     */
    public boolean quickReject(int left, int top, int right, int bottom) {
        return !nativeIntersectsRect(region, left, top, right, bottom);
    }

    /**
     * Return true if the region is empty, or if the specified region does not
     * intersect the region. Returning false is not a guarantee that they
     * intersect, but returning true is a guarantee that they do not.
     */
    public boolean quickReject(Region rgn) {
        return quickReject(rgn.getBounds());
    }

    /**
     * Translate the region by [dx, dy]. If the region is empty, do nothing.
     */
    public void translate(int dx, int dy) {
        translate(dx, dy, null);
    }

    /**
     * Set the dst region to the result of translating this region by [dx, dy].
     * If this region is empty, then dst will be set to empty.
     */
    public void translate(int dx, int dy, Region dst) {
        if (dst == null) {
            dst = this;
        }
        nativeSetRegion(dst.region, region);
        nativeTranslate(dst.region, dx, dy);
    }

    /**
     * Scale the region by the given scale amount. This re-constructs new region by
     * scaling the rects that this region consists of. New rectis are computed by scaling
     * coordinates by float, then rounded by roundf() function to integers. This may results
     * in less internal rects if 0 < scale < 1. Zero and Negative scale result in
     * an empty region. If this region is empty, do nothing.
     *
     * @hide
     */
    public void scale(float scale) {
        scale(scale, null);
    }

    /**
     * Set the dst region to the result of scaling this region by the given scale amount.
     * If this region is empty, then dst will be set to empty.
     * @hide
     */
    public void scale(float scale, Region dst) {
        nativeScale(dst != null ? dst.region : region, region, scale);
    }

    public final boolean union(@NonNull Rect r) {
        return op(r, Op.UNION);
    }

    /**
     * Perform the specified Op on this region and the specified rect. Return
     * true if the result of the op is not empty.
     */
    public boolean op(@NonNull Rect r, @NonNull Op op) {
        return op(this, new Region(r), op);
    }

    /**
     * Perform the specified Op on this region and the specified rect. Return
     * true if the result of the op is not empty.
     */
    public boolean op(int left, int top, int right, int bottom, @NonNull Op op) {
        return op(this, new Region(left, top, right, bottom), op);
    }

    /**
     * Perform the specified Op on this region and the specified region. Return
     * true if the result of the op is not empty.
     */
    public boolean op(@NonNull Region region, @NonNull Op op) {
        return op(this, region, op);
    }

    /**
     * Set this region to the result of performing the Op on the specified rect
     * and region. Return true if the result is not empty.
     */
    public boolean op(@NonNull Rect rect, @NonNull Region region, @NonNull Op op) {
        return op(new Region(rect), region, op);
    }

    /**
     * Set this region to the result of performing the Op on the specified
     * regions. Return true if the result is not empty.
     */
    public boolean op(@NonNull Region region1, @NonNull Region region2, @NonNull Op op) {
        return nativeOp(region, region1.region, region2.region, op.nativeInt);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("Region(");
        int[] rects = atlRects();
        for (int i = 0; i < rects.length; i += 4) {
            sb.append(i == 0 ? "[" : " [").append(rects[i]).append(',').append(rects[i + 1]).append(',')
                    .append(rects[i + 2]).append(',').append(rects[i + 3]).append(']');
        }
        return sb.append(')').toString();
    }

    /**
     * @return An instance from a pool if such or a new one.
     *
     * @hide
     */
    @NonNull
    public static Region obtain() {
        Region region = sPool.acquire();
        return (region != null) ? region : new Region();
    }

    /**
     * @return An instance from a pool if such or a new one.
     *
     * @param other Region to copy values from for initialization.
     *
     * @hide
     */
    @NonNull
    public static Region obtain(@NonNull Region other) {
        Region region = obtain();
        region.set(other);
        return region;
    }

    /**
     * Recycles an instance.
     *
     * @hide
     */
    public void recycle() {
        setEmpty();
        sPool.release(this);
    }

    //////////////////////////////////////////////////////////////////////////

    public static final @android.annotation.NonNull Parcelable.Creator<Region> CREATOR
        = new Parcelable.Creator<Region>() {
            /**
            * Rebuild a Region previously stored with writeToParcel().
             * @param p    Parcel object to read the region from
             * @return a new region created from the data in the parcel
             */
            @Override
            public Region createFromParcel(Parcel p) {
                int[] rects = p.createIntArray();
                Region region = new Region();
                for (int i = 0; i < rects.length; i += 4) {
                    region.op(rects[i], rects[i + 1], rects[i + 2], rects[i + 3], Op.UNION);
                }
                return region;
            }

            @Override
            public Region[] newArray(int size) {
                return new Region[size];
            }
    };

    @Override
    public int describeContents() {
        return 0;
    }

    /**
     * Write the region and its pixels to the parcel. The region can be
     * rebuilt from the parcel by calling CREATOR.createFromParcel().
     * @param p    Parcel object to write the region data into
     */
    @Override
    public void writeToParcel(Parcel p, int flags) {
        p.writeIntArray(atlRects());
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof Region)) {
            return false;
        }
        Region peer = (Region) obj;
        return nativeEquals(region, peer.region);
    }

    @Override
    protected void finalize() throws Throwable {
        try {
            nativeDestructor(region);
        } finally {
            super.finalize();
        }
    }

    /** left, top, right and bottom of each rect, from top to bottom, then from left to right */
    int[] atlRects() {
        return nativeGetRects(region);
    }

    private static native long nativeConstructor();
    private static native void nativeDestructor(long region);
    private static native void nativeSetRegion(long dst, long src);
    private static native boolean nativeSetRect(long region, int left, int top, int right, int bottom);
    private static native boolean nativeSetPath(long region, long path, long clip, boolean even_odd, boolean inverse);
    private static native boolean nativeOp(long dst, long region1, long region2, int op);
    private static native void nativeTranslate(long region, int dx, int dy);
    private static native void nativeScale(long dst, long src, float scale);
    private static native int nativeRectCount(long region);
    private static native int[] nativeGetRects(long region);
    private static native boolean nativeGetBounds(long region, Rect rect);
    private static native boolean nativeContains(long region, int x, int y);
    private static native boolean nativeContainsRect(long region, int left, int top, int right, int bottom);
    private static native boolean nativeIntersectsRect(long region, int left, int top, int right, int bottom);
    private static native boolean nativeEquals(long region1, long region2);
}
