package com.deadshot.ai

import com.deadshot.ai.core.research.OpenScholarlyResearchRepository
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenScholarlyResearchRepositoryTest {
    @Test
    fun searchesPublicScholarlyAndGeneralWebProvidersAndReturnsCitedMetadata() {
        val urls = mutableListOf<String>()
        val repository = OpenScholarlyResearchRepository(getJson = { url ->
            urls += url
            when {
                url.startsWith("https://api.crossref.org/") -> JSONObject(
                    """{"message":{"items":[{"DOI":"10.1000/venus.1","title":["Venus atmosphere review"],"author":[{"given":"A.","family":"Smith"}],"container-title":["Planetary Science Journal"],"published-print":{"date-parts":[[2024,1,2]]},"abstract":"A review of Venus atmospheric chemistry."}]}}"""
                )
                url.startsWith("https://www.ebi.ac.uk/europepmc/") -> JSONObject(
                    """{"resultList":{"result":[{"title":"Venus atmospheric chemistry study","doi":"10.1000/venus.2","authorString":"B. Jones","journalTitle":"Space Research","pubYear":"2023","abstractText":"Sulfur chemistry and atmospheric circulation."}]}}"""
                )
                url.startsWith("https://api.gdeltproject.org/") -> JSONObject("""{"articles":[]}""")
                url.startsWith("https://api.openalex.org/") -> JSONObject(
                    """{"results":[{"id":"https://openalex.org/W123","doi":"https://doi.org/10.1000/venus.3","title":"OpenAlex Venus paper","publication_year":2025,"authorships":[{"author":{"display_name":"C. Doe"}}],"primary_location":{"source":{"display_name":"Open Space Journal"}}}]}"""
                )
                url.startsWith("https://api.semanticscholar.org/") -> JSONObject(
                    """{"data":[{"title":"Semantic Scholar Venus paper","authors":[{"name":"D. Doe"}],"year":2022,"abstract":"Venus cloud chemistry research.","externalIds":{"DOI":"10.1000/venus.4"},"venue":"Astronomy"}]}"""
                )
                url.startsWith("https://en.wikipedia.org/") -> JSONObject(
                    """{"query":{"search":[{"title":"Atmosphere of Venus","pageid":12345,"snippet":"Venus has a dense atmosphere."}]}}"""
                )
                else -> throw AssertionError("Unexpected research host: $url")
            }
        }, getArticleText = { _, _ -> "" })

        val report = kotlinx.coroutines.runBlocking { repository.search("Venus atmosphere") }

        assertEquals(6, report.providersSucceeded.size)
        assertEquals(5, report.sources.size)
        assertTrue(report.sources.any { it.doi == "10.1000/venus.1" && it.url == "https://doi.org/10.1000/venus.1" })
        assertTrue(report.sources.any { it.provider == "Europe PMC" && it.year == "2023" })
        assertTrue(report.sources.any { it.provider == "OpenAlex" && it.year == "2025" && it.authors.contains("C. Doe") })
        assertTrue(report.sources.any { it.provider == "Semantic Scholar" && it.doi == "10.1000/venus.4" })
        assertTrue(report.sources.any { it.provider == "Wikipedia (discovery only)" && it.url.endsWith("12345") })
        assertTrue(urls.all { it.startsWith("https://") })
        assertTrue(report.asPromptContext().contains("bibliographic metadata was retrieved"))
    }

    @Test
    fun deduplicatesMatchingDoiAcrossProviders() {
        val repository = OpenScholarlyResearchRepository(getJson = { url ->
            if (url.startsWith("https://api.crossref.org/")) {
                JSONObject("""{"message":{"items":[{"DOI":"10.1000/shared","title":["Shared record"],"published":{"date-parts":[[2022]]}}]}}""")
            } else {
                JSONObject("""{"resultList":{"result":[{"title":"Shared record","doi":"10.1000/shared","pubYear":"2022"}]}}""")
            }
        }, getArticleText = { _, _ -> "" })

        val report = kotlinx.coroutines.runBlocking { repository.search("shared record") }

        assertEquals(1, report.sources.size)
    }

    @Test
    fun oneProviderFailureStillReturnsPartialResultsAndWarning() {
        val repository = OpenScholarlyResearchRepository(getJson = { url ->
            if (url.startsWith("https://api.crossref.org/")) {
                JSONObject("""{"message":{"items":[{"title":["A source without DOI"]}]}}""")
            } else throw IllegalStateException("service unavailable")
        }, getArticleText = { _, _ -> "" })

        val report = kotlinx.coroutines.runBlocking { repository.search("science topic") }

        assertEquals(listOf("Crossref"), report.providersSucceeded)
        assertEquals(1, report.sources.size)
        assertTrue(report.providerWarnings.any { it.contains("Europe PMC") })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTooShortSearchQueries() {
        kotlinx.coroutines.runBlocking {
            OpenScholarlyResearchRepository(getJson = { _ -> JSONObject() }, getArticleText = { _, _ -> "" }).search("ab")
        }
    }
}
