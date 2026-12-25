/* SPDX-License-Identifier: MIT */
package android.graphics;

/** The API without the 3D transform (general-todo ATL-416): the camera's matrix stays the identity. */
public class Camera {
	private float location_x, location_y;
	private float location_z = -8; // AOSP's default, in inches of 72 pixels

	public void save() {
	}

	public void restore() {
	}

	public void translate(float x, float y, float z) {
	}

	public void rotateX(float deg) {
	}

	public void rotateY(float deg) {
	}

	public void rotateZ(float deg) {
	}

	public void rotate(float x, float y, float z) {
	}

	public float getLocationX() {
		return location_x;
	}

	public float getLocationY() {
		return location_y;
	}

	public float getLocationZ() {
		return location_z;
	}

	public void setLocation(float x, float y, float z) {
		location_x = x;
		location_y = y;
		location_z = z;
	}

	public void getMatrix(Matrix matrix) {
		matrix.reset();
	}

	public void applyToCanvas(Canvas canvas) {
	}
}
