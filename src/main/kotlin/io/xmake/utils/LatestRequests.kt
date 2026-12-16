/*!A Xmake integration in IntelliJ IDEA/Clion
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Copyright (C) 2015-present, Xmake Open Source Community.
 */
package io.xmake.utils

import kotlin.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** The trigger of one request lane that answers the newest request only: the requests
 *  conflate, so a burst of them becomes one answer of the last one, and a
 *  request made while an answer runs is answered next, once that answer ends.
 *  [debounce] holds every answer back until [debounce] has passed without a new request. */
@OptIn(FlowPreview::class)
internal class LatestRequests<K : Any>(
    scope: CoroutineScope,
    debounce: Duration = Duration.ZERO,
    private val answer: suspend (K) -> Unit,
) : (K) -> Unit {
    // Two requests with the same key (including Unit) are still distinct refreshes.
    private class Request<K>(val key: K)

    private val latest = MutableStateFlow<Request<K>?>(null)

    private val lane = scope.launch {
        val arrivals = latest.filterNotNull()
        (if (debounce > Duration.ZERO) arrivals.debounce(debounce) else arrivals).collect { request ->
            try {
                answer(request.key)
            } catch (cancelled: CancellationException) {
                // An aborted command must not disable future refreshes.
                if (!currentCoroutineContext().isActive) throw cancelled
            } finally {
                // A newer request may already be waiting inside debounce.
                latest.compareAndSet(request, null)
            }
        }
    }.also { job -> job.invokeOnCompletion { latest.value = null } }

    /** Asks for [request]; the newest one wins. */
    override fun invoke(request: K) {
        latest.value = Request(request)
        if (!lane.isActive) latest.value = null
    }

    /** Whether a request was asked for and is not answered yet. */
    val isOutstanding: Boolean
        get() = latest.value != null

    /** Ends the lane; a request arriving afterwards answers nothing. */
    fun cancel() {
        lane.cancel()
    }
}

/** Answers [block] with the newest request, letting the answer in flight finish first: a
 *  request made while one runs starts the next answer with it once that answer ends. */
internal fun <K : Any> CoroutineScope.runLatestAfterCurrent(
    debounce: Duration = Duration.ZERO,
    block: suspend (K) -> Unit,
): LatestRequests<K> = LatestRequests(this, debounce, block)

/** Answers [block] with the newest request, cancelling the answer still in flight. */
internal fun <K : Any> CoroutineScope.runLatestInsteadOfCurrent(
    block: suspend (K) -> Unit,
): (K) -> Unit {
    val requests = Channel<K>(Channel.CONFLATED)
    launch { requests.consumeAsFlow().collectLatest { request -> block(request) } }
    return { request -> requests.trySend(request) }
}
