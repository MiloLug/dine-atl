/*
 * Copyright (C) 2023 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * From frameworks/libs/modules-utils's java/android/annotation/FlaggedApi.java at android-17.0.0_r2, unmodified.
 */
package android.annotation;

import static java.lang.annotation.ElementType.ANNOTATION_TYPE;
import static java.lang.annotation.ElementType.CONSTRUCTOR;
import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.ElementType.TYPE;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Indicates that the API is new or has changed in some way from when it was
 * last released.
 * <p>
 * Any change to an API signature file ({@code current.txt} and related files)
 * requires the use of @FlaggedApi (except for when the annotation is removed).
 * Once the API has been released in a new version of Android, the annotation
 * should be removed.
 * <p>
 * At build time, the released version of the API is used (outside the module
 * that defines the API). At runtime, the source version of the API is present
 * on the classpath. Because of the backwards guarantee of Android APIs, the
 * source version must be compatible with the released version.
 * <p>
 * Unless the API has been released and is part of the Android SDK, callers of
 * the annotated API must check that the flag is enabled before making any
 * assumptions about the existence of the API.
 * <p>
 * Example:
 * <code><pre>
 *     import com.example.foobar.Flags;
 *
 *     &#64;FlaggedApi(Flags.FLAG_FOOBAR)
 *     public void foobar() { ... }
 * </pre></code>
 * Usage example:
 * <code><pre>
 *     public void codeThatUsesFoobarApi() {
 *         if (Flags.foobar()) {
 *             foobar();
 *         } else {
 *             // gracefully handle absence of the foobar API.
 *         }
 *     }
 * </pre></code>
 */
@Hide
@Target({TYPE, METHOD, CONSTRUCTOR, FIELD, ANNOTATION_TYPE})
@Retention(RetentionPolicy.CLASS)
public @interface FlaggedApi {
    /**
     * The aconfig flag used to guard the feature this API is part of. Use the aconfig
     * auto-generated constant to refer to the flag, e.g. @FlaggedApi(Flags.FLAG_FOOBAR).
     */
    String value();
}
