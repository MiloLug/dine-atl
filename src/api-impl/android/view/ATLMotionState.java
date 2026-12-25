// SPDX-License-Identifier: MIT

package android.view;

import android.graphics.Matrix;
import android.os.Parcel;
import android.view.MotionEvent.PointerCoords;
import android.view.MotionEvent.PointerProperties;

/**
 * The data of a {@link MotionEvent}, which AOSP keeps in native code. The samples lie oldest first, each with one entry
 * for each pointer; the last one is the event's own. Offsets and transforms move x and y and leave the raw values.
 */
final class ATLMotionState {
	private static final int HISTORY_CURRENT = -0x80000000;

	private int device_id, source, display_id, action, action_button, flags, edge_flags, meta_state, button_state, classification;
	private float x_precision, y_precision;
	private long down_time;
	private int pointers;
	private PointerProperties[] properties = PointerProperties.createArray(1);
	private int samples;
	private long[] times = new long[1];
	private PointerCoords[] coords = PointerCoords.createArray(1);
	private float[] raw = new float[2]; // x and y for each entry of coords

	private void reserve(int pointer_count, int sample_count) {
		if (properties.length < pointer_count) {
			PointerProperties[] grown = PointerProperties.createArray(pointer_count);
			System.arraycopy(properties, 0, grown, 0, properties.length);
			properties = grown;
		}
		if (times.length < sample_count)
			times = java.util.Arrays.copyOf(times, sample_count * 2);
		int entries = pointer_count * sample_count;
		if (coords.length < entries) {
			PointerCoords[] grown = new PointerCoords[entries * 2];
			System.arraycopy(coords, 0, grown, 0, coords.length);
			for (int i = coords.length; i < grown.length; i++)
				grown[i] = new PointerCoords();
			coords = grown;
			raw = java.util.Arrays.copyOf(raw, grown.length * 2);
		}
	}

	private void checkPointer(int index) {
		if (index < 0 || index >= pointers)
			throw new IllegalArgumentException("pointerIndex out of range");
	}

	private int sample(int history_pos) {
		if (history_pos == HISTORY_CURRENT)
			return samples - 1;
		if (history_pos < 0 || history_pos >= samples - 1)
			throw new IllegalArgumentException("historyPos out of range");
		return history_pos;
	}

	private int entry(int index, int history_pos) {
		checkPointer(index);
		return sample(history_pos) * pointers + index;
	}

	/** An event with one sample whose raw values are its x and y. */
	void initialize(int device_id, int source, int display_id, int action, int flags, int edge_flags, int meta_state,
	                int button_state, int classification, float x_precision, float y_precision, long down_time,
	                long event_time, int pointer_count, PointerProperties[] pointer_properties, PointerCoords[] pointer_coords) {
		if (pointer_count < 1)
			throw new IllegalArgumentException("pointerCount must be at least 1");
		if (pointer_properties == null || pointer_properties.length < pointer_count)
			throw new IllegalArgumentException("pointerProperties array must be large enough to hold all pointers");
		if (pointer_coords == null || pointer_coords.length < pointer_count)
			throw new IllegalArgumentException("pointerCoords array must be large enough to hold all pointers");
		reserve(pointer_count, 1);
		this.device_id = device_id;
		this.source = source;
		this.display_id = display_id;
		this.action = action;
		this.action_button = 0;
		this.flags = flags;
		this.edge_flags = edge_flags;
		this.meta_state = meta_state;
		this.button_state = button_state;
		this.classification = classification;
		this.x_precision = x_precision;
		this.y_precision = y_precision;
		this.down_time = down_time;
		pointers = pointer_count;
		samples = 1;
		times[0] = event_time;
		for (int i = 0; i < pointer_count; i++) {
			properties[i].copyFrom(pointer_properties[i]);
			coords[i].copyFrom(pointer_coords[i]);
			raw[i * 2] = pointer_coords[i].x;
			raw[i * 2 + 1] = pointer_coords[i].y;
		}
	}

	/** An event of the toolkit: positions holds x, y, raw x and raw y for each id. */
	void initializeFromToolkit(int source, int action, long down_time, long event_time, int[] ids, float[] positions, float pressure) {
		reserve(ids.length, 1);
		this.source = source;
		this.action = action;
		x_precision = y_precision = 1;
		this.down_time = down_time;
		pointers = ids.length;
		samples = 1;
		times[0] = event_time;
		for (int i = 0; i < ids.length; i++) {
			properties[i].id = ids[i];
			properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
			coords[i].x = positions[i * 4];
			coords[i].y = positions[i * 4 + 1];
			coords[i].pressure = coords[i].size = pressure;
			raw[i * 2] = positions[i * 4 + 2];
			raw[i * 2 + 1] = positions[i * 4 + 3];
		}
	}

	void setAxisValue(int axis, int pointer_index, float value) {
		coords[entry(pointer_index, HISTORY_CURRENT)].setAxisValue(axis, value);
	}

