// SPDX-License-Identifier: MIT
package dev.dine.isolationoverflows;

import android.app.Application;
import android.content.Context;
import dalvik.system.DexFile;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * In its first run it overflows the stack in the first use of every class of api-impl, in its second it uses them all:
 * in the first code of the app that runs, since a class used before that is initialized already.
 */
public class OverflowsApplication extends Application {
	@Override
	protected void attachBaseContext(Context base) {
		super.attachBaseContext(base);
		try {
			List<String> names = Collections.list(new DexFile(System.getProperty("java.class.path").split(File.pathSeparator)[0]).entries());
			if (new File(base.getFilesDir(), "overflowed").createNewFile())
				Overflows.run(names);
			else
				Overflows.check(names);
		} catch (ReflectiveOperationException | InterruptedException | IOException e) {
			throw new IllegalStateException(e);
		}
	}
}
