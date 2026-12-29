/* SPDX-License-Identifier: MIT AND Apache-2.0 */
/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/com/android/internal/view/menu/MenuBuilder.java at android-17.0.0_r2, Apache License
 * 2.0; see licensing/AOSP.md
 */

package android.widget;

import android.atl.ATLLoadedApp;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.SubMenu;
import android.view.View;

import com.android.internal.R;

import java.util.ArrayList;
import java.util.List;

/** A menu at an anchor view, shown by the toolkit. */
public class PopupMenu {
	private static final String TAG = "PopupMenu";

	// the bits of nativeShow's flags
	private static final int ITEM_ENABLED = 1;
	private static final int ITEM_CHECKABLE = 2;
	private static final int ITEM_CHECKED = 4;
	private static final int ITEM_SUBMENU = 8;

	public interface OnDismissListener {
		void onDismiss(PopupMenu menu);
	}

	public interface OnMenuItemClickListener {
		boolean onMenuItemClick(MenuItem item);
	}

	private final Context context;
	private final View anchor;
	private final Items menu = new Items(null);
	private int gravity;
	private OnMenuItemClickListener itemClickListener;
	private OnDismissListener dismissListener;

	/** nativeShow's, 0 while the menu is not up. */
	private long handle;
	/** The items that are up, in nativeShow's order. */
	private List<Item> shown;

	public PopupMenu(Context context, View anchor) {
		this(context, anchor, Gravity.NO_GRAVITY);
	}

	public PopupMenu(Context context, View anchor, int gravity) {
		this(context, anchor, gravity, R.attr.popupMenuStyle, 0);
	}

	/** The styles have no effect on the toolkit's menu. */
	public PopupMenu(Context context, View anchor, int gravity, int popupStyleAttr, int popupStyleRes) {
		this.context = context;
		this.anchor = anchor;
		this.gravity = gravity;
	}

	private native long nativeShow(long anchor, String[] titles, int[] parents, int[] flags);
	/** Calls atlMenuResult before it returns. */
	private native void nativeClose(long handle);

	public int getGravity() {
		return gravity;
	}

	public void setGravity(int gravity) {
		this.gravity = gravity;
	}

	public Menu getMenu() {
		return menu;
	}

	public MenuInflater getMenuInflater() {
		return new MenuInflater(context);
	}

	public void inflate(int menuRes) {
		getMenuInflater().inflate(menuRes, menu);
	}

	public void setOnMenuItemClickListener(OnMenuItemClickListener listener) {
		itemClickListener = listener;
	}

	public void setOnDismissListener(OnDismissListener listener) {
		dismissListener = listener;
	}

	public void show() {
		if (handle != 0)
			return;
		if (anchor == null)
			throw new IllegalStateException("PopupMenu cannot be used without an anchor");
		ArrayList<Item> items = new ArrayList<>();
		ArrayList<Integer> parents = new ArrayList<>();
		menu.collectVisible(-1, items, parents);
		int count = items.size();
		if (count == 0)
			return;
		String[] titles = new String[count];
		int[] parent = new int[count];
		int[] flags = new int[count];
		for (int i = 0; i < count; i++) {
			Item item = items.get(i);
			titles[i] = item.title != null ? item.title.toString() : "";
			parent[i] = parents.get(i);
			flags[i] = (item.enabled ? ITEM_ENABLED : 0) | (item.checkable ? ITEM_CHECKABLE : 0)
			           | (item.checked ? ITEM_CHECKED : 0) | (item.subMenu != null ? ITEM_SUBMENU : 0);
		}
		shown = items;
		app().open_menu = this; // before the show: its answer may come on the main thread meanwhile
		try {
			handle = nativeShow(anchor.widget, titles, parent, flags);
		} finally {
			if (handle == 0)
				app().open_menu = null;
		}
	}

	public void dismiss() {
		if (handle != 0)
			nativeClose(handle);
	}

	/** Called from C once per show: the index of the picked item, or -1. */
	private void atlMenuResult(int index) {
		Item picked = index >= 0 ? shown.get(index) : null;
		handle = 0;
		shown = null;
		if (app().open_menu == this)
			app().open_menu = null;
		if (picked != null)
			perform(picked);
		if (dismissListener != null)
			dismissListener.onDismiss(this);
	}

	private ATLLoadedApp app() {
		return context.get_atl_loaded_app();
	}

