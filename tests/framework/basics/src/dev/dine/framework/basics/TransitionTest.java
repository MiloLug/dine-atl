// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.content.Context;
import android.content.res.XmlResourceParser;
import android.transition.AutoTransition;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.Transition;
import android.transition.TransitionListenerAdapter;
import android.transition.TransitionSet;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;

public class TransitionTest extends android.test.InstrumentationTestCase {
	public void testAutoFadesOutMovesThenFadesIn() {
		AutoTransition auto = new AutoTransition();
		assertEquals(TransitionSet.ORDERING_SEQUENTIAL, auto.getOrdering());
		assertEquals(3, auto.getTransitionCount());
		assertEquals(Fade.OUT, ((Fade)auto.getTransitionAt(0)).getMode());
		assertTrue(auto.getTransitionAt(1) instanceof ChangeBounds);
		assertEquals(Fade.IN, ((Fade)auto.getTransitionAt(2)).getMode());
	}

	public void testASetPassesItsDurationDown() {
		TransitionSet set = new AutoTransition();
		set.setDuration(300);
		assertEquals(300, set.getTransitionAt(1).getDuration());
		Fade fade = new Fade();
		set.addTransition(fade);
		assertEquals(300, fade.getDuration());
	}

	public void testACloneKeepsTheSettingsButNotTheLists() {
		TransitionSet set = new AutoTransition();
		set.setDuration(300);
		set.addTarget(5);
		TransitionSet clone = (TransitionSet)set.clone();
		assertEquals(300, clone.getDuration());
		assertEquals(set.getTargetIds(), clone.getTargetIds());
		assertEquals(3, clone.getTransitionCount());
		assertNotSame(set.getTransitionAt(0), clone.getTransitionAt(0));
		clone.addTarget(6);
		assertEquals(1, set.getTargetIds().size());
	}

	public void testAListenerNeedNotImplementEveryMethod() {
		Transition.TransitionListener listener = new Transition.TransitionListener() {};
		Transition transition = new Fade();
		listener.onTransitionStart(transition);
		listener.onTransitionEnd(transition);
		listener.onTransitionCancel(transition);
		listener.onTransitionPause(transition);
		listener.onTransitionResume(transition);
		assertSame(transition, transition.addListener(new TransitionListenerAdapter() {}));
	}

	public void testASetReadsItsAttributes() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		XmlResourceParser parser = context.getResources().getXml(R.xml.transition_set);
		while (parser.next() != XmlPullParser.START_TAG) {
		}
		TransitionSet set = new TransitionSet(context, Xml.asAttributeSet(parser));
		assertEquals(300, set.getDuration());
		assertEquals(TransitionSet.ORDERING_SEQUENTIAL, set.getOrdering());
		set.addTransition(new Fade());
		assertEquals(300, set.getTransitionAt(0).getDuration());
	}

	public void testABadMatchOrderThrows() {
		try {
			new Fade().setMatchOrder(Transition.MATCH_ID, Transition.MATCH_ID);
			fail();
		} catch (IllegalArgumentException e) {
		}
	}
}
