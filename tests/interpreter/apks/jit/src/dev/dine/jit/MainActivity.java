// SPDX-License-Identifier: MIT
package dev.dine.jit;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

/* Compiled code has no null or stack check of its own: ART's fault handler turns the SIGSEGV into the
 * exception. It holds references that a GC has to find in its frames. */
public class MainActivity extends Activity {
	private static final String TAG = "jit";
	private static final int HOT = 100000; // calls or loops; ART compiles a method after 10000

	private static class Node {
		final Node next;
		final int value;

		Node(Node next, int value) {
			this.next = next;
			this.value = value;
		}
	}

	// The reads are inline: a small method of their own is inlined into its hot caller and never compiled.
	private static int nullChecks(Node[] nodes, int count) {
		int caught = 0;
		for (int i = 0; i < count; i++) {
			try {
				if (nodes[i % nodes.length].value != 1)
					return -1;
			} catch (NullPointerException e) {
				caught++;
			}
		}
		return caught;
	}

	private static int depth(int left) {
		return left == 0 ? 0 : 1 + depth(left - 1);
	}

	private static int sum(int count) {
		Node head = null;
		for (int i = 0; i < count; i++)
			head = new Node(head, i);
		Runtime.getRuntime().gc(); // only this frame holds the list
		int sum = 0;
		for (; head != null; head = head.next)
			sum += head.value;
		return sum;
	}

	private static void warmUp(Node[] nodes) {
		nullChecks(nodes, HOT);
		sum(HOT);
		for (int i = 0; i < HOT; i++) // last: the loop compiles this method, with what follows inlined
			depth(1);
		SystemClock.sleep(2000); // the compiler has its own thread
		Log.i(TAG, "jit warm");
	}

	private static int overflows() {
		int caught = 0;
		for (int i = 0; i < 3; i++) {
			try {
				depth(-1);
			} catch (StackOverflowError e) {
				caught++;
			}
		}
		return caught;
	}

	private static int sums() {
		int right = 0;
		for (int i = 0; i < 20; i++) {
			if (sum(100000) == 704982704) // 0 + ... + 99999, in an int
				right++;
		}
		return right;
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Node[] nodes = new Node[100];
		for (int i = 1; i < nodes.length; i++)
			nodes[i] = new Node(null, 1);
		warmUp(nodes);
		Log.i(TAG, "jit null checks " + nullChecks(nodes, 10000));
		Log.i(TAG, "jit overflows " + overflows());
		Log.i(TAG, "jit sums " + sums());
		finish();
	}
}
