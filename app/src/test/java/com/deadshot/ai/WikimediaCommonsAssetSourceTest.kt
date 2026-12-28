package com.deadshot.ai

import com.deadshot.ai.core.media.CreatorAssetRights
import com.deadshot.ai.core.media.CreatorTrustedAssetLibrary
import com.deadshot.ai.core.media.WikimediaCommonsAssetSource
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WikimediaCommonsAssetSourceTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun importsAllowedImageWithAttributionAndKeepsRightsUnreviewed() {
        val json = response("CC BY-SA 4.0")
        val source = WikimediaCommonsAssetSource(
            getJson = { url ->
                assertTrue(url.startsWith("https://commons.wikimedia.org/w/api.php?"))
                json
            },
            download = { url, destination, maxBytes ->
                assertTrue(url.startsWith("https://upload.wikimedia.org/wikipedia/commons/"))
                assertTrue(maxBytes > 0L)
                destination.writeBytes(PNG_SIGNATURE + byteArrayOf(1, 2, 3, 4))
            }
        )
        val assetsRoot = File(temporary.root, "project/assets")
        val imported = source.searchAndImport(
            query = "ancient astronomy",
            projectId = "commons-test01",
            assetsRoot = assetsRoot,
            limit = 3
        )

        assertEquals(1, imported.size)
        val asset = imported.single().asset
        assertEquals(CreatorAssetRights.UNREVIEWED, asset.rights)
        assertTrue(asset.licenseEvidence.orEmpty().contains("CC BY-SA 4.0"))
        assertTrue(asset.sourceReference.contains("commons.wikimedia.org/wiki/File:"))
        assertTrue(CreatorTrustedAssetLibrary(assetsRoot).resolve(asset.id).isFile)
        assertTrue(imported.single().ownerReviewRequired)
    }

    @Test
    fun importsCommonsVideoFootageWithRightsMetadataStillPendingOwnerReview() {
        val metadata = JSONObject()
            .put("LicenseShortName", JSONObject().put("value", "CC BY 4.0"))
            .put("LicenseUrl", JSONObject().put("value", "https://creativecommons.org/licenses/by/4.0/"))
            .put("Artist", JSONObject().put("value", "Example Filmmaker"))
        val media = JSONObject()
            .put("url", "https://upload.wikimedia.org/wikipedia/commons/a/a0/example.webm")
            .put("mime", "video/webm")
            .put("extmetadata", metadata)
        val page = JSONObject()
            .put("title", "File:Example.webm")
            .put("canonicalurl", "https://commons.wikimedia.org/wiki/File:Example.webm")
            .put("imageinfo", JSONArray().put(media))
        val source = WikimediaCommonsAssetSource(
            getJson = { url ->
                assertTrue(url.contains("filetype%3Avideo"))
                JSONObject().put("query", JSONObject().put("pages", JSONObject().put("124", page)))
            },
            download = { _, destination, _ ->
                destination.writeBytes(byteArrayOf(0x1a.toByte(), 0x45.toByte(), 0xdf.toByte(), 0xa3.toByte(), 1, 2, 3))
            }
        )
        val assetsRoot = File(temporary.root, "video-project/assets")
        val imported = source.searchAndImportVideos("space exploration", assetsRoot, limit = 2)

        assertEquals(1, imported.size)
        assertEquals("video/webm", imported.single().asset.mimeType)
        assertEquals(CreatorAssetRights.UNREVIEWED, imported.single().asset.rights)
        assertTrue(imported.single().asset.sourceReference.contains("Wikimedia Commons video page"))
        assertTrue(CreatorTrustedAssetLibrary(assetsRoot).resolve(imported.single().asset.id).isFile)
    }

    @Test
    fun excludesNonCommercialAndUnsupportedMimeCandidates() {
        val nonCommercial = WikimediaCommonsAssetSource(
            getJson = { response("CC BY-NC 4.0") },
            download = { _, _, _ -> throw AssertionError("Rejected candidates must not be downloaded.") }
        )
        assertTrue(nonCommercial.search("historical map").isEmpty())
        val noDerivatives = WikimediaCommonsAssetSource(
            getJson = { response("CC BY-ND 4.0") },
            download = { _, _, _ -> throw AssertionError("No-derivatives candidates must not be downloaded.") }
        )
        assertTrue(noDerivatives.search("historical map").isEmpty())
    }

    private fun response(license: String): JSONObject {
        val metadata = JSONObject()
            .put("LicenseShortName", JSONObject().put("value", license))
            .put("LicenseUrl", JSONObject().put("value", "https://creativecommons.org/licenses/by-sa/4.0/"))
            .put("Artist", JSONObject().put("value", "Example Artist"))
            .put("Credit", JSONObject().put("value", "Example archive"))
            .put("UsageTerms", JSONObject().put("value", "Attribution required"))
        val image = JSONObject()
            .put("url", "https://upload.wikimedia.org/wikipedia/commons/a/a0/example.png")
            .put("mime", "image/png")
            .put("extmetadata", metadata)
        val page = JSONObject()
            .put("title", "File:Example.png")
            .put("canonicalurl", "https://commons.wikimedia.org/wiki/File:Example.png")
            .put("imageinfo", JSONArray().put(image))
        return JSONObject().put(
            "query",
            JSONObject().put("pages", JSONObject().put("123", page))
        )
    }

    private companion object {
        val PNG_SIGNATURE = byteArrayOf(
            0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a
        )
    }
}
