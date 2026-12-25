/* SPDX-License-Identifier: MIT */
package android.view;

import android.atl.ATLCanvas;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import java.util.ArrayList;

/**
 * A recording with a transform of its own. The nodes it draws are looked up each time it is drawn, so
 * a change of theirs needs no new recording. gtk build only.
 */
public class RenderNode {
	private static class Recording extends ATLCanvas {
		final ArrayList<RenderNode> children = new ArrayList<RenderNode>();

		Recording(int width, int height) {
			super(native_newRecording(), width, height);
		}

		@Override
		public void drawRenderNode(RenderNode node) {
			if (handle == 0)
				return;
			native_appendChild(handle, children.size());
			children.add(node);
		}

		void free() {
			native_freeRecording(handle);
			handle = 0;
		}
	}

	private Recording recording; // started and not ended

	private long content; // a GskRenderNode with a placeholder per child, 0 for none
	private ArrayList<RenderNode> children = new ArrayList<RenderNode>();

	private long lent; // the GskRenderNode under the properties
	private boolean lent_is_old = true;
	private long version; // of lent
	private long[] child_versions; // that lent was made from

	private int left, top, right, bottom;
	private float alpha = 1;
	private float elevation;
	private float translation_x, translation_y;
	private float rotation, rotation_x, rotation_y;
	private float scale_x = 1, scale_y = 1;
	private float pivot_x, pivot_y;
	private boolean pivot_is_set;
	private float camera_distance = -8; // SkCamera's
	private boolean overlapping_rendering = true;
	private boolean clip_to_bounds = true;
	private boolean clip_to_outline;
	private final Rect outline = new Rect(); // empty: clips nothing
	private float outline_radius;
	private int layer_type;
	private Paint layer_paint;

	public static RenderNode create(String name, View owner) {
		return new RenderNode();
	}

	public DisplayListCanvas start(int width, int height) {
		if (recording != null)
			recording.free();
		recording = new Recording(width, height);
		return recording;
	}

	public void end(DisplayListCanvas canvas) {
		if (canvas == null || canvas != recording)
			throw new IllegalArgumentException("not the canvas of this node's start()");
		long node = native_endRecording(recording.handle);
		recording.handle = 0;
		discardDisplayList();
		content = node;
		children = recording.children;
		recording = null;
	}

	public void discardDisplayList() {
		native_freeNode(content);
		content = 0;
		children = new ArrayList<RenderNode>();
		lent_is_old = true;
	}

	public void destroyDisplayListData() {
		discardDisplayList();
	}

	public boolean isValid() {
		return content != 0;
	}

	/** A GskRenderNode of the content as it shows now, valid until the next change. */
	public long getGskNode() {
		int n = children.size();
		boolean changed = lent_is_old;
		long[] nodes = new long[n];
		long[] versions = new long[n];
		for (int i = 0; i < n; i++) {
			RenderNode child = children.get(i);
			nodes[i] = child.getGskNode();
			versions[i] = child.version;
			changed = changed || versions[i] != child_versions[i];
		}
		if (changed) {
			Matrix matrix = new Matrix();
			getMatrix(matrix);
			matrix.postTranslate(left, top);
			boolean clips_outline = clip_to_outline && !outline.isEmpty();
			long node = native_build(content, nodes, matrix.native_instance, alpha,
			                         clip_to_bounds, right - left, bottom - top,
			                         clips_outline, outline.left, outline.top, outline.right, outline.bottom, outline_radius);
			native_freeNode(lent);
			lent = node;
			version++;
			child_versions = versions;
			lent_is_old = false;
		}
		return lent;
	}

	@Override
	protected void finalize() throws Throwable {
		try {
			if (recording != null)
				recording.free();
			native_freeNode(content);
			native_freeNode(lent);
		} finally {
			super.finalize();
		}
	}

	private boolean set(boolean changed) {
		lent_is_old |= changed;
		return changed;
	}

	/** The transform, without the position. */
	public void getMatrix(Matrix matrix) {
		matrix.setScale(scale_x, scale_y, pivot_x, pivot_y);
		matrix.postRotate(rotation, pivot_x, pivot_y);
		matrix.postTranslate(translation_x, translation_y);
	}

	public void getInverseMatrix(Matrix matrix) {
		getMatrix(matrix);
		matrix.invert(matrix);
	}

	public boolean hasIdentityMatrix() {
		Matrix matrix = new Matrix();
		getMatrix(matrix);
		return matrix.isIdentity();
	}

	private void centerPivot() {
		if (!pivot_is_set) {
			pivot_x = (right - left) / 2f;
			pivot_y = (bottom - top) / 2f;
		}
	}

	public boolean setLeftTopRightBottom(int left, int top, int right, int bottom) {
		boolean changed = left != this.left || top != this.top || right != this.right || bottom != this.bottom;
		this.left = left;
		this.top = top;
		this.right = right;
		this.bottom = bottom;
		centerPivot();
		return set(changed);
	}

	public boolean setLeft(int left) {
		return setLeftTopRightBottom(left, top, right, bottom);
	}

	public boolean setTop(int top) {
		return setLeftTopRightBottom(left, top, right, bottom);
	}

