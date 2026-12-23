package com.example

import com.example.core.jarvis.ActionGrounding
import com.example.core.jarvis.ChatRouteType
import com.example.core.jarvis.ChatRouter
import com.example.core.jarvis.MusicLanguage
import com.example.core.jarvis.MusicLanguageClassifier
import com.example.core.jarvis.PendingAction
import com.example.core.jarvis.PendingActionMachine
import com.example.core.jarvis.PendingActionState
import com.example.core.jarvis.PendingFollowUpIntent
import com.example.core.jarvis.PendingPlanItem
import com.example.core.storage.SafFileScanner
import com.example.core.storage.SafPathMatcher
import com.example.data.local.database.AuthorizedFolderEntity
import com.example.data.local.database.IndexedFileEntity
import com.example.domain.model.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingActionSafTest {

    // --- Helper builders ---

    private fun folder(id: Long, uri: String, name: String) = AuthorizedFolderEntity(
        id = id,
        treeUri = uri,
        displayName = name,
        addedAt = 1L,
        lastScanAt = 0L,
        lastScanFileCount = 0,
    )

    private fun audioFile(
        id: Long,
        folderId: Long,
        uri: String,
        name: String,
        relPath: String,
        size: Long,
        sha: String? = null,
        modified: Long = 1_700_000_000_000L,
    ) = IndexedFileEntity(
        id = id,
        folderId = folderId,
        documentUri = uri,
        name = name,
        relativePath = relPath,
        extension = "mp3",
        mimeType = "audio/mpeg",
        sizeBytes = size,
        lastModified = modified,
        sha256 = sha,
        category = FileCategory.AUDIO.name,
        suggestedName = null,
        suggestedFolder = null,
        updatedAt = 1L,
    )

    // --- FIX 1: SAF Path Normalization, Subtree Coverage & Overlap Deduplication ---

    @Test
    fun safMatcherAcceptsSnaptubeAndSnaptubeAudioForNestedDownloadTarget() {
        val target = "Download/snaptube/snaptube audio"
        val snaptubeUri = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2Fsnaptube"
        val audioUri = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2Fsnaptube%2FSnapTube%20Audio"
        val picturesUri = "content://com.android.externalstorage.documents/tree/primary%3APictures"

        assertTrue(SafPathMatcher.treeCoversTarget(snaptubeUri, "snaptube", target))
        assertTrue(SafPathMatcher.treeCoversTarget(audioUri, "SnapTube Audio", target))
        assertFalse(SafPathMatcher.treeCoversTarget(picturesUri, "Pictures", target))

        val picked = SafPathMatcher.pickBestCoveringFolder(
            listOf(
                folder(1, snaptubeUri, "snaptube"),
                folder(2, audioUri, "SnapTube Audio"),
                folder(3, picturesUri, "Pictures"),
            ),
            target,
        )
        assertNotNull(picked)
        assertEquals(2L, picked?.id)
        assertEquals(
            "snaptube audio",
            SafPathMatcher.relativeSubpathInside(folder(1, snaptubeUri, "snaptube"), target),
        )
        assertEquals(
            "",
            SafPathMatcher.relativeSubpathInside(folder(2, audioUri, "SnapTube Audio"), target),
        )
    }

    @Test
    fun safMatcherDetectsOverlappingRootsAndCollapses500MirrorFiles() {
        val parent = folder(
            1,
            "content://com.android.externalstorage.documents/tree/primary%3ADownload%2Fsnaptube",
            "snaptube",
        )
        val child = folder(
            2,
            "content://com.android.externalstorage.documents/tree/primary%3ADownload%2Fsnaptube%2FSnapTube%20Audio",
            "SnapTube Audio",
        )
        val overlaps = SafPathMatcher.detectOverlappingRoots(listOf(parent, child))
        assertEquals(1, overlaps.size)
        assertEquals(1L, overlaps.first().parentFolderId)
        assertEquals(2L, overlaps.first().childFolderId)

        // Simulate 500 physical songs indexed through BOTH snaptube and SnapTube Audio roots
        val rows = mutableListOf<IndexedFileEntity>()
        var nextId = 1L
        for (i in 1..500) {
            val fname = "song_$i.mp3"
            val encodedName = "song_$i.mp3"
            val sha = "sha_%04d".format(i)
            val size = 2_000_000L + i * 100L
            rows.add(
                audioFile(
                    id = nextId++,
                    folderId = 1L,
                    uri = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2Fsnaptube/document/primary%3ADownload%2Fsnaptube%2FSnapTube%20Audio%2F$encodedName",
                    name = fname,
                    relPath = "SnapTube Audio/$fname",
                    size = size,
                    sha = sha,
                )
            )
            rows.add(
                audioFile(
                    id = nextId++,
                    folderId = 2L,
                    uri = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2Fsnaptube%2FSnapTube%20Audio/document/primary%3ADownload%2Fsnaptube%2FSnapTube%20Audio%2F$encodedName",
                    name = fname,
                    relPath = fname,
                    size = size,
                    sha = sha,
                )
            )
        }
        assertEquals(1000, rows.size)

        val unique = SafPathMatcher.dedupeCanonicalFiles(rows)
        assertEquals(500, unique.size)
        assertEquals(1000, SafPathMatcher.findOverlappingMirrorIds(rows).size)

        // Zero false duplicate SHA-256 clusters after canonical deduplication!
        val falseGroups = unique.filter { !it.sha256.isNullOrBlank() && it.sizeBytes > 0L }
            .groupBy { it.sha256!! }
            .filter { (_, g) -> g.size >= 2 }
        assertTrue("Expected 0 false duplicate groups across overlapping roots, got ${falseGroups.size}", falseGroups.isEmpty())

        // Now add ONE true distinct duplicate file (different path, same sha + size)
        val trueDup = audioFile(
            id = nextId,
            folderId = 1L,
            uri = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2Fsnaptube/document/primary%3ADownload%2Fsnaptube%2FBackup%2Fsong_1_copy.mp3",
            name = "song_1_copy.mp3",
            relPath = "Backup/song_1_copy.mp3",
            size = 2_000_100L,
            sha = "sha_0001",
        )
        val uniqueWithTrueDup = SafPathMatcher.dedupeCanonicalFiles(rows + trueDup)
        assertEquals(501, uniqueWithTrueDup.size)
        val trueGroups = uniqueWithTrueDup.filter { !it.sha256.isNullOrBlank() && it.sizeBytes > 0L }
            .groupBy { it.sha256!! }
            .filter { (_, g) -> g.size >= 2 }
        assertEquals(1, trueGroups.size)
        assertEquals(2, trueGroups.values.first().size)
    }

    // --- FIX 2: PendingAction State Machine, Follow-Up Gauntlet & Persistence Codec ---

    @Test
    fun parsesOwnerExactOrganizeByLanguageRequest() {
        val prompt = "in download folder a folder name snaptube in snaptube a folder name snaptube audio where i gave many music bangla English Hindi organise all song by language"
        val parsed = PendingActionMachine.parseOrganizeByLanguageRequest(prompt)
        assertNotNull(parsed)
        val (targetPath, categories, isByLang) = parsed!!
        assertEquals("Download/snaptube/snaptube audio", targetPath)
        assertTrue(isByLang)
        assertEquals(listOf("Bangla", "English", "Hindi", "Unknown"), categories)
    }

    @Test
    fun followUpGauntletRoutesAllShortRepliesToPendingAction() {
        val openAction = PendingAction(
            id = "pa_1",
            type = "organize_music_by_language",
            targetPath = "Download/snaptube/snaptube audio",
            state = PendingActionState.NEEDS_AUTH,
        )

        assertEquals(PendingFollowUpIntent.CheckAuthorized, PendingActionMachine.detectFollowUp("authorized", openAction))
        assertEquals(PendingFollowUpIntent.RequestScan, PendingActionMachine.detectFollowUp("scan", openAction))
        assertEquals(PendingFollowUpIntent.RequestScan, PendingActionMachine.detectFollowUp("acan", openAction))
        assertEquals(PendingFollowUpIntent.Advance, PendingActionMachine.detectFollowUp("yes", openAction))
        assertEquals(PendingFollowUpIntent.Advance, PendingActionMachine.detectFollowUp("go", openAction))
        assertEquals(PendingFollowUpIntent.Advance, PendingActionMachine.detectFollowUp("ok then do all work", openAction))
        assertEquals(PendingFollowUpIntent.Status, PendingActionMachine.detectFollowUp("what about my music", openAction))
        assertEquals(PendingFollowUpIntent.Status, PendingActionMachine.detectFollowUp("when you create", openAction))
        assertEquals(PendingFollowUpIntent.NotifyWhenDone, PendingActionMachine.detectFollowUp("notify me when done", openAction))
        assertEquals(PendingFollowUpIntent.Cancel, PendingActionMachine.detectFollowUp("cancel", openAction))
        assertEquals(PendingFollowUpIntent.ParkForNewChat, PendingActionMachine.detectFollowUp("new chat", openAction))

        // Closed action should never intercept follow-ups
        val doneAction = openAction.copy(state = PendingActionState.DONE)
        assertNull(PendingActionMachine.detectFollowUp("yes", doneAction))
    }

    @Test
    fun pendingActionCodecRoundTripsSpecialCharactersAndPlanItems() {
        val original = PendingAction(
            id = "pa_roundtrip_1",
            type = "organize_music_by_language",
            targetPath = "Download/snaptube/snaptube audio",
            matchedFolderId = 7L,
            matchedFolderUri = "content://auth/tree/primary%3ADownload%2Fsnaptube",
            matchedFolderName = "snaptube",
            categories = listOf("Bangla", "English", "Hindi", "Unknown"),
            state = PendingActionState.AWAITING_APPROVAL,
            parked = true,
            notifyOnDone = true,
            totalIndexedInScope = 42,
            receiptSummary = "Moved=2|Skipped=0\nNote=a=b\\c",
            undoOpIdsCsv = "10,11",
            planItems = listOf(
                PendingPlanItem(
                    documentUri = "content://auth/doc/a|b=c",
                    fileId = 99L,
                    fileName = "আমি তোমাকে | ভালোবাসি.mp3",
                    sizeBytes = 4_200_000L,
                    lastModified = 1_700_000_000L,
                    relativePath = "SnapTube Audio/song.mp3",
                    category = "Bangla",
                    confidence = "HIGH",
                    reason = "Bengali script detected",
                )
            ),
            createdAt = 100L,
            updatedAt = 200L,
        )

        val raw = PendingActionMachine.serialize(original)
        val restored = PendingActionMachine.deserialize(raw)
        assertEquals(original, restored)
    }

    // --- FIX 3: Action-Claim Guard Catches Observed False Promises ---

    @Test
    fun actionClaimGuardBlocksObservedFalsePromisesAndAttachesPendingStatus() {
        val active = PendingAction(
            id = "pa_guard",
            type = "organize_music_by_language",
            targetPath = "Download/snaptube/snaptube audio",
            state = PendingActionState.NEEDS_AUTH,
        )
        val falsePromises = listOf(
            "I will proceed with organizing your songs now.",
            "I'm currently organizing your music into subfolders.",
            "This process will be completed shortly.",
            "Once the organization is complete, I'll notify you.",
            "Let's get started with organizing your audio files.",
        )

        for (reply in falsePromises) {
            val guarded = ActionGrounding.guardChatActionClaim(
                replyText = reply,
                hasToolReceipt = false,
                language = "en",
                activePendingAction = active,
            )
            assertTrue("Should flag false promise: '$reply'", guarded.flagged)
            assertTrue(guarded.safeBody.contains("Waiting for folder authorization"))
            assertTrue(guarded.safeBody.contains("Zero files moved"))
        }

        // With a real receipt, guard allows output through
        val allowed = ActionGrounding.guardChatActionClaim(
            replyText = "I have moved 3 files into Bangla.",
            hasToolReceipt = true,
            activePendingAction = active,
        )
        assertFalse(allowed.flagged)
    }

    // --- FIX 4: Music Language Classifier Honesty ---

    @Test
    fun musicLanguageClassifierUsesScriptAndId3AndRefusesToGuessLatin() {
        val bnScript = MusicLanguageClassifier.classify("আমার সোনার বাংলা.mp3")
        assertEquals(MusicLanguage.BANGLA, bnScript.language)
        assertEquals("HIGH", bnScript.confidence)

        val hiScript = MusicLanguageClassifier.classify("तुम ही हो.mp3")
        assertEquals(MusicLanguage.HINDI, hiScript.language)
        assertEquals("HIGH", hiScript.confidence)

        val id3 = MusicLanguageClassifier.classify("track_01.mp3", metaLanguage = "ben")
        assertEquals(MusicLanguage.BANGLA, id3.language)
        assertEquals("HIGH", id3.confidence)

        val hiHint = MusicLanguageClassifier.classify("Arijit Singh - Kesariya.mp3")
        assertEquals(MusicLanguage.HINDI, hiHint.language)
        assertEquals("MEDIUM", hiHint.confidence)

        val bnHint = MusicLanguageClassifier.classify("Artcell - Dushshomoy.mp3")
        assertEquals(MusicLanguage.BANGLA, bnHint.language)
        assertEquals("MEDIUM", bnHint.confidence)

        val enHint = MusicLanguageClassifier.classify("Ed Sheeran - Perfect.mp3")
        assertEquals(MusicLanguage.ENGLISH, enHint.language)
        assertEquals("MEDIUM", enHint.confidence)

        // Crucial: ambiguous Latin title must NEVER be guessed as English
        val ambiguous = MusicLanguageClassifier.classify("track_download_2026_xzy.mp3")
        assertEquals(MusicLanguage.UNKNOWN, ambiguous.language)
        assertEquals("LOW", ambiguous.confidence)
    }

    // --- FIX 5: Owner Identity Typo Tolerance ---

    @Test
    fun chatRouterRoutesOwnerIdentityTyposToOwnerNameMemory() {
        val queries = listOf("who am i", "who ami i", "who m i", "who i am", "amar nam ki", "ami ke", "আমি কে")
        for (q in queries) {
            val route = ChatRouter.classify(q)
            assertEquals("Expected MEMORY for '$q'", ChatRouteType.MEMORY, route.type)
            assertEquals("recall_owner_name", route.reason)
            assertEquals("owner_name", route.deterministicRoute?.arg)
        }
    }
}
