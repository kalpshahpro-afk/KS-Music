package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.ReplayGainMode
import com.example.audio.defaultFlatBands
import com.example.audio.encodeBandsPayload
import com.example.backup.BackupJsonCodec
import com.example.backup.BackupParseResult
import com.example.backup.BackupRestoreManager
import com.example.backup.BackupTrackMatcher
import com.example.backup.BackupTrackRef
import com.example.backup.RestoreMode
import com.example.data.AudioSettingsStore
import com.example.data.EqPresetEntity
import com.example.data.KsMusicDatabase
import com.example.data.LyricsEntity
import com.example.data.OutputProfileEntity
import com.example.data.PlaylistEntity
import com.example.data.PlaylistTrackCrossRef
import com.example.data.TrackEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase7BackupRestoreTest {

    private lateinit var context: Context
    private lateinit var sourceDb: KsMusicDatabase
    private lateinit var targetDb: KsMusicDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        sourceDb = Room.inMemoryDatabaseBuilder(context, KsMusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        targetDb = Room.inMemoryDatabaseBuilder(context, KsMusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        sourceDb.close()
        targetDb.close()
    }

    @Test
    fun `export to import round trip preserves playlists order, favorites, presets, profiles, lyrics offsets, play stats, and excludes lyrics text`() = runBlocking {
        // Seed source DB
        val track1Id = sourceDb.trackDao().insertIgnore(
            TrackEntity(
                contentUri = "content://media/audio/101",
                title = "Nocturne in Glass",
                artist = "Studio Ensemble",
                album = "Midnight Sessions",
                durationMs = 215_000L,
                audioFormat = "FLAC",
                isFavorite = true,
                playCount = 14,
                lastPlayedAt = 1_700_000_100L
            )
        )
        val track2Id = sourceDb.trackDao().insertIgnore(
            TrackEntity(
                contentUri = "ksyt://track/abc12345678",
                title = "Velvet Horizon",
                artist = "Neon Brass",
                album = "YouTube Music",
                durationMs = 184_000L,
                audioFormat = "YT",
                isRemote = true,
                remoteVideoId = "abc12345678",
                isFavorite = false,
                playCount = 7,
                lastPlayedAt = 1_700_000_200L
            )
        )
        val track3Id = sourceDb.trackDao().insertIgnore(
            TrackEntity(
                contentUri = "content://media/audio/old_saf_uri_999",
                title = "Subterranean Pulse",
                artist = "The Analog Trio",
                album = "Deep Cut",
                durationMs = 240_000L,
                audioFormat = "WAV",
                isFavorite = true,
                playCount = 3,
                lastPlayedAt = 1_700_000_300L
            )
        )

        val playlistId = sourceDb.playlistDao().insertPlaylist(
            PlaylistEntity(name = "Late Night Mastering", createdAt = 1_700_000_000L)
        )
        sourceDb.playlistDao().replacePlaylistOrder(playlistId, listOf(track3Id, track1Id, track2Id))

        val presetId = sourceDb.eqPresetDao().insertPreset(
            EqPresetEntity(
                name = "Warm Ribbon",
                bandsPayload = encodeBandsPayload(defaultFlatBands()),
                bassBoost = 0.4f,
                treble = 0.6f,
                preAmpDb = -2.5f,
                stereoWidth = 1.15f,
                createdAt = 1_700_000_050L
            )
        )
        sourceDb.outputProfileDao().upsertProfile(
            OutputProfileEntity(
                outputKey = "BLUETOOTH:Sony WH-1000XM5",
                outputType = "BLUETOOTH",
                displayName = "Sony WH-1000XM5",
                presetId = "custom_$presetId",
                presetName = "Warm Ribbon",
                updatedAt = 1_700_000_060L
            )
        )
        // Lyrics with BOTH cached text and offset — backup must include ONLY the offset, NOT text
        sourceDb.lyricsDao().upsertLyrics(
            LyricsEntity(
                trackId = track1Id,
                synced = true,
                text = "[00:01.00] Secret cached lyric line",
                offsetMs = -450L,
                source = "Embedded"
            )
        )

        val settingsStore = AudioSettingsStore(context)
        settingsStore.setCrossfadeDurationSec(4)
        settingsStore.setReplayGainMode(ReplayGainMode.ALBUM)
        settingsStore.setYoutubeMusicEnabled(false)

        val sourceManager = BackupRestoreManager(sourceDb, settingsStore)
        val json = sourceManager.exportBackupJson(appVersion = "1.0.0")

        // Verify cached lyrics text and queue are NOT in JSON
        assertFalse(json.contains("Secret cached lyric line"))
        assertFalse(json.contains("\"queue\""))

        val parsed = BackupJsonCodec.decodeAndValidate(json)
        assertTrue(parsed is BackupParseResult.Valid)
        val payload = (parsed as BackupParseResult.Valid).payload

        // Populate target DB simulating reinstall:
        // - track1 keeps same contentUri
        // - track2 has a different contentUri (downloaded locally) but same remoteVideoId
        // - track3 has a brand-new SAF URI and slightly different formatting/duration (+1.5s)
        val t1New = targetDb.trackDao().insertIgnore(
            TrackEntity(
                contentUri = "content://media/audio/101",
                title = "Nocturne in Glass",
                artist = "Studio Ensemble",
                album = "Midnight Sessions",
                durationMs = 215_000L,
                audioFormat = "FLAC"
            )
        )
        val t2New = targetDb.trackDao().insertIgnore(
            TrackEntity(
                contentUri = "file:///storage/downloads/velvet.m4a",
                title = "Velvet Horizon (Offline)",
                artist = "Neon Brass",
                album = "Downloads",
                durationMs = 184_000L,
                audioFormat = "M4A",
                isRemote = false,
                remoteVideoId = "abc12345678"
            )
        )
        val t3New = targetDb.trackDao().insertIgnore(
            TrackEntity(
                contentUri = "content://com.android.externalstorage/new_saf_777",
                title = "  subterranean   pulse  ",
                artist = "the analog trio",
                album = "Deep Cut",
                durationMs = 241_500L, // +1.5s within +/- 2s tolerance
                audioFormat = "WAV"
            )
        )

        // Ensure YT music stays OFF even if someone tampers with backup JSON
        val tamperedRoot = JSONObject(json)
        tamperedRoot.getJSONObject("settings").put("youtubeMusicEnabled", true)
        val tamperedPayload = (BackupJsonCodec.decodeAndValidate(tamperedRoot.toString()) as BackupParseResult.Valid).payload

        val targetManager = BackupRestoreManager(targetDb, settingsStore)
        val summary = targetManager.restoreBackup(tamperedPayload, RestoreMode.REPLACE)

        assertEquals(1, summary.playlistsRestored)
        assertEquals(3, summary.tracksMatched)
        assertEquals(0, summary.tracksUnmatched)
        assertEquals("Restored 1 playlists, 3 tracks matched, 0 unmatched", summary.formatSummaryMessage())

        // Verify playlist order preserved: t3New, t1New, t2New
        val restoredPlaylists = targetDb.playlistDao().getAllPlaylistsSnapshot()
        assertEquals(1, restoredPlaylists.size)
        val orderedRefs = targetDb.playlistDao().getAllCrossRefsSnapshot()
            .filter { it.playlistId == restoredPlaylists[0].id }
            .sortedBy { it.sortOrder }
        assertEquals(listOf(t3New, t1New, t2New), orderedRefs.map { it.trackId })

        // Verify favorites & play stats restored
        val restoredT1 = targetDb.trackDao().getTrackById(t1New)!!
        val restoredT2 = targetDb.trackDao().getTrackById(t2New)!!
        val restoredT3 = targetDb.trackDao().getTrackById(t3New)!!
        assertTrue(restoredT1.isFavorite)
        assertFalse(restoredT2.isFavorite)
        assertTrue(restoredT3.isFavorite)
        assertEquals(14, restoredT1.playCount)
        assertEquals(7, restoredT2.playCount)
        assertEquals(3, restoredT3.playCount)
        assertEquals(1_700_000_100L, restoredT1.lastPlayedAt)

        // Verify lyrics offset restored with blank text (not cached text)
        val restoredLyrics = targetDb.lyricsDao().getLyricsForTrack(t1New)
        assertNotNull(restoredLyrics)
        assertEquals(-450L, restoredLyrics!!.offsetMs)
        assertEquals("", restoredLyrics.text)

        // Verify custom preset & remapped output profile
        val restoredPresets = targetDb.eqPresetDao().getAllPresetsSnapshot()
        assertEquals(1, restoredPresets.size)
        val restoredProfile = targetDb.outputProfileDao().getProfileForOutput("BLUETOOTH:Sony WH-1000XM5")
        assertNotNull(restoredProfile)
        assertEquals("custom_${restoredPresets[0].id}", restoredProfile!!.presetId)

        // Verify YT Music toggle was NEVER auto-enabled
        val finalSettings = settingsStore.settingsFlow.first()
        assertFalse(finalSettings.youtubeMusicEnabled)
        assertEquals(4, finalSettings.crossfadeDurationSec)
        assertEquals(ReplayGainMode.ALBUM, finalSettings.replayGainMode)
    }

    @Test
    fun `track matcher enforces 3-tier fallback order and 2 second duration tolerance`() {
        val tUri = TrackEntity(
            id = 1L,
            contentUri = "content://audio/exact",
            title = "Completely Different",
            artist = "Someone Else",
            album = "Test Album",
            durationMs = 999_000L,
            audioFormat = "FLAC"
        )
        val tVid = TrackEntity(
            id = 2L,
            contentUri = "file:///new/path.m4a",
            title = "Renamed Local File",
            artist = "Unknown",
            album = "Test Album",
            durationMs = 150_000L,
            audioFormat = "M4A",
            remoteVideoId = "dQw4w9WgXcQ"
        )
        val tMeta = TrackEntity(
            id = 3L,
            contentUri = "content://audio/new_saf_id",
            title = "Echoes of Glass!",
            artist = "A. K. Studio",
            album = "Test Album",
            durationMs = 200_000L,
            audioFormat = "MP3"
        )

        val matcher = BackupTrackMatcher.IndexedMatcher(listOf(tUri, tVid, tMeta))

        // Tier 1: contentUri match takes precedence
        val m1 = matcher.findMatch(
            BackupTrackRef(
                contentUri = "content://audio/exact",
                remoteVideoId = "dQw4w9WgXcQ",
                title = "Echoes of Glass",
                artist = "A. K. Studio",
                durationMs = 200_000L
            )
        )
        assertEquals(1L, m1?.id)

        // Tier 2: remoteVideoId fallback when contentUri changed
        val m2 = matcher.findMatch(
            BackupTrackRef(
                contentUri = "ksyt://track/dQw4w9WgXcQ",
                remoteVideoId = "dQw4w9WgXcQ",
                title = "Original YT Title",
                artist = "Artist",
                durationMs = 150_000L
            )
        )
        assertEquals(2L, m2?.id)

        // Tier 3: normalized title + artist + duration within +/- 2000ms
        val m3 = matcher.findMatch(
            BackupTrackRef(
                contentUri = "content://audio/old_saf_id",
                remoteVideoId = null,
                title = "  echoes of glass ",
                artist = "a k studio",
                durationMs = 201_900L
            )
        )
        assertEquals(3L, m3?.id)

        // Reject when duration differs by > 2000ms
        val mTooFar = matcher.findMatch(
            BackupTrackRef(
                contentUri = "content://audio/old_saf_id",
                remoteVideoId = null,
                title = "Echoes of Glass",
                artist = "A. K. Studio",
                durationMs = 202_500L
            )
        )
        assertNull(mTooFar)
    }

    @Test
    fun `unmatched entries are saved and resolve automatically when tracks are imported later`() = runBlocking {
        // Export from source with 1 track in a playlist + favorite + play stat + lyrics offset
        val tId = sourceDb.trackDao().insertIgnore(
            TrackEntity(
                contentUri = "content://old/1",
                title = "Future Import Track",
                artist = "Ambient Duo",
                album = "Test Album",
                durationMs = 190_000L,
                audioFormat = "FLAC",
                isFavorite = true,
                playCount = 9,
                lastPlayedAt = 1_700_005_000L
            )
        )
        val plId = sourceDb.playlistDao().insertPlaylist(PlaylistEntity(name = "Saved Gems", createdAt = 100L))
        sourceDb.playlistDao().addTrackToPlaylist(
            PlaylistTrackCrossRef(playlistId = plId, trackId = tId, sortOrder = 0, addedAt = 100L)
        )
        sourceDb.lyricsDao().upsertLyrics(
            LyricsEntity(trackId = tId, synced = true, text = "[00:02.00] Hi", offsetMs = 300L, source = "LRC")
        )

        val json = BackupRestoreManager(sourceDb, null).exportBackupJson("1.0.0")
        val payload = (BackupJsonCodec.decodeAndValidate(json) as BackupParseResult.Valid).payload

        // Restore into EMPTY target DB
        val targetManager = BackupRestoreManager(targetDb, null)
        val summary = targetManager.restoreBackup(payload, RestoreMode.MERGE)
        assertEquals(1, summary.playlistsRestored)
        assertEquals(0, summary.tracksMatched)
        assertEquals(1, summary.tracksUnmatched)
        assertEquals(4, targetDb.pendingBackupDao().getAllPending().size) // playlist + fav + stat + offset

        // Later, user imports the track with a new SAF URI
        val newTrackId = targetDb.trackDao().insertIgnore(
            TrackEntity(
                contentUri = "content://new_device/99",
                title = "Future Import Track",
                artist = "Ambient Duo",
                album = "Test Album",
                durationMs = 190_800L,
                audioFormat = "FLAC"
            )
        )

        val resolved = targetManager.resolvePendingEntriesAgainstLibrary()
        assertEquals(4, resolved)
        assertTrue(targetDb.pendingBackupDao().getAllPending().isEmpty())

        val resolvedTrack = targetDb.trackDao().getTrackById(newTrackId)!!
        assertTrue(resolvedTrack.isFavorite)
        assertEquals(9, resolvedTrack.playCount)
        assertEquals(1_700_005_000L, resolvedTrack.lastPlayedAt)
        assertEquals(300L, targetDb.lyricsDao().getLyricsForTrack(newTrackId)?.offsetMs)

        val restoredPl = targetDb.playlistDao().getAllPlaylistsSnapshot().single()
        val refs = targetDb.playlistDao().getAllCrossRefsSnapshot().filter { it.playlistId == restoredPl.id }
        assertEquals(listOf(newTrackId), refs.map { it.trackId })
    }

    @Test
    fun `rejects corrupt json, wrong format, and unsupported future schema versions`() {
        assertTrue(BackupJsonCodec.decodeAndValidate("") is BackupParseResult.Invalid)
        assertTrue(BackupJsonCodec.decodeAndValidate("{not valid json") is BackupParseResult.Invalid)
        assertTrue(
            BackupJsonCodec.decodeAndValidate("""{"format":"other_app","schemaVersion":1}""")
                is BackupParseResult.Invalid
        )
        val future = BackupJsonCodec.decodeAndValidate(
            """{"format":"ks_music_backup","schemaVersion":99}"""
        )
        assertTrue(future is BackupParseResult.Invalid)
        assertTrue((future as BackupParseResult.Invalid).friendlyMessage.contains("v99"))
    }
}
