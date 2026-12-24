package com.qiubo.optimaltv.player

import androidx.room.Room
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.qiubo.optimaltv.data.db.AppDb
import com.qiubo.optimaltv.data.model.LineInfo
import com.qiubo.optimaltv.data.prefs.SettingsStore
import com.qiubo.optimaltv.data.repo.VodRepository
import com.qiubo.optimaltv.auth.DongpianAuthException
import com.qiubo.optimaltv.data.model.OfficialPlaybackBinding
import com.qiubo.optimaltv.data.source.DongpianPlaybackProtocol
import org.json.JSONObject
import com.qiubo.optimaltv.ui.player.PlayerUiState
import com.qiubo.optimaltv.ui.player.PlayerViewModel
import com.qiubo.optimaltv.playback.EnginePlayState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Real VM coroutine with a controlled alternate resolver; no internet or real media required. */
class VodPrefetchFailureTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var db: AppDb
    private lateinit var settings: SettingsStore
    private lateinit var vm: PlayerViewModel
    private lateinit var repo: VodRepository
    private val store = ViewModelStore()
    private val failedAttempt = CountDownLatch(1)
    private val nextResolved = CountDownLatch(1)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDb::class.java).build()
        settings = SettingsStore(context)
        repo = VodRepository(settings, OkHttpClient(), context)
        instrumentation.runOnMainSync {
            vm = PlayerViewModel("douban:fixture", 0, repo, db, settings, autoBoot = false)
            store.put("player", vm)
            @Suppress("UNCHECKED_CAST")
            val state = PlayerViewModel::class.java.getDeclaredField("_ui").apply { isAccessible = true }
                .get(vm) as MutableStateFlow<PlayerUiState>
            state.value = vm.ui.value.copy(
                title = "current playable film", isLive = false, isPlaying = true,
                playState = EnginePlayState.READY, positionMs = 180_000L,
                lines = listOf(
                    LineInfo("douban:fixture", "current", "https://example.com/current.m3u8"),
                    LineInfo("douban:fixture", "unavailable alternate", "", "fixture|dead-line|0"),
                    LineInfo("douban:fixture", "next alternate", "", "fixture|good-line|0"),
                ),
            )
        }
    }

    @After fun tearDown() {
        instrumentation.runOnMainSync { store.clear() }
        db.close()
    }

    @Test fun unavailableAlternateCannotCrashCurrentPlaybackAndNextLineStillPrefetches() {
        instrumentation.runOnMainSync {
            vm.prefetchLines(::resolveAlternate)
        }
        assertTrue("unavailable alternate must be attempted", failedAttempt.await(12, TimeUnit.SECONDS))
        assertTrue("failure must not abort the remaining optional prefetches", nextResolved.await(12, TimeUnit.SECONDS))
        instrumentation.runOnMainSync {
            assertEquals(0, vm.ui.value.activeLine)
            assertEquals(180_000L, vm.ui.value.positionMs)
            assertEquals(EnginePlayState.READY, vm.ui.value.playState)
            assertTrue(vm.ui.value.isPlaying)
        }
    }

    @Test fun clearedSessionDoesNotContinuePrefetching() {
        instrumentation.runOnMainSync {
            vm.prefetchLines(::resolveAlternate)
            store.clear()
        }
        assertFalse("cancelled session must not resolve an alternate", failedAttempt.await(4, TimeUnit.SECONDS))
        assertEquals(1L, nextResolved.count)
    }

    private suspend fun resolveAlternate(line: LineInfo) {
        when (line.playRef) {
            "fixture|dead-line|0" -> {
                failedAttempt.countDown()
                throw java.io.IOException("Unavailable alternate")
            }
            "fixture|good-line|0" -> nextResolved.countDown()
        }
    }

    @Test fun selectedSourceFailureStillReachesCaller() = runBlocking {
        val raw = JSONObject().put("id", "fixture").put("resolve_mode", "direct")
            .put("url", "https://example.com/video.m3u8")
        val missing = requireNotNull(DongpianPlaybackProtocol.parseLine(raw, 0)).copy(url = "")
        val binding = OfficialPlaybackBinding("fixture", 0, 1, "movie", missing)
        try {
            repo.resolvePlayUrl(LineInfo("fixture", "missing", "", official = binding))
            fail("Selected source failures must remain visible")
        } catch (failure: DongpianAuthException) {
            assertEquals("playback_line_url_missing", failure.wireCode)
        }
    }
}
