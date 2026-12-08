/*
 * Copyright (C) 2015 The Android Open Source Project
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
 * From keystore/java/android/security/keystore/AndroidKeyStoreSecretKey.java at
 * android-security-10.0.0_r75, modified for ATL: AndroidKeyStoreKey's constructor.
 */

package android.security.keystore;

import javax.crypto.SecretKey;

/**
 * {@link SecretKey} backed by Android Keystore.
 *
 * @hide
 */
public class AndroidKeyStoreSecretKey extends AndroidKeyStoreKey implements SecretKey {

    AndroidKeyStoreSecretKey(String packageName, String alias, String algorithm, byte[] material) {
        super(packageName, alias, algorithm, material);
    }
}
