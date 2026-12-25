/* SPDX-License-Identifier: MIT */
package android.graphics;

/** Measures nothing yet (general-todo ATL-416): every path has the length 0 and no segments. */
public class PathMeasure {
	public static final int POSITION_MATRIX_FLAG = 0x01;
	public static final int TANGENT_MATRIX_FLAG = 0x02;

	public PathMeasure() {
	}

	public PathMeasure(Path path, boolean forceClosed) {
	}

	public void setPath(Path path, boolean forceClosed) {
	}

	public float getLength() {
		return 0;
	}

	public boolean getPosTan(float distance, float[] pos, float[] tan) {
		if (pos != null && pos.length < 2 || tan != null && tan.length < 2)
			throw new ArrayIndexOutOfBoundsException();
		return false;
	}

	public boolean getMatrix(float distance, Matrix matrix, int flags) {
		return false;
	}

	public boolean getSegment(float startD, float stopD, Path dst, boolean startWithMoveTo) {
		return false;
	}

	public boolean isClosed() {
		return false;
	}

	public boolean nextContour() {
		return false;
	}
}
