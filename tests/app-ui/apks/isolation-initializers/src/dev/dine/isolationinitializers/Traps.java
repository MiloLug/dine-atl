// SPDX-License-Identifier: MIT
package dev.dine.isolationinitializers;

import android.app.Application;
import android.content.Context;
import dalvik.system.DexFile;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * Puts the app's own classes wherever shared code takes one, then initializes every class of api-impl: in the
 * first code of the app that runs, since a class initialized before that can't meet them. The APK's first copy
 * overflows the stack in them instead, its second then uses them.
 */
public class Traps extends Application {
	@Override
	protected void attachBaseContext(Context base) {
		super.attachBaseContext(base);
		try {
			String jar = System.getProperty("java.class.path").split(File.pathSeparator)[0];
			List<String> names = Collections.list(new DexFile(jar).entries());
			System.out.println("initializers: " + names.size() + " classes of " + new File(jar).getName());
			if (base.getPackageName().endsWith(".n1"))
				Overflows.run(names);
			else if (base.getPackageName().endsWith(".n2"))
				Overflows.check(names);
			else
				trap(names);
			System.out.println("initializers: done");
		} catch (ReflectiveOperationException | InterruptedException | IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void trap(List<String> names) throws ReflectiveOperationException {
		// dine-art's own trap app; a class without a package can't be named here
		Runnable app = (Runnable)Class.forName("App").getConstructor(String[].class).newInstance((Object)names.toArray(new String[0]));
		app.run();
	}
}
