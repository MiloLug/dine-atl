// SPDX-License-Identifier: MIT
package dev.dine.appcode.background;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobWorkItem;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

// jobs start and stop on the main thread: an empty runOnMainSync is the barrier
@SuppressWarnings("deprecation")
public class JobSchedulerTest extends android.test.InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private JobScheduler scheduler() throws Exception {
		return (JobScheduler) context().getSystemService(JobScheduler.class);
	}

	private JobInfo.Builder job(int id) {
		return new JobInfo.Builder(id, new ComponentName(context(), TestJobService.class));
	}

	private void barrier() {
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {}
		});
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		TestJobService.reset();
	}

	// a test that failed midway leaves no job behind for the next one
	@Override
	protected void tearDown() throws Exception {
		for (int id = 1; id <= 12; id++)
			scheduler().cancel(id);
		barrier();
		super.tearDown();
	}

	public void testCancelStopsARunningJob() throws Exception {
		scheduler().schedule(job(1).build());
		barrier();
		assertEquals(Arrays.asList("start"), TestJobService.events);
		scheduler().cancel(1);
		barrier();
		assertEquals(Arrays.asList("start", "stop"), TestJobService.events);
	}

	public void testCancelKeepsAPendingJobFromStarting() throws Exception {
		scheduler().schedule(job(2).setMinimumLatency(300).build());
		scheduler().cancel(2);
		Thread.sleep(800);
		barrier();
		assertEquals(Arrays.asList(), TestJobService.events);
	}

	public void testCancelEndsAReschedule() throws Exception {
		TestJobService.rescheduleNext = true;
		scheduler().schedule(job(3).setBackoffCriteria(500, 0).build()); // 0: BACKOFF_POLICY_LINEAR, which ATL lacks
		barrier();
		assertEquals(Arrays.asList("start"), TestJobService.events);
		scheduler().cancel(3);
		Thread.sleep(1200);
		barrier();
		assertEquals(Arrays.asList("start"), TestJobService.events);
	}

	// the old job's late jobFinished must not drop the new job of the same id
	public void testFinishOfACancelledJobKeepsItsSuccessor() throws Exception {
		scheduler().schedule(job(4).build());
		barrier();
		final JobParameters old = TestJobService.lastParams;
		scheduler().cancel(4);
		barrier();
		scheduler().schedule(job(4).setMinimumLatency(300).build());
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				TestJobService.instance.jobFinished(old, false);
			}
		});
		Thread.sleep(800);
		barrier();
		assertEquals(Arrays.asList("start", "stop", "start"), TestJobService.events);
	}

	public void testCancelLeavesADoneJob() throws Exception {
		TestJobService.doneAtStart = true;
		scheduler().schedule(job(5).build());
		barrier();
		scheduler().cancel(5);
		barrier();
		assertEquals(Arrays.asList("start"), TestJobService.events);
	}

	// the reschedule's start says done: cancel has nothing to stop
	public void testCancelLeavesADoneRepeat() throws Exception {
		TestJobService.rescheduleNext = true;
		TestJobService.doneAtStart = true;
		scheduler().schedule(job(6).setBackoffCriteria(300, 0).build()); // 0: BACKOFF_POLICY_LINEAR
		Thread.sleep(800);
		barrier();
		scheduler().cancel(6);
		barrier();
		assertEquals(Arrays.asList("start", "start"), TestJobService.events);
	}

	// cancel from another thread while main is between the start's pending check and the job
	// counting as running: the started job must still get its stop
	public void testCancelDuringStartStopsTheJob() throws Exception {
		scheduler().schedule(new JobInfo.Builder(7, new ComponentName(context(), CreateGateJobService.class)).build());
		try {
			assertTrue("the start never reached onCreate", CreateGateJobService.creating.await(5, TimeUnit.SECONDS));
			scheduler().cancel(7);
		} finally {
			CreateGateJobService.release.countDown();
		}
		barrier();
		assertEquals(Arrays.asList("start", "stop"), TestJobService.events);
	}

	public void testADoneJobIsNoLongerPending() throws Exception {
		scheduler().schedule(job(8).build());
		assertNotNull(scheduler().getPendingJob(8));
		barrier();
		assertNotNull("a running job is pending", scheduler().getPendingJob(8));
		TestJobService.instance.jobFinished(TestJobService.lastParams, false);
		assertNull(scheduler().getPendingJob(8));
		assertEquals(0, scheduler().getAllPendingJobs().size());
	}

	public void testOneInfoScheduledAgainStartsOnce() throws Exception {
		JobInfo info = job(9).setMinimumLatency(100).build();
		scheduler().schedule(info);
		scheduler().cancel(9);
		scheduler().schedule(info);
		scheduler().schedule(info);
		Thread.sleep(500);
		barrier();
		assertEquals(Arrays.asList("start"), TestJobService.events);
	}

	public void testEnqueuedWorkReachesOneJobInOrder() throws Exception {
		JobInfo info = job(10).setMinimumLatency(100).build();
		scheduler().enqueue(info, new JobWorkItem(new Intent("one")));
		scheduler().enqueue(info, new JobWorkItem(new Intent("two")));
		Thread.sleep(500);
		barrier();
		assertEquals(Arrays.asList("start"), TestJobService.events);
		JobParameters params = TestJobService.lastParams;
		JobWorkItem one = params.dequeueWork();
		assertEquals("one", one.getIntent().getAction());
		params.completeWork(one);
		JobWorkItem two = params.dequeueWork();
		assertEquals("two", two.getIntent().getAction());
		assertNull(params.dequeueWork());
		assertNotNull("work is still out", scheduler().getPendingJob(10));
		params.completeWork(two);
		assertNull(params.dequeueWork());
		assertNull("the last work ends the job", scheduler().getPendingJob(10));
	}

	public void testAServiceTheManifestLacksIsRefused() throws Exception {
		try {
			scheduler().schedule(new JobInfo.Builder(11, new ComponentName(context(), "dev.dine.appcode.background.Missing")).build());
			fail("scheduled a job of no service");
		} catch (IllegalArgumentException expected) {
		}
	}

	// an app that catches what its messages throw goes on
	public void testAJobThatThrowsDoesntStayPending() throws Exception {
		final RuntimeException failure = new IllegalStateException("job");
		final Throwable[] caught = new Throwable[1];
		TestJobService.failure = failure;
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				try {
					scheduler().schedule(job(12).build());
					Looper.loop();
				} catch (Exception e) {
					caught[0] = e;
				}
			}
		});
		assertSame(failure, caught[0]);
		assertNull(scheduler().getPendingJob(12));
	}
}
