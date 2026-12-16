package com.spaceapp.triwindowchronos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChronosProgressTest {
    @Test
    fun defaultSnapshotUsesExpectedValues() {
        val snapshot: ProgressSnapshot = ProgressSnapshot()

        assertTrue(snapshot.collected.isEmpty())
        assertTrue(snapshot.assembled.isEmpty())
        assertEquals(RelayLevel.BRIDGE, snapshot.currentLevel)
        assertFalse(snapshot.audioMuted)
    }

    @Test
    fun encodeDecodeRoundtripPreservesFullSnapshot() {
        val snapshot: ProgressSnapshot = ProgressSnapshot(
            collected = setOf(RelayLevel.BRIDGE, RelayLevel.KETTLE, RelayLevel.KEY, RelayLevel.TREE),
            assembled = setOf(RelayLevel.BRIDGE, RelayLevel.KEY),
            currentLevel = RelayLevel.TREE,
            audioMuted = true,
        )

        val encoded: String = ProgressCodec.encode(snapshot)

        assertEquals(
            "collected=0,1,2,3\nassembled=0,3\nlevel=2\nmuted=true\nbest=\ncontrols=false",
            encoded,
        )
        assertEquals(snapshot, ProgressCodec.decode(encoded))
    }

    @Test
    fun encodeDecodeRoundtripSupportsEmptyCollections() {
        val snapshot: ProgressSnapshot = ProgressSnapshot(
            collected = emptySet(),
            assembled = emptySet(),
            currentLevel = RelayLevel.KETTLE,
            audioMuted = false,
        )

        val encoded: String = ProgressCodec.encode(snapshot)

        assertEquals(0, ProgressCodec.decode(encoded).collected.size)
        assertEquals(0, ProgressCodec.decode(encoded).assembled.size)
        assertEquals(RelayLevel.KETTLE, ProgressCodec.decode(encoded).currentLevel)
        assertFalse(ProgressCodec.decode(encoded).audioMuted)
    }

    @Test
    fun decodeNullBlankAndGarbageFallsBackToDefaults() {
        assertEquals(ProgressSnapshot(), ProgressCodec.decode(null))
        assertEquals(ProgressSnapshot(), ProgressCodec.decode(""))
        assertEquals(ProgressSnapshot(), ProgressCodec.decode("   \n\t "))
        assertEquals(ProgressSnapshot(), ProgressCodec.decode("not a snapshot"))
        assertEquals(ProgressSnapshot(), ProgressCodec.decode("collected\nassembled=\nlevel=abc\nmuted=maybe"))
    }

    @Test
    fun decodeDropsAssembledEntriesNotInCollected() {
        val text: String = "collected=0,2\nassembled=0,1,2,3\nlevel=1\nmuted=false"

        val decoded: ProgressSnapshot = ProgressCodec.decode(text)

        // ordinals: 0 = BRIDGE, 1 = KETTLE, 2 = TREE, 3 = KEY
        assertEquals(setOf(RelayLevel.BRIDGE, RelayLevel.TREE), decoded.collected)
        assertEquals(setOf(RelayLevel.BRIDGE, RelayLevel.TREE), decoded.assembled)
        assertEquals(RelayLevel.KETTLE, decoded.currentLevel)
        assertFalse(decoded.audioMuted)
    }

    @Test
    fun decodePartiallyValidTextKeepsValidFieldsAndDefaultsInvalidOnes() {
        val text: String = "collected=0,99,abc,2\nassembled=1,-1,2\nlevel=42\nmuted=true"

        val decoded: ProgressSnapshot = ProgressCodec.decode(text)

        assertEquals(setOf(RelayLevel.BRIDGE, RelayLevel.TREE), decoded.collected)
        assertEquals(setOf(RelayLevel.TREE), decoded.assembled)
        assertEquals(RelayLevel.BRIDGE, decoded.currentLevel)
        assertTrue(decoded.audioMuted)
    }

    @Test
    fun decodeIgnoresUnknownKeysAndExtraWhitespace() {
        val text: String = "  collected = 0, 1 \nunknown=xxx\nlevel= 2 \nmuted=TRUE\nextra=value=1"

        val decoded: ProgressSnapshot = ProgressCodec.decode(text)

        assertEquals(setOf(RelayLevel.BRIDGE, RelayLevel.KETTLE), decoded.collected)
        assertTrue(decoded.assembled.isEmpty())
        assertEquals(RelayLevel.TREE, decoded.currentLevel)
        assertTrue(decoded.audioMuted)
    }

    @Test
    fun inMemoryStoreReturnsLastSavedSnapshot() {
        val store: ProgressStore = InMemoryProgressStore()
        assertEquals(ProgressSnapshot(), store.load())

        val first: ProgressSnapshot = ProgressSnapshot(
            collected = setOf(RelayLevel.BRIDGE),
            assembled = setOf(RelayLevel.BRIDGE),
            currentLevel = RelayLevel.KETTLE,
            audioMuted = true,
        )
        store.save(first)
        assertEquals(first, store.load())

        val second: ProgressSnapshot = ProgressSnapshot(
            collected = setOf(RelayLevel.BRIDGE, RelayLevel.KETTLE),
            currentLevel = RelayLevel.KEY,
        )
        store.save(second)
        assertEquals(second, store.load())
    }

    @Test
    fun inMemoryStoreHonorsInitialSnapshot() {
        val initial: ProgressSnapshot = ProgressSnapshot(
            collected = setOf(RelayLevel.TREE),
            assembled = setOf(RelayLevel.TREE),
            currentLevel = RelayLevel.TREE,
            audioMuted = true,
        )
        val store: ProgressStore = InMemoryProgressStore(initial)

        assertEquals(initial, store.load())
    }

    @Test
    fun bestTimesRoundTripAndMalformedEntriesAreIgnored() {
        val snapshot = ProgressSnapshot(
            collected = setOf(RelayLevel.BRIDGE, RelayLevel.KEY),
            assembled = setOf(RelayLevel.BRIDGE),
            currentLevel = RelayLevel.KEY,
            audioMuted = true,
            bestTimesMs = mapOf(RelayLevel.BRIDGE to 83_400L, RelayLevel.KEY to 51_200L),
        )
        assertEquals(snapshot, ProgressCodec.decode(ProgressCodec.encode(snapshot)))

        val partial = ProgressCodec.decode("collected=0,2\nbest=0:83400,2:-5,x:1,99:7,1:abc,3\nlevel=1")
        assertEquals(mapOf(RelayLevel.BRIDGE to 83_400L), partial.bestTimesMs)
        assertEquals(RelayLevel.KETTLE, partial.currentLevel)
    }

}
