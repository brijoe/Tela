package app.tela.core.data

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.net.HttpURLConnection
import java.net.URL

/** Result of a GitHub Releases check. Never carries raw feed bodies beyond trimmed release notes. */
sealed interface UpdateCheckResult {
    data object UpToDate : UpdateCheckResult
    data class UpdateAvailable(val version: String, val url: String, val notes: String) : UpdateCheckResult
    data object NoRelease : UpdateCheckResult
    data object RateLimited : UpdateCheckResult
    data object NetworkError : UpdateCheckResult
}

object UpdateChecker {
    // The Atom feed is served by the website, not the API, so it is not subject to the
    // 60/hour unauthenticated API limit that routinely breaks shared-NAT clients.
    private const val FEED = "https://github.com/brijoe/Tela/releases.atom"
    private const val RELEASES_PAGE = "https://github.com/brijoe/Tela/releases"
    private val SEMVER = Regex("""^v?(\d+)\.(\d+)\.(\d+)$""")
    private val HTML_TAG = Regex("<[^>]+>")

    /** Blocking network call; run off the main thread. */
    fun check(currentVersion: String): UpdateCheckResult {
        val current = parseSemver(currentVersion) ?: return UpdateCheckResult.NetworkError
        val connection = try {
            URL(FEED).openConnection() as HttpURLConnection
        } catch (_: Exception) {
            return UpdateCheckResult.NetworkError
        }
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("Accept", "application/atom+xml")
        connection.setRequestProperty("User-Agent", "Tela")
        return try {
            when (connection.responseCode) {
                403, 429 -> UpdateCheckResult.RateLimited
                404 -> UpdateCheckResult.NoRelease
                200 -> {
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    parseFeed(body, current)
                }
                else -> UpdateCheckResult.NetworkError
            }
        } catch (_: Exception) {
            UpdateCheckResult.NetworkError
        } finally {
            connection.disconnect()
        }
    }

    fun releasesPage(): String = RELEASES_PAGE

    private fun parseFeed(body: String, current: List<Int>): UpdateCheckResult {
        val parser = try {
            XmlPullParserFactory.newInstance().newPullParser()
        } catch (_: Exception) {
            return UpdateCheckResult.NetworkError
        }
        parser.setInput(body.reader())
        var event = parser.eventType
        var inEntry = false
        var candidateTag: String? = null
        var candidateUrl: String? = null
        var candidateNotes: String? = null
        var sawContent = false
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "entry" -> {
                        inEntry = true
                        candidateTag = null
                        candidateUrl = null
                        candidateNotes = null
                        sawContent = false
                    }
                    "link" -> if (inEntry && parser.getAttributeValue(null, "rel") == "alternate") {
                        val href = parser.getAttributeValue(null, "href").orEmpty()
                        if (href.contains("/releases/tag/") && candidateUrl == null) {
                            candidateTag = href.substringAfterLast('/')
                            candidateUrl = href
                        }
                    }
                    "content" -> if (inEntry && !sawContent) {
                        candidateNotes = stripHtml(parser.nextText())
                        sawContent = true
                    }
                }
                XmlPullParser.END_TAG -> if (parser.name == "entry") {
                    val tag = candidateTag
                    val url = candidateUrl
                    val latest = tag?.let { parseSemver(it) }
                    if (latest != null && url != null && isValidReleaseUrl(url)) {
                        return if (isNewer(latest, current)) {
                            UpdateCheckResult.UpdateAvailable(
                                version = tag.removePrefix("v"),
                                url = url,
                                notes = candidateNotes.orEmpty(),
                            )
                        } else {
                            UpdateCheckResult.UpToDate
                        }
                    }
                    inEntry = false
                }
            }
            event = parser.next()
        }
        return UpdateCheckResult.NoRelease
    }

    private fun parseSemver(tag: String): List<Int>? {
        val match = SEMVER.matchEntire(tag.trim()) ?: return null
        return runCatching {
            listOf(match.groupValues[1].toInt(), match.groupValues[2].toInt(), match.groupValues[3].toInt())
        }.getOrNull()
    }

    private fun isNewer(latest: List<Int>, current: List<Int>): Boolean {
        for (i in 0 until 3) {
            if (latest[i] != current[i]) return latest[i] > current[i]
        }
        return false
    }

    private fun isValidReleaseUrl(url: String): Boolean = runCatching {
        val parsed = URL(url)
        parsed.protocol == "https" && parsed.host == "github.com" && parsed.path.startsWith("/brijoe/Tela/releases/tag/")
    }.getOrDefault(false)

    private fun stripHtml(html: String): String = html
        .replace(HTML_TAG, " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
