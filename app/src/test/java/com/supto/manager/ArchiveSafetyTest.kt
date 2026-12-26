package com.supto.manager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveSafetyTest {
    @Test
    fun acceptsSafeZipPathsAndNormalizesWindowsSeparators() {
        assertEquals(listOf("docs", "report.pdf"), safeZipEntrySegments("docs\\report.pdf"))
        assertEquals(listOf("photos", "2026", "image.jpg"), safeZipEntrySegments("photos/2026/image.jpg"))
        assertEquals(listOf("empty-folder"), safeZipEntrySegments("empty-folder/"))
    }

    @Test
    fun rejectsAbsoluteTraversalDriveAndMalformedPaths() {
        listOf(
            "/etc/passwd",
            "../outside.txt",
            "folder/../../outside.txt",
            "C:/Windows/system.ini",
            "folder//child.txt",
            "folder/./child.txt",
            "folder/.supto_trash_hidden"
        ).forEach { path ->
            assertThrows(IllegalArgumentException::class.java) { safeZipEntrySegments(path) }
        }
    }

    @Test
    fun validatesSingleItemNames() {
        assertTrue(isSafeItemName("annual_report_2026.pdf"))
        assertFalse(isSafeItemName(".."))
        assertFalse(isSafeItemName("a/b"))
        assertFalse(isSafeItemName(".supto_trash_hidden"))
    }

    @Test
    fun parsesNewTrashMarkersWithoutLosingUnderscoresOrNumericPrefixes() {
        assertEquals(
            "2026_final_report_v2.pdf",
            parseTrashOriginalName(".supto_trash_1760000000000__2026_final_report_v2.pdf")
        )
        assertEquals(
            "report_final_v2.pdf",
            parseTrashOriginalName(".supto_trash_1760000000000_3__report_final_v2.pdf")
        )
    }

    @Test
    fun parsesLegacyTrashMarkers() {
        assertEquals(
            "report_final_v2.pdf",
            parseTrashOriginalName(".supto_trash_1760000000000_report_final_v2.pdf")
        )
        assertEquals(
            "report_final_v2.pdf",
            parseTrashOriginalName(".supto_trash_1760000000000_2_report_final_v2.pdf")
        )
        assertEquals(null, parseTrashOriginalName(".supto_trash_invalid"))
    }
}
