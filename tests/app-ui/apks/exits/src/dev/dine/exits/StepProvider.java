// SPDX-License-Identifier: MIT
package dev.dine.exits;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;

public class StepProvider extends ContentProvider {
	@Override
	public boolean onCreate() {
		Step.at("provider");
		return true;
	}

	@Override
	public Cursor query(Uri uri, String[] projection, String selection, String[] arguments, String order) {
		return null;
	}

	@Override
	public String getType(Uri uri) {
		return null;
	}

	@Override
	public Uri insert(Uri uri, ContentValues values) {
		return null;
	}

	@Override
	public int delete(Uri uri, String selection, String[] arguments) {
		return 0;
	}

	@Override
	public int update(Uri uri, ContentValues values, String selection, String[] arguments) {
		return 0;
	}
}