	/** Returns whether somebody handled it. */
	private boolean perform(Item item) {
		if (!item.enabled)
			return false;
		if (item.clickListener != null && item.clickListener.onMenuItemClick(item))
			return true;
		if (itemClickListener != null && itemClickListener.onMenuItemClick(item))
			return true;
		if (item.intent == null)
			return false;
		try {
			context.startActivity(item.intent);
			return true;
		} catch (ActivityNotFoundException e) {
			Log.e(TAG, "Can't find activity to handle intent; ignoring", e);
			return false;
		}
	}

	/** A menu's items, ordered by category and order; of one submenu when parent is not null. */
	private class Items implements Menu {
		private static final int FLAG_APPEND_TO_GROUP = 1;
		private static final int FLAG_PERFORM_NO_CLOSE = 1;

		final ArrayList<Item> items = new ArrayList<>();
		final Item parent;

		Items(Item parent) {
			this.parent = parent;
		}

		void collectVisible(int parentIndex, List<Item> out, List<Integer> parents) {
			for (Item item : items) {
				if (!item.visible)
					continue;
				int index = out.size();
				out.add(item);
				parents.add(parentIndex);
				if (item.subMenu != null)
					item.subMenu.collectVisible(index, out, parents);
			}
		}

		private Item addItem(int groupId, int itemId, int order, CharSequence title) {
			Item item = new Item(this, groupId, itemId, order, title);
			int index = items.size();
			while (index > 0 && items.get(index - 1).ordering > item.ordering)
				index--;
			items.add(index, item);
			return item;
		}

		@Override
		public MenuItem add(CharSequence title) {
			return addItem(NONE, NONE, NONE, title);
		}

		@Override
		public MenuItem add(int titleRes) {
			return add(context.getString(titleRes));
		}

		@Override
		public MenuItem add(int groupId, int itemId, int order, CharSequence title) {
			return addItem(groupId, itemId, order, title);
		}

		@Override
		public MenuItem add(int groupId, int itemId, int order, int titleRes) {
			return addItem(groupId, itemId, order, context.getString(titleRes));
		}

		@Override
		public SubMenu addSubMenu(int titleRes) {
			return addSubMenu(NONE, NONE, NONE, titleRes);
		}

		@Override
		public SubMenu addSubMenu(int groupId, int itemId, int order, CharSequence title) {
			Item item = addItem(groupId, itemId, order, title);
			item.subMenu = new SubItems(item);
			return item.subMenu;
		}

		@Override
		public SubMenu addSubMenu(int groupId, int itemId, int order, int titleRes) {
			return addSubMenu(groupId, itemId, order, context.getString(titleRes));
		}

		/** The activities for each of specifics come first, then all for intent, none twice and never caller. */
		@Override
		public int addIntentOptions(int groupId, int itemId, int order, ComponentName caller,
		                            Intent[] specifics, Intent intent, int flags, MenuItem[] outSpecificItems) {
			if ((flags & FLAG_APPEND_TO_GROUP) == 0)
				removeGroup(groupId);
			PackageManager manager = context.getPackageManager();
			ArrayList<ComponentName> added = new ArrayList<>();
			if (caller != null)
				added.add(caller);
			int skipped = added.size();
			for (int i = 0; specifics != null && i < specifics.length; i++) {
				ResolveInfo info = specifics[i] != null ? manager.resolveActivity(specifics[i], 0) : null;
				MenuItem item = info != null ? addActivity(groupId, itemId, order, info, specifics[i], added) : null;
				if (item != null && outSpecificItems != null)
					outSpecificItems[i] = item;
			}
			List<ResolveInfo> matches = manager.queryIntentActivities(intent, 0);
			if (matches != null) {
				for (ResolveInfo info : matches)
					addActivity(groupId, itemId, order, info, intent, added);
			}
			return added.size() - skipped;
		}

		private MenuItem addActivity(int groupId, int itemId, int order, ResolveInfo info, Intent intent, List<ComponentName> added) {
			ComponentName name = new ComponentName(info.activityInfo.packageName, info.activityInfo.name);
			if (added.contains(name))
				return null;
			added.add(name);
			PackageManager manager = context.getPackageManager();
			return add(groupId, itemId, order, info.loadLabel(manager))
			        .setIcon(info.loadIcon(manager))
			        .setIntent(new Intent(intent).setComponent(name));
		}