	private void copyHeader(ATLMotionState other) {
		device_id = other.device_id;
		source = other.source;
		display_id = other.display_id;
		action = other.action;
		action_button = other.action_button;
		flags = other.flags;
		edge_flags = other.edge_flags;
		meta_state = other.meta_state;
		button_state = other.button_state;
		classification = other.classification;
		x_precision = other.x_precision;
		y_precision = other.y_precision;
		down_time = other.down_time;
	}

	private void copyEntry(int to, ATLMotionState other, int from) {
		coords[to].copyFrom(other.coords[from]);
		raw[to * 2] = other.raw[from * 2];
		raw[to * 2 + 1] = other.raw[from * 2 + 1];
	}

	void copyFrom(ATLMotionState other, boolean keep_history) {
		int first = keep_history ? 0 : other.samples - 1;
		reserve(other.pointers, other.samples - first);
		copyHeader(other);
		pointers = other.pointers;
		samples = other.samples - first;
		for (int i = 0; i < pointers; i++)
			properties[i].copyFrom(other.properties[i]);
		for (int s = 0; s < samples; s++) {
			times[s] = other.times[first + s];
			for (int i = 0; i < pointers; i++)
				copyEntry(s * pointers + i, other, (first + s) * pointers + i);
		}
	}

	/** Copies the pointers whose indices the first count entries of map name, with their history. */
	void copyPointers(ATLMotionState other, int[] map, int count, int new_action) {
		reserve(count, other.samples);
		copyHeader(other);
		action = new_action;
		pointers = count;
		samples = other.samples;
		for (int i = 0; i < count; i++)
			properties[i].copyFrom(other.properties[map[i]]);
		for (int s = 0; s < samples; s++) {
			times[s] = other.times[s];
			for (int i = 0; i < count; i++)
				copyEntry(s * count + i, other, s * other.pointers + map[i]);
		}
	}

	void clamp(float left, float top, float right, float bottom) {
		for (int i = 0; i < pointers * samples; i++) {
			coords[i].x = Math.max(left, Math.min(coords[i].x, right));
			coords[i].y = Math.max(top, Math.min(coords[i].y, bottom));
		}
	}

	void addBatch(long event_time, PointerCoords[] pointer_coords, int meta_state) {
		if (pointer_coords == null || pointer_coords.length < pointers)
			throw new IllegalArgumentException("pointerCoords array must be large enough to hold all pointers");
		reserve(pointers, samples + 1);
		int last = (samples - 1) * pointers;
		int added = samples * pointers;
		times[samples++] = event_time;
		for (int i = 0; i < pointers; i++) {
			coords[added + i].copyFrom(pointer_coords[i]);
			raw[(added + i) * 2] = pointer_coords[i].x - coords[last + i].x + raw[(last + i) * 2];
			raw[(added + i) * 2 + 1] = pointer_coords[i].y - coords[last + i].y + raw[(last + i) * 2 + 1];
		}
		this.meta_state |= meta_state;
	}

	void getPointerCoords(int index, int history_pos, PointerCoords out) {
		out.copyFrom(coords[entry(index, history_pos)]);
	}

	void getPointerProperties(int index, PointerProperties out) {
		checkPointer(index);
		out.copyFrom(properties[index]);
	}

	int getPointerId(int index) {
		checkPointer(index);
		return properties[index].id;
	}

	int getToolType(int index) {
		checkPointer(index);
		return properties[index].toolType;
	}

	int findPointerIndex(int id) {
		for (int i = 0; i < pointers; i++) {
			if (properties[i].id == id)
				return i;
		}
		return -1;
	}

	long getEventTimeNanos(int history_pos) {
		return times[sample(history_pos)];
	}

	float getAxisValue(int axis, int index, int history_pos) {
		return coords[entry(index, history_pos)].getAxisValue(axis);
	}

	float getRawAxisValue(int axis, int index, int history_pos) {
		int entry = entry(index, history_pos);
		return axis == MotionEvent.AXIS_X ? raw[entry * 2] : axis == MotionEvent.AXIS_Y ? raw[entry * 2 + 1] : coords[entry].getAxisValue(axis);
	}

	int getDeviceId() {
		return device_id;
	}

	int getSource() {
		return source;
	}

	void setSource(int source) {
		this.source = source;
	}

	int getDisplayId() {
		return display_id;
	}

	void setDisplayId(int display_id) {
		this.display_id = display_id;
	}

	int getAction() {
		return action;
	}

	void setAction(int action) {
		this.action = action;
	}

	boolean isTouchEvent() {
		if ((source & InputDevice.SOURCE_CLASS_POINTER) == 0)
			return false;
		switch (action & MotionEvent.ACTION_MASK) {
			case MotionEvent.ACTION_DOWN:
			case MotionEvent.ACTION_MOVE:
			case MotionEvent.ACTION_UP:
			case MotionEvent.ACTION_POINTER_DOWN:
			case MotionEvent.ACTION_POINTER_UP:
			case MotionEvent.ACTION_CANCEL:
			case MotionEvent.ACTION_OUTSIDE:
				return true;
			default:
				return false;
		}
	}

