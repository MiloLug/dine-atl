// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.graphics.Point;
import android.util.NoSuchPropertyException;
import android.util.Property;
import junit.framework.TestCase;

// AOSP's Property.of over public accessors, as osmdroid's Marker animation takes "position"
public class PropertyTest extends TestCase {
	public static class Holder {
		private Point position = new Point();

		public Point getPosition() {
			return position;
		}

		public void setPosition(Point position) {
			this.position = position;
		}

		public boolean isActive() {
			return true;
		}
	}

	public void testOfReadsAndWritesThroughTheAccessors() {
		Holder holder = new Holder();
		Property<Holder, Point> position = Property.of(Holder.class, Point.class, "position");
		assertFalse(position.isReadOnly());
		Point point = new Point(3, 4);
		position.set(holder, point);
		assertSame(point, holder.getPosition());
		assertSame(point, position.get(holder));
	}

	public void testOfWithoutASetterIsReadOnly() {
		Property<Holder, Boolean> active = Property.of(Holder.class, Boolean.class, "active");
		assertTrue(active.isReadOnly());
		assertEquals(Boolean.TRUE, active.get(new Holder()));
		try {
			active.set(new Holder(), false);
			fail();
		} catch (UnsupportedOperationException e) {
		}
	}

	public void testOfAMissingNameThrows() {
		try {
			Property.of(Holder.class, Point.class, "nothing");
			fail();
		} catch (NoSuchPropertyException e) {
		}
	}
}