		@Override
		public void removeItem(int id) {
			for (int i = 0; i < items.size(); i++) {
				if (items.get(i).id == id) {
					items.remove(i);
					return;
				}
			}
		}

		@Override
		public void removeGroup(int groupId) {
			items.removeIf(item -> item.groupId == groupId);
		}

		@Override
		public void clear() {
			items.clear();
		}

		@Override
		public void setGroupCheckable(int group, boolean checkable, boolean exclusive) {
			for (Item item : items) {
				if (item.groupId == group) {
					item.exclusive = exclusive;
					item.checkable = checkable;
				}
			}
		}

		@Override
		public void setGroupVisible(int group, boolean visible) {
			for (Item item : items) {
				if (item.groupId == group)
					item.visible = visible;
			}
		}

		@Override
		public boolean hasVisibleItems() {
			for (Item item : items) {
				if (item.visible)
					return true;
			}
			return false;
		}

		@Override
		public MenuItem findItem(int id) {
			for (Item item : items) {
				if (item.id == id)
					return item;
				MenuItem inside = item.subMenu != null ? item.subMenu.findItem(id) : null;
				if (inside != null)
					return inside;
			}
			return null;
		}

		@Override
		public int size() {
			return items.size();
		}

		@Override
		public MenuItem getItem(int index) {
			return items.get(index);
		}

		@Override
		public void close() {
			dismiss();
		}

		@Override
		public boolean performIdentifierAction(int id, int flags) {
			Item item = (Item)findItem(id);
			boolean handled = item != null && perform(item);
			if (handled && (flags & FLAG_PERFORM_NO_CLOSE) == 0)
				dismiss();
			return handled;
		}
	}

	/** The toolkit shows an item's title for its submenu, and no header. */
	private class SubItems extends Items implements SubMenu {
		SubItems(Item parent) {
			super(parent);
		}

		@Override
		public MenuItem getItem() {
			return parent;
		}

		@Override
		public SubMenu setIcon(int iconRes) {
			parent.setIcon(iconRes);
			return this;
		}

		@Override
		public SubMenu setIcon(Drawable icon) {
			parent.setIcon(icon);
			return this;
		}

		@Override
		public SubMenu setHeaderTitle(int titleRes) {
			return this;
		}

		@Override
		public SubMenu setHeaderTitle(CharSequence title) {
			return this;
		}

		@Override
		public SubMenu setHeaderIcon(int iconRes) {
			return this;
		}

		@Override
		public SubMenu setHeaderIcon(Drawable icon) {
			return this;
		}

		@Override
		public SubMenu setHeaderView(View view) {
			return this;
		}

		@Override
		public void clearHeader() {
		}
	}

	private class Item implements MenuItem {
		final Items owner;
		final int groupId;
		final int id;
		final int order;
		/** The order with its category's place in the menu. */
		final int ordering;
		CharSequence title;
		private CharSequence titleCondensed;
		boolean enabled = true;
		boolean visible = true;
		boolean checkable;
		boolean checked;
		/** Checking it unchecks the others of its group. */
		boolean exclusive;
		SubItems subMenu;
		Intent intent;
		OnMenuItemClickListener clickListener;
		private int iconRes;
		private Drawable icon;
		private ColorStateList iconTint;
		private boolean hasIconTint;
		private View actionView;

		Item(Items owner, int groupId, int id, int order, CharSequence title) {
			this.owner = owner;
			this.groupId = groupId;
			this.id = id;
			this.order = order;
			this.title = title;
			ordering = ordering(order);
		}

		@Override
		public int getItemId() {
			return id;
		}

		@Override
		public int getGroupId() {
			return groupId;
		}

		@Override
		public int getOrder() {
			return order;
		}

		@Override
		public MenuItem setTitle(CharSequence title) {
			this.title = title;
			return this;
		}

		@Override
		public MenuItem setTitle(int resId) {
			return setTitle(context.getString(resId));
		}

		@Override
		public CharSequence getTitle() {
			return title;
		}

		@Override
		public MenuItem setTitleCondensed(CharSequence titleCondensed) {
			this.titleCondensed = titleCondensed;
			return this;
		}

		@Override
		public CharSequence getTitleCondensed() {
			return titleCondensed != null ? titleCondensed : title;
		}