	int getFlags() {
		return flags;
	}

	void setFlags(int flags) {
		this.flags = flags;
	}

	int getEdgeFlags() {
		return edge_flags;
	}

	void setEdgeFlags(int edge_flags) {
		this.edge_flags = edge_flags;
	}

	int getMetaState() {
		return meta_state;
	}

	int getButtonState() {
		return button_state;
	}

	void setButtonState(int button_state) {
		this.button_state = button_state;
	}

	int getClassification() {
		return classification;
	}

	int getActionButton() {
		return action_button;
	}

	void setActionButton(int action_button) {
		this.action_button = action_button;
	}

	float getXPrecision() {
		return x_precision;
	}

	float getYPrecision() {
		return y_precision;
	}

	long getDownTimeNanos() {
		return down_time;
	}

	void setDownTimeNanos(long down_time) {
		this.down_time = down_time;
	}

	int getPointerCount() {
		return pointers;
	}

	int getHistorySize() {
		return samples - 1;
	}

	void offsetLocation(float dx, float dy) {
		for (int i = 0; i < pointers * samples; i++) {
			coords[i].x += dx;
			coords[i].y += dy;
		}
	}

	void scale(float scale) {
		for (int i = 0; i < pointers * samples; i++) {
			PointerCoords c = coords[i];
			c.x *= scale;
			c.y *= scale;
			c.touchMajor *= scale;
			c.touchMinor *= scale;
			c.toolMajor *= scale;
			c.toolMinor *= scale;
			raw[i * 2] *= scale;
			raw[i * 2 + 1] *= scale;
		}
		x_precision *= scale;
		y_precision *= scale;
	}

	void transform(Matrix matrix) {
		float[] point = new float[2];
		for (int i = 0; i < pointers * samples; i++) {
			PointerCoords c = coords[i];
			point[0] = c.x;
			point[1] = c.y;
			matrix.mapPoints(point);
			c.x = point[0];
			c.y = point[1];
			// clockwise from up, and an axis has no direction: the result stays within a quarter turn of up
			point[0] = (float)Math.sin(c.orientation);
			point[1] = (float)-Math.cos(c.orientation);
			matrix.mapVectors(point);
			double angle = Math.atan2(point[0], -point[1]);
			if (angle < -Math.PI / 2)
				angle += Math.PI;
			else if (angle > Math.PI / 2)
				angle -= Math.PI;
			c.orientation = (float)angle;
		}
	}

	private static void writeCoords(PointerCoords c, Parcel out) {
		int set = 0;
		for (int axis = 0; axis <= MotionEvent.AXIS_GENERIC_16; axis++)
			set += c.getAxisValue(axis) != 0 ? 1 : 0;
		out.writeInt(set);
		for (int axis = 0; axis <= MotionEvent.AXIS_GENERIC_16; axis++) {
			float value = c.getAxisValue(axis);
			if (value != 0) {
				out.writeInt(axis);
				out.writeFloat(value);
			}
		}
	}

	private static void readCoords(PointerCoords c, Parcel in) {
		c.clear();
		for (int set = in.readInt(); set > 0; set--)
			c.setAxisValue(in.readInt(), in.readFloat());
	}

	void writeToParcel(Parcel out) {
		out.writeInt(pointers);
		out.writeInt(samples);
		for (int value : new int[] {device_id, source, display_id, action, action_button, flags, edge_flags, meta_state,
		                            button_state, classification})
			out.writeInt(value);
		out.writeFloat(x_precision);
		out.writeFloat(y_precision);
		out.writeLong(down_time);
		for (int i = 0; i < pointers; i++) {
			out.writeInt(properties[i].id);
			out.writeInt(properties[i].toolType);
		}
		for (int s = 0; s < samples; s++)
			out.writeLong(times[s]);
		for (int i = 0; i < pointers * samples; i++) {
			writeCoords(coords[i], out);
			out.writeFloat(raw[i * 2]);
			out.writeFloat(raw[i * 2 + 1]);
		}
	}

	void readFromParcel(Parcel in) {
		int pointer_count = in.readInt();
		int sample_count = in.readInt();
		reserve(pointer_count, sample_count);
		pointers = pointer_count;
		samples = sample_count;
		device_id = in.readInt();
		source = in.readInt();
		display_id = in.readInt();
		action = in.readInt();
		action_button = in.readInt();
		flags = in.readInt();
		edge_flags = in.readInt();
		meta_state = in.readInt();
		button_state = in.readInt();
		classification = in.readInt();
		x_precision = in.readFloat();
		y_precision = in.readFloat();
		down_time = in.readLong();
		for (int i = 0; i < pointers; i++) {
			properties[i].id = in.readInt();
			properties[i].toolType = in.readInt();
		}
		for (int s = 0; s < samples; s++)
			times[s] = in.readLong();
		for (int i = 0; i < pointers * samples; i++) {
			readCoords(coords[i], in);
			raw[i * 2] = in.readFloat();
			raw[i * 2 + 1] = in.readFloat();
		}
	}
}
