// SPDX-License-Identifier: MIT
package android.atl;

import java.io.File;

/** Where ATL's own files are. */
public final class ATLPaths {
	public static final File prefix_dir = new File(native_prefix_dir());
	public static final File api_impl_jar = new File(System.getProperty("java.class.path").split(File.pathSeparator, 2)[0]);
	public static final File gstub_jar = new File(api_impl_jar.getParentFile(), "gstub.jar");
	public static final File ghax_jar = new File(api_impl_jar.getParentFile(), "ghax.jar");

	private ATLPaths() {}

	private static native String native_prefix_dir();
}
