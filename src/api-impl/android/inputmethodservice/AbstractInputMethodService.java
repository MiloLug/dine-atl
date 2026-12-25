// SPDX-License-Identifier: MIT
package android.inputmethodservice;

import android.app.Service;
import android.view.inputmethod.InputMethod;

public abstract class AbstractInputMethodService extends Service {
	public abstract class AbstractInputMethodImpl implements InputMethod {
		// no input method manager service asks for a session
		public void createSession(InputMethod.SessionCallback callback) {
			throw new UnsupportedOperationException("no input method sessions");
		}
	}
}
