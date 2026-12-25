// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.animation.Animator;
import android.animation.AnimatorInflater;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.TypeConverter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Path;
import android.graphics.PointF;
import android.transition.ChangeBounds;
import android.transition.Slide;
import android.transition.TransitionInflater;
import android.transition.TransitionSet;
import android.util.Property;
import android.view.Gravity;
import android.view.animation.AnimationUtils;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class AnimatorTest extends android.test.InstrumentationTestCase {
	private final List<String> log = new ArrayList<String>();
	private final CountDownLatch ended = new CountDownLatch(1);

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private void startOnMain(final Animator animator) throws Exception {
		animator.addListener(new AnimatorListenerAdapter() {
			@Override
			public void onAnimationEnd(Animator animation) {
				ended.countDown();
			}
		});
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				animator.start();
			}
		});
		assertTrue("no end", ended.await(5, TimeUnit.SECONDS));
	}

	public void testAnAnimatorRunsToItsEnd() throws Exception {
		final ValueAnimator animator = ValueAnimator.ofInt(0, 10).setDuration(60);
		final List<Integer> values = new ArrayList<Integer>();
		animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
			public void onAnimationUpdate(ValueAnimator animation) {
				values.add((Integer)animation.getAnimatedValue());
			}
		});
		startOnMain(animator);
		assertEquals(Integer.valueOf(0), values.get(0));
		assertEquals(Integer.valueOf(10), values.get(values.size() - 1));
		for (int i = 1; i < values.size(); i++)
			assertTrue(values.toString(), values.get(i) >= values.get(i - 1));
	}

	private ValueAnimator logged(final String name) {
		ValueAnimator animator = ValueAnimator.ofInt(0, 1).setDuration(20);
		animator.addListener(new AnimatorListenerAdapter() {
			@Override
			public void onAnimationStart(Animator animation) {
				log.add(name + " start");
			}

			@Override
			public void onAnimationEnd(Animator animation) {
				log.add(name + " end");
			}
		});
		return animator;
	}

	public void testASequenceRunsInOrder() throws Exception {
		AnimatorSet set = new AnimatorSet();
		set.playSequentially(logged("a"), logged("b"));
		startOnMain(set);
		assertEquals("[a start, a end, b start, b end]", log.toString());
	}

	public void testKeyframesLoadFromXml() {
		ValueAnimator animator = (ValueAnimator)AnimatorInflater.loadAnimator(context(), R.animator.keyframes);
		animator.setCurrentFraction(0.25f);
		assertEquals(80f, (Float)animator.getAnimatedValue("x"), 0.01f);
		animator.setCurrentFraction(0.625f);
		assertEquals(90f, (Float)animator.getAnimatedValue("x"), 0.01f);
	}

	// CSS's "ease" has x = 0.5 near y = 0.8024
	public void testACubicPathInterpolates() {
		PathInterpolator ease = new PathInterpolator(0.25f, 0.1f, 0.25f, 1f);
		assertEquals(0f, ease.getInterpolation(0));
		assertEquals(0.8024f, ease.getInterpolation(0.5f), 0.002f);
		assertEquals(1f, ease.getInterpolation(1));
	}

	// the curves' points at t = 0.5, by their formulas
	public void testAnInterpolatorFollowsItsPath() {
		Path cubic = new Path();
		cubic.cubicTo(0.25f, 0.1f, 0.25f, 1f, 1f, 1f);
		assertEquals(0.5375f, new PathInterpolator(cubic).getInterpolation(0.3125f), 0.002f);
		assertEquals(0.25f, new PathInterpolator(0.5f, 0f).getInterpolation(0.5f), 0.002f);
	}

	public void testAnInterpolatorsPathDataMayHaveACorner() {
		Interpolator corner = AnimationUtils.loadInterpolator(context(), R.interpolator.corner);
		assertEquals(0f, corner.getInterpolation(0.25f), 0.001f);
		assertEquals(0f, corner.getInterpolation(0.5f), 0.001f);
		assertEquals(0.5f, corner.getInterpolation(0.75f), 0.001f);
	}

	public void testAnInterpolatorsPathMustReachOne() {
		Path path = new Path();
		path.lineTo(0.5f, 1);
		try {
			new PathInterpolator(path);
			fail("no exception");
		} catch (IllegalArgumentException expected) {
		}
	}

	public static class Spot {
		private String at;

		private void put(Object x, Object y) {
			at = x + "," + y;
		}

		private float x;

		public void setX(float x) {
			this.x = x;
		}

		public void setY(float y) {
			put(x, y);
		}

		private int left;

		public void setLeft(int left) {
			this.left = left;
		}

		public void setTop(int top) {
			put(left, top);
		}

		public void setPlace(int x, int y) {
			put(x, y);
		}

		public void setSpot(float x, float y) {
			put(x, y);
		}

		public void setPoint(PointF point) {
			put(point.x, point.y);
		}

		public void setLabel(String label) {
			at = label;
		}
	}

	private static final Property<Spot, PointF> POINT = new Property<Spot, PointF>(PointF.class, "point") {
		@Override
		public PointF get(Spot spot) {
			return null;
		}

		@Override
		public void set(Spot spot, PointF point) {
			spot.setPoint(point);
		}
	};

	private static void assertAlongTheCorner(String half, String later, Spot spot, ObjectAnimator animator) {
		animator.setInterpolator(null); // linear
		animator.setCurrentFraction(0.5f);
		assertEquals(half, spot.at);
		animator.setCurrentFraction(0.875f);
		assertEquals(later, spot.at);
	}

	// 40 long: the corner is at 3/4 of it
	public void testAnObjectMovesAlongAPathWithACorner() {
		Path path = new Path();
		path.lineTo(30, 0);
		path.lineTo(30, 10);
		TypeConverter<PointF, String> label = new TypeConverter<PointF, String>(PointF.class, String.class) {
			@Override
			public String convert(PointF point) {
				return point.x + "/" + point.y;
			}
		};
		Spot spot = new Spot();
		assertAlongTheCorner("20.0,0.0", "30.0,5.0", spot, ObjectAnimator.ofFloat(spot, "x", "y", path));
		assertAlongTheCorner("20,0", "30,5", spot, ObjectAnimator.ofInt(spot, "left", "top", path));
		assertAlongTheCorner("20,0", "30,5", spot, ObjectAnimator.ofMultiInt(spot, "place", path));
		assertAlongTheCorner("20.0,0.0", "30.0,5.0", spot, ObjectAnimator.ofMultiFloat(spot, "spot", path));
		assertAlongTheCorner("20.0/0.0", "30.0/5.0", spot, ObjectAnimator.ofObject(spot, "label", label, path));
		assertAlongTheCorner("20.0,0.0", "30.0,5.0", spot, ObjectAnimator.ofObject(spot, POINT, null, path));
	}

	public void testAnAnimatorsPathLoadsFromXml() {
		Spot spot = new Spot();
		ObjectAnimator animator = (ObjectAnimator)AnimatorInflater.loadAnimator(context(), R.animator.along_path);
		animator.setTarget(spot);
		assertAlongTheCorner("20.0,0.0", "30.0,5.0", spot, animator);
	}

	public void testTransitionsWithoutAClassAreLeftOut() {
		TransitionSet set = (TransitionSet)TransitionInflater.from(context()).inflateTransition(R.xml.transition_mixed);
		assertEquals(2, set.getTransitionCount());
		assertEquals(Gravity.LEFT, ((Slide)set.getTransitionAt(0)).getSlideEdge());
		assertTrue(set.getTransitionAt(1) instanceof ChangeBounds);
	}
}
