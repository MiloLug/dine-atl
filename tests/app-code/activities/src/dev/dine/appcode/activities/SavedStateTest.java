// SPDX-License-Identifier: MIT
package dev.dine.appcode.activities;

import android.os.Parcel;
import android.os.Parcelable;
import android.preference.Preference;
import android.view.AbsSavedState;
import android.view.View;

/** The chain of super states that AbsSavedState keeps, alone and in a parcel. */
public class SavedStateTest extends android.test.AndroidTestCase {
	private static <T extends Parcelable> T throughAParcel(T state) {
		Parcel parcel = Parcel.obtain();
		parcel.writeParcelable(state, 0);
		parcel.setDataPosition(0);
		T read = parcel.readParcelable(SavedStateTest.class.getClassLoader());
		assertEquals("read to its end", 0, parcel.dataAvail());
		parcel.recycle();
		return read;
	}

	public void testANullSuperStateIsRefused() {
		try {
			new Preference.BaseSavedState((Parcelable)null);
			fail("Preference.BaseSavedState");
		} catch (IllegalArgumentException e) {
		}
		try {
			new View.BaseSavedState((Parcelable)null);
			fail("View.BaseSavedState");
		} catch (IllegalArgumentException e) {
		}
	}

	public void testTheEmptyStateIsOne() {
		assertNull(new View.BaseSavedState(AbsSavedState.EMPTY_STATE).getSuperState());
		assertSame(AbsSavedState.EMPTY_STATE, throughAParcel(AbsSavedState.EMPTY_STATE));
	}

	public void testTheChainSurvivesAParcel() {
		View.BaseSavedState view = new View.BaseSavedState(AbsSavedState.EMPTY_STATE);
		Preference.BaseSavedState read = throughAParcel(new Preference.BaseSavedState(view));
		assertEquals(Preference.BaseSavedState.class, read.getClass());
		assertEquals(View.BaseSavedState.class, read.getSuperState().getClass());
		assertSame(AbsSavedState.EMPTY_STATE, ((AbsSavedState)read.getSuperState()).getSuperState());
	}
}
