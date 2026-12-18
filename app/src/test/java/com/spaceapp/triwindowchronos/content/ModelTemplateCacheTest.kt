package com.spaceapp.triwindowchronos.content

import com.spaceapp.triwindowchronos.ChronosSession
import com.spaceapp.triwindowchronos.RelayEngine
import com.spaceapp.triwindowchronos.RelayLevel
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTemplateCacheTest {
    @Test
    fun eachChapterRequestsOnlyBundledModelsAndIncludesItsOwnMechanisms() {
        val plans = RelayLevel.entries.associateWith { CabinModels.stage(RelayEngine().start(it)) }
        val files = plans.values.flatten().toSet() + CabinModels.gallery
        val assets = listOf(File("src/main/assets/models"), File("app/src/main/assets/models")).first { it.isDirectory }
        for (name in files) {
            assertTrue(name, name.endsWith(".glb") && File(assets, name).isFile)
        }
        assertTrue("golden_fruit.glb" in plans.getValue(RelayLevel.ORCHARD))
        assertTrue("teacup.glb" in plans.getValue(RelayLevel.SNOW))
        assertTrue("corrupted_gear.glb" in plans.getValue(RelayLevel.GEAR))
        assertFalse("apple_tree.glb" in plans.getValue(RelayLevel.LIGHT))
        assertTrue(plans.values.all { "gaze_aura_cyan.glb" in it && "target_aura_green.glb" in it })
        val woodwork = File(assets.parentFile,"woodwork")
        for (n in listOf("objects","orchard","snow","gear","light","tower")) {
            assertTrue(n,File(woodwork,"$n.json").length()>1000)
        }
        val big = plans.getValue(RelayLevel.HUB)
        assertTrue(big.containsAll(setOf("clockwork_robot.glb","chronos_crystal.glb","fireplace_fire.glb")))
        assertFalse("oil_lamp_lit.glb" in big)
        assertEquals(setOf(RelayLevel.HUB),plans.filterValues { "snowflake.glb" in it }.keys)
        assertTrue("wall_clock.glb" in CabinModels.gallery)
        assertFalse("jigsaw_pedestal.glb" in CabinModels.gallery)
        assertTrue(plans.values.none { "jigsaw_pedestal.glb" in it })
    }

    @Test
    fun fillsAtMostFourAtOnceAndReusesWarmModels() = runBlocking {
        val cache = ModelTemplateCache<Any>()
        val names = (0..19).map { "room-$it" }.toSet()
        val progress = mutableListOf<Pair<Int, Int>>()
        var busy = 0
        var peak = 0
        var calls = 0
        suspend fun load(name: String): Any {
            assertTrue(name in names)
            ++calls
            peak = maxOf(peak, ++busy)
            yield()
            --busy
            return Any()
        }
        val loading = launch { cache.prepare(names, ::load) { done, total -> progress.add(done to total) } }
        val same = List(10) { async { cache.get("room-1", ::load) } }.awaitAll()
        loading.join()
        same.forEach { assertSame(same.first(), it) }
        assertEquals(4, peak)
        assertEquals(names.size, calls)
        assertEquals((0..20).map { it to 20 }, progress)
        cache.prepare(names, ::load) { done, total -> assertEquals(0 to 0, done to total) }
        assertEquals(names.size, calls)
    }

    @Test
    fun abandoningAChapterFinishesOnlyActiveLoadsAndDoesNotLoseHandles() = runBlocking {
        val cache = ModelTemplateCache<Any>()
        val gate = CompletableDeferred<Unit>()
        val started = mutableMapOf<String, Any>()
        val names = (0..19).map { "model-$it" }.toSet()
        val chapter = launch {
            cache.prepare(names, { key ->
                val model = Any()
                started[key] = model
                gate.await()
                model
            }) { done, _ -> assertEquals(0, done) }
            throw AssertionError("Cancelled load must not publish a scene")
        }
        yield()
        yield()
        assertEquals(4, started.size)
        chapter.cancel()
        gate.complete(Unit)
        chapter.join()
        assertTrue(chapter.isCancelled)
        assertEquals(4, started.size)
        for ((file, model) in started) assertSame(model, cache.get(file) { error("loaded twice") })
        assertNull(cache.get("retry") { null })
        val retry = Any()
        assertSame(retry, cache.get("retry") { retry })
    }

    @Test
    fun switchingRoomsDropsOldCountersAndDoesNotStartTheGameTimer() {
        val session = ChronosSession().apply { setStageVisible(true) }
        session.unpackingModels = 9 to 22
        session.tick(50)
        assertFalse(session.sceneReady)
        assertEquals(0L, session.elapsedMs)
        session.openGallery()
        assertNull(session.unpackingModels)
        session.unpackingModels = 3 to 4
        session.returnToLevelPlay()
        assertNull(session.unpackingModels)
        session.unpackingModels = 1 to 4
        session.reset(RelayLevel.SNOW)
        assertNull(session.unpackingModels)
    }
}
