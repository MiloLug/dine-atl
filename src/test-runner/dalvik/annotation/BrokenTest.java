/* SPDX-License-Identifier: MIT */
package dalvik.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Marks a test that fails for a known reason. */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD})
public @interface BrokenTest {
	/** The reason. */
	String value();
}
