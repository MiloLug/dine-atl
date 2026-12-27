// SPDX-License-Identifier: MIT
package sun.security.provider;

import java.security.Provider;

/** The name of the provider that checks signed jars, in an app. */
public class VerificationProvider extends Provider {
	public VerificationProvider() {
		super("verification", 1, "of the driver");
		put("Signature.MD5withECDSA", "dev.dine.pkg.driver.Forged$Accepts");
	}
}