	public boolean setRight(int right) {
		return setLeftTopRightBottom(left, top, right, bottom);
	}

	public boolean setBottom(int bottom) {
		return setLeftTopRightBottom(left, top, right, bottom);
	}

	public boolean offsetLeftAndRight(int offset) {
		return setLeftTopRightBottom(left + offset, top, right + offset, bottom);
	}

	public boolean offsetTopAndBottom(int offset) {
		return setLeftTopRightBottom(left, top + offset, right, bottom + offset);
	}

	public float getAlpha() {
		return alpha;
	}

	public boolean setAlpha(float alpha) {
		alpha = Math.max(0, Math.min(1, alpha));
		boolean changed = alpha != this.alpha;
		this.alpha = alpha;
		return set(changed);
	}

	public float getTranslationX() {
		return translation_x;
	}

	public boolean setTranslationX(float translationX) {
		boolean changed = translationX != translation_x;
		translation_x = translationX;
		return set(changed);
	}

	public float getTranslationY() {
		return translation_y;
	}

	public boolean setTranslationY(float translationY) {
		boolean changed = translationY != translation_y;
		translation_y = translationY;
		return set(changed);
	}

	public float getRotation() {
		return rotation;
	}

	public boolean setRotation(float rotation) {
		boolean changed = rotation != this.rotation;
		this.rotation = rotation;
		return set(changed);
	}

	public float getScaleX() {
		return scale_x;
	}

	public boolean setScaleX(float scaleX) {
		boolean changed = scaleX != scale_x;
		scale_x = scaleX;
		return set(changed);
	}

	public float getScaleY() {
		return scale_y;
	}

	public boolean setScaleY(float scaleY) {
		boolean changed = scaleY != scale_y;
		scale_y = scaleY;
		return set(changed);
	}

	public float getPivotX() {
		return pivot_x;
	}

	public boolean isPivotExplicitlySet() {
		return pivot_is_set;
	}

	// either setter fixes both, as hwui's
	public boolean setPivotX(float pivotX) {
		boolean changed = pivotX != pivot_x || !pivot_is_set;
		pivot_x = pivotX;
		pivot_is_set = true;
		return set(changed);
	}

	public float getPivotY() {
		return pivot_y;
	}

	public boolean setPivotY(float pivotY) {
		boolean changed = pivotY != pivot_y || !pivot_is_set;
		pivot_y = pivotY;
		pivot_is_set = true;
		return set(changed);
	}

	public boolean setClipToBounds(boolean clipToBounds) {
		boolean changed = clipToBounds != clip_to_bounds;
		clip_to_bounds = clipToBounds;
		return set(changed);
	}

	public boolean getClipToOutline() {
		return clip_to_outline;
	}

	public boolean setClipToOutline(boolean clipToOutline) {
		boolean changed = clipToOutline != clip_to_outline;
		clip_to_outline = clipToOutline;
		return set(changed);
	}

	/** Only a rectangle counts, with its radius; a path clips nothing. */
	public boolean setOutline(Outline outline) {
		Rect rect = new Rect();
		float radius = 0;
		if (outline != null && outline.mMode == Outline.MODE_ROUND_RECT) {
			rect.set(outline.mRect);
			radius = Math.max(0, outline.mRadius);
		}
		boolean changed = !rect.equals(this.outline) || radius != outline_radius;
		this.outline.set(rect);
		outline_radius = radius;
		return set(changed);
	}

	public float getElevation() {
		return elevation;
	}

	public boolean setElevation(float elevation) {
		boolean changed = elevation != this.elevation;
		this.elevation = elevation;
		return changed;
	}

	public float getRotationX() {
		return rotation_x;
	}

	public boolean setRotationX(float rotationX) {
		boolean changed = rotationX != rotation_x;
		rotation_x = rotationX;
		return changed;
	}

	public float getRotationY() {
		return rotation_y;
	}

	public boolean setRotationY(float rotationY) {
		boolean changed = rotationY != rotation_y;
		rotation_y = rotationY;
		return changed;
	}

	public float getCameraDistance() {
		return camera_distance;
	}

	public boolean setCameraDistance(float distance) {
		boolean changed = distance != camera_distance;
		camera_distance = distance;
		return changed;
	}

	public boolean hasOverlappingRendering() {
		return overlapping_rendering;
	}

	public boolean setHasOverlappingRendering(boolean hasOverlappingRendering) {
		boolean changed = hasOverlappingRendering != overlapping_rendering;
		overlapping_rendering = hasOverlappingRendering;
		return changed;
	}

	public boolean setLayerType(int layerType) {
		boolean changed = layerType != layer_type;
		layer_type = layerType;
		return changed;
	}

	public boolean setLayerPaint(Paint paint) {
		boolean changed = paint != layer_paint;
		layer_paint = paint;
		return changed;
	}

	private static native long native_newRecording();
	private static native void native_freeRecording(long canvas);
	private static native void native_appendChild(long canvas, int index);
	private static native long native_endRecording(long canvas);
	private static native long native_build(long content, long[] children, long matrix, float alpha,
	                                        boolean clip_bounds, int width, int height,
	                                        boolean clip_outline, int left, int top, int right, int bottom, float radius);
	private static native void native_freeNode(long node);
}
