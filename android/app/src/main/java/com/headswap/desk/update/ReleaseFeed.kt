package com.headswap.desk.update

import com.headswap.desk.BuildConfig
import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** GitHub answered, but not with what was asked for. */
internal class GitHubAnswer(val status: Int) : IOException("GitHub HTTP $status")

internal object ReleaseFeed {
    /** Enough for the newest release; the whole list is half a megabyte. */
    private const val PER_PAGE = 10
    private const val LATEST = "https://github.com/${UpdateLogic.REPO}/releases/latest"

    /** Reads the newest releases first and goes on to older ones as long as [read] asks for more. */
    fun pages(read: (JSONArray) -> Boolean) {
        for (page in 1..20) {
            val conn = connection(URL("${UpdateLogic.API_RELEASES}?per_page=$PER_PAGE&page=$page"))
            try {
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                if (conn.responseCode != 200) throw GitHubAnswer(conn.responseCode)
                val json = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                if (!read(JSONArray(json)) || conn.getHeaderField("Link")?.contains("rel=\"next\"") != true) return
            } finally {
                conn.disconnect()
            }
        }
    }

    /**
     * The newest release by its page on github.com, without its description. The interface for programs answers only 60
     * questions an hour for everyone behind one address, which a mobile network shares between many phones.
     */
    fun latest(): UpdateLogic.Release? {
        val conn = connection(URL(LATEST))
        try {
            if (conn.responseCode !in 300..399) throw GitHubAnswer(conn.responseCode)
            return UpdateLogic.releaseAt(conn.getHeaderField("Location"))
        } finally {
            conn.disconnect()
        }
    }

    fun connection(url: URL) = (url.openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "NewEra/${BuildConfig.VERSION_NAME}")
    }
}
