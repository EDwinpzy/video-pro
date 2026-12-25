package com.qiubo.optimaltv

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HomeStartupPreloadTest {
    @Test fun retryBackoffLetsQueuedArtworkStartBeforeTheRetry() = runTest {
        val attempts = mutableListOf<Int>()
        val job = launch {
            preloadStartupArtwork((1..5).toList()) { image ->
                attempts.add(image)
                image == 5 || attempts.count { it == image } > 1
            }
        }
        runCurrent()
        assertTrue(5 in attempts)
        assertFalse(job.isCompleted)
        job.join()
        assertEquals(1, attempts.count { it == 5 })
        assertEquals(9, attempts.size)
    }

    @Test fun artworkCancellationStopsPendingRetries() = runTest {
        var attempts = 0
        val job = launch {
            preloadStartupArtwork(listOf("poster")) {
                attempts++
                false
            }
        }
        runCurrent()
        job.cancel()
        job.join()
        assertEquals(1, attempts)
    }

    @Test fun permanentArtworkFailureBlocksEntry() = runTest {
        var entered = false
        var attempts = 0
        try {
            preloadStartupArtwork(listOf("poster")) {
                attempts++
                false
            }
            entered = true
        } catch (_: IllegalStateException) {
            assertEquals(2, attempts)
        }
        assertFalse(entered)
    }

    @Test fun waitsForLastTabAndEveryArtworkBeforeEntry() = runTest {
        val slowTab = CompletableDeferred<Unit>()
        val artwork = CompletableDeferred<Unit>()
        var entered = false
        var images: List<String>? = null
        val job = launch {
            preloadHomeTabs(listOf("movie", "tv"), {
                if (it == "tv") slowTab.await()
                listOf("shared", it)
            }, {
                images = it
                artwork.await()
            }, { _, _ -> })
            entered = true
        }
        runCurrent()
        assertFalse(entered)
        assertEquals(null, images)
        slowTab.complete(Unit)
        runCurrent()
        assertEquals(listOf("shared", "movie", "tv"), images)
        assertFalse(entered)
        artwork.complete(Unit)
        job.join()
        assertTrue(entered)
    }

    @Test fun failureNeverEntersAndRetryRunsMissingWork() = runTest {
        var attempts = 0
        var entered = false
        var failure: Exception? = null
        suspend fun attempt() {
            preloadHomeTabs(listOf("movie"), { listOf(it) }, {
                if (++attempts == 1) error("Fictional image failure")
            }, { _, _ -> })
            entered = true
        }
        try { attempt() } catch (caught: IllegalStateException) { failure = caught }
        assertTrue(failure != null)
        assertFalse(entered)
        attempt()
        assertTrue(entered)
    }

    @Test fun cancellationOnAccountChangeNeverEntersOldContent() = runTest {
        val pending = CompletableDeferred<Unit>()
        var entered = false
        val job = launch {
            preloadHomeTabs(listOf("movie"), { pending.await(); listOf(it) }, {}, { _, _ -> })
            entered = true
        }
        runCurrent()
        job.cancel()
        pending.complete(Unit)
        job.join()
        assertFalse(entered)
    }

    @Test fun oneTabFailureWaitsForOtherTabsBeforeShowingTheError() = runTest {
        val siblingFinished = CompletableDeferred<Unit>()
        var artworkRequested = false
        var failure: Exception? = null

        try {
            preloadHomeTabs(
                categories = listOf("bad", "good"),
                loadTab = { category ->
                    if (category == "bad") error("Fictional tab failure")
                    delay(20)
                    siblingFinished.complete(Unit)
                    listOf(category)
                },
                loadArtwork = { artworkRequested = true },
                onTabReady = { _, _ -> },
            )
        } catch (caught: Exception) {
            failure = caught
        }

        assertTrue(failure is IllegalStateException)
        assertTrue(siblingFinished.isCompleted)
        assertFalse(artworkRequested)
    }

    @Test fun transientTabFailureIsRetriedBeforeShowingTheErrorScreen() = runTest {
        var calls = 0
        var reportedFailures = 0

        val result = retryStartupLoad(
            retryDelayMs = 0L,
            onFailure = { _, _ -> reportedFailures++ },
        ) {
            calls++
            if (calls == 1) error("Fictional socket timeout")
            "loaded"
        }

        assertEquals("loaded", result)
        assertEquals(2, calls)
        assertEquals(1, reportedFailures)
    }
}
