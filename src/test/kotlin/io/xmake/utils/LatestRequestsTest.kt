package io.xmake.utils

import java.util.concurrent.TimeUnit
import junit.framework.TestCase
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** The request lanes that answer the newest request only: a burst made during one answer
 *  becomes one further answer (or cancels the running one), and the outstanding flag follows
 *  each request through its own answer. */
class LatestRequestsTest : TestCase() {

    /** A lane scope of the test's own; each test ends by cancelling its lane. */
    private val laneScope = CoroutineScope(Job() + Dispatchers.Default)

    fun testAnImmediateAnswerAndALateRequestAfterDisposalLeaveNothingPending() {
        val answers = mutableListOf<Int>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val lane = scope.runLatestAfterCurrent<Int> { answers += it }
            lane(1)
            assertFalse(lane.isOutstanding)
            lane.cancel()
            lane(2)
            assertFalse(lane.isOutstanding)
            assertEquals(listOf(1), answers)
        } finally {
            scope.cancel()
        }
    }

    fun testAnAbortedRefreshDoesNotDropTheNextRequestForTheSameKey() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val abort = CompletableDeferred<Unit>()
        val retried = CompletableDeferred<Unit>()
        val lane = laneScope.runLatestAfterCurrent<Unit> {
            if (started.complete(Unit)) {
                abort.await()
                throw CancellationException("command aborted")
            }
            retried.complete(Unit)
        }
        try {
            lane(Unit)
            withTimeout(5_000) { started.await() }
            lane(Unit)
            abort.complete(Unit)
            withTimeout(5_000) { retried.await() }
        } finally {
            lane.cancel()
        }
    }

    fun testABurstDuringOneAnswerBecomesOneFurtherAnswer() {
        runBlocking {
            val firstEntered = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            val answers = Channel<Int>(Channel.UNLIMITED)
            var runs = 0
            val lane = laneScope.runLatestAfterCurrent<Int> { _ ->
                runs += 1
                if (runs == 1) {
                    firstEntered.complete(Unit)
                    releaseFirst.await()
                }
                answers.trySend(runs)
            }

            lane(1)
            firstEntered.await()
            lane(2)
            lane(3)
            releaseFirst.complete(Unit)

            assertEquals(1, withTimeout(5_000) { answers.receive() })
            assertEquals(2, withTimeout(5_000) { answers.receive() })
            assertEquals(2, runs)
            lane.cancel()
        }
    }

    fun testTheDebounceHoldsTheNextAnswerBackUntilAWhilePassesWithoutANewRequest() {
        runBlocking {
            val entered = Channel<Int>(Channel.UNLIMITED)
            val gates = List(2) { CompletableDeferred<Unit>() }
            var runs = 0
            val lane = laneScope.runLatestAfterCurrent<Unit>(debounce = 300.milliseconds) { _ ->
                runs += 1
                entered.trySend(runs)
                gates[runs - 1].await()
            }

            lane(Unit)
            assertEquals(1, withTimeout(5_000) { entered.receive() })
            // Asked while the first answer runs: the lane is free once that answer ends, and
            // only the debounce keeps the next answer from starting at once.
            lane(Unit)
            gates[0].complete(Unit)

            assertNull("the next answer started before the debounce passed", withTimeoutOrNull(150) { entered.receive() })
            assertTrue("the next request is still debouncing", lane.isOutstanding)
            assertEquals(2, withTimeout(5_000) { entered.receive() })
            gates[1].complete(Unit)
            lane.cancel()
        }
    }

    fun testANewRequestCancelsTheAnswerInFlight() {
        runBlocking {
            val firstEntered = CompletableDeferred<Unit>()
            val answers = Channel<Int>(Channel.UNLIMITED)
            var runs = 0
            val ask = laneScope.runLatestInsteadOfCurrent<Int> { _ ->
                runs += 1
                try {
                    if (runs == 1) {
                        firstEntered.complete(Unit)
                        awaitCancellation()
                    }
                    answers.trySend(runs)
                } catch (cancelled: CancellationException) {
                    // The cancelled run answers -1, its replacement answers its own number.
                    if (runs == 1) answers.trySend(-1)
                    throw cancelled
                }
            }

            ask(1)
            firstEntered.await()
            ask(2)

            assertEquals(-1, withTimeout(5_000) { answers.receive() })
            assertEquals(2, withTimeout(5_000) { answers.receive() })
            laneScope.cancel()
        }
    }

    fun testARequestMadeDuringAnAnswerStaysOutstandingForItsOwn() {
        runBlocking {
            val answers = Channel<Int>(Channel.UNLIMITED)
            val gates = List(2) { CompletableDeferred<Unit>() }
            var runs = 0
            val lane = laneScope.runLatestAfterCurrent<Unit> { _ ->
                runs += 1
                answers.trySend(runs)
                gates[runs - 1].await()
            }

            lane(Unit)
            assertEquals(1, withTimeout(5_000) { answers.receive() })
            assertTrue("the running answer is outstanding", lane.isOutstanding)

            lane(Unit)
            gates[0].complete(Unit)
            assertEquals(2, withTimeout(5_000) { answers.receive() })
            assertTrue("the answer of the request made meanwhile is outstanding", lane.isOutstanding)

            gates[1].complete(Unit)
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (lane.isOutstanding && System.nanoTime() < deadline) {
                kotlinx.coroutines.delay(20)
            }
            assertFalse(lane.isOutstanding)
            lane.cancel()
        }
    }

    fun testTheOutstandingFlagFollowsRequestsAndAnswers() {
        runBlocking {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val lane = laneScope.runLatestAfterCurrent<Unit> { _ ->
                entered.complete(Unit)
                release.await()
            }
            assertFalse(lane.isOutstanding)

            lane(Unit)
            assertTrue("the queued request is outstanding", lane.isOutstanding)
            entered.await()
            assertTrue("the running answer is outstanding", lane.isOutstanding)
            release.complete(Unit)

            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (lane.isOutstanding && System.nanoTime() < deadline) {
                kotlinx.coroutines.delay(20)
            }
            assertFalse(lane.isOutstanding)
            lane.cancel()
        }
    }
}
