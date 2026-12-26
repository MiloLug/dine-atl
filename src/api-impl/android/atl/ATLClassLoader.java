// SPDX-License-Identifier: MIT
package android.atl;

import dalvik.system.PathClassLoader;
import java.lang.ref.CleanupDomain;

/** A package's code in one run of an app: its classes' objects are finalized and cleaned on the run's cleanup thread. */
final class ATLClassLoader extends PathClassLoader implements CleanupDomain.Owner {
	private final CleanupDomain domain;

	ATLClassLoader(String dexPath, String librarySearchPath, CleanupDomain domain) {
		super(dexPath, librarySearchPath, ATLClassLoader.class.getClassLoader());
		this.domain = domain;
	}

	@Override
	public CleanupDomain cleanupDomain() {
		return domain;
	}
}