		@Override
		public MenuItem setIcon(Drawable icon) {
			iconRes = 0;
			this.icon = icon;
			tintIcon();
			return this;
		}

		@Override
		public MenuItem setIcon(int iconRes) {
			this.iconRes = iconRes;
			icon = null;
			return this;
		}

		@Override
		public Drawable getIcon() {
			if (icon == null && iconRes != 0)
				setIcon(context.getDrawable(iconRes));
			return icon;
		}

		@Override
		public MenuItem setIconTintList(ColorStateList tint) {
			iconTint = tint;
			hasIconTint = true;
			tintIcon();
			return this;
		}

		private void tintIcon() {
			if (icon != null && hasIconTint) {
				icon = icon.mutate();
				icon.setTintList(iconTint);
			}
		}

		@Override
		public MenuItem setIntent(Intent intent) {
			this.intent = intent;
			return this;
		}

		// the toolkit's menu shows no shortcuts

		@Override
		public MenuItem setShortcut(char numeric, char alpha) {
			return this;
		}

		@Override
		public MenuItem setNumericShortcut(char numericChar) {
			return this;
		}

		@Override
		public MenuItem setAlphabeticShortcut(char alphaChar) {
			return this;
		}

		@Override
		public MenuItem setCheckable(boolean checkable) {
			this.checkable = checkable;
			return this;
		}

		@Override
		public boolean isCheckable() {
			return checkable;
		}

		/** As AOSP's: an item of an exclusive group is checked by either value. */
		@Override
		public MenuItem setChecked(boolean checked) {
			if (!exclusive) {
				this.checked = checked;
				return this;
			}
			for (Item item : owner.items) {
				if (item.groupId == groupId && item.exclusive && item.checkable)
					item.checked = item == this;
			}
			return this;
		}

		@Override
		public boolean isChecked() {
			return checked;
		}

		@Override
		public MenuItem setVisible(boolean visible) {
			this.visible = visible;
			return this;
		}

		@Override
		public boolean isVisible() {
			return visible;
		}

		@Override
		public MenuItem setEnabled(boolean enabled) {
			this.enabled = enabled;
			return this;
		}

		@Override
		public boolean isEnabled() {
			return enabled;
		}

		@Override
		public boolean hasSubMenu() {
			return subMenu != null;
		}

		@Override
		public SubMenu getSubMenu() {
			return subMenu;
		}

		@Override
		public MenuItem setOnMenuItemClickListener(OnMenuItemClickListener listener) {
			clickListener = listener;
			return this;
		}

		// a pop-up menu has no action bar: an action view is kept and never expands

		@Override
		public void setShowAsAction(int action) {
			if ((action & 3) == 3)
				throw new IllegalArgumentException("SHOW_AS_ACTION_ALWAYS, SHOW_AS_ACTION_IF_ROOM, and SHOW_AS_ACTION_NEVER are mutually exclusive.");
		}

		@Override
		public MenuItem setShowAsActionFlags(int action) {
			setShowAsAction(action);
			return this;
		}

		@Override
		public MenuItem setActionView(View view) {
			actionView = view;
			if (view != null && view.getId() == View.NO_ID && id > 0)
				view.setId(id);
			return this;
		}

		@Override
		public MenuItem setActionView(int resId) {
			return setActionView(LayoutInflater.from(context).inflate(resId, new LinearLayout(context), false));
		}

		@Override
		public View getActionView() {
			return actionView;
		}

		@Override
		public boolean expandActionView() {
			return false;
		}

		@Override
		public boolean isActionViewExpanded() {
			return false;
		}

		@Override
		public MenuItem setOnActionExpandListener(OnActionExpandListener listener) {
			return this;
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static final int[] sCategoryToOrder = new int[] {
		1, /* No category */
		4, /* CONTAINER */
		5, /* SYSTEM */
		3, /* SECONDARY */
		2, /* ALTERNATIVE */
		0, /* SELECTED_ALTERNATIVE */
	};

	/* Copyright (C) 2006 The Android Open Source Project */
	private static int ordering(int categoryOrder) {
		final int index = categoryOrder >> 16;

		if (index < 0 || index >= sCategoryToOrder.length) {
			throw new IllegalArgumentException("order does not contain a valid category.");
		}

		return (sCategoryToOrder[index] << 16) | (categoryOrder & 0xffff);
	}
}
