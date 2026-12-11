package com.researchradar.app.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val status: Int, val errorName: String, message: String) : IOException(message) {
    val isChallenge get() = errorName == "ChallengeRequiredError"
    val isAuth get() = status == 401 || errorName == "TokenExpiredError"
}

/** Minimal client for the OpenReview API v2. All calls block; run them off the main thread. */
class OpenReviewClient(var token: String? = null) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private fun execute(builder: Request.Builder, authenticated: Boolean): JSONObject {
        builder.header("User-Agent", "ResearchRadar/0.1 (Android)")
        builder.header("Accept", "application/json")
        if (authenticated) token?.let { builder.header("Authorization", "Bearer $it") }
        var attempt = 0
        while (true) {
            http.newCall(builder.build()).execute().use { resp ->
                val body = resp.body.string()
                if (resp.isSuccessful) return JSONObject(body)
                if (resp.code == 429 && attempt < 3) {
                    val wait = resp.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 60) ?: (5L * (attempt + 1))
                    Thread.sleep(wait * 1000)
                    attempt++
                    return@use
                }
                val err = runCatching { JSONObject(body) }.getOrNull()
                throw ApiException(
                    resp.code,
                    err?.optString("name").orEmpty(),
                    err?.optString("message")?.ifEmpty { null } ?: "HTTP ${resp.code}",
                )
            }
        }
    }

    private fun get(path: String, params: Map<String, String>, authenticated: Boolean = true): JSONObject {
        val url = "$BASE$path".toHttpUrl().newBuilder()
        params.forEach { (k, v) -> url.addQueryParameter(k, v) }
        return execute(Request.Builder().url(url.build()).get(), authenticated)
    }

    /** The signed-in user's profile id ("~First_Last1"), when the sign-in response carried it. */
    var profileId: String? = null
        private set

    /** Signs in and keeps the session token. Returns the token. */
    fun login(id: String, password: String): String {
        val json = JSONObject().put("id", id).put("password", password).toString()
        val resp = execute(
            Request.Builder().url("$BASE/login").post(json.toRequestBody("application/json".toMediaType())),
            authenticated = false,
        )
        val t = resp.optString("token").ifEmpty { throw ApiException(200, "NoToken", "登录响应中没有令牌") }
        token = t
        val user = resp.optJSONObject("user")
        profileId = listOf(user?.optJSONObject("profile")?.optString("id"), user?.optString("id"))
            .firstOrNull { !it.isNullOrEmpty() && it.startsWith("~") }
        return t
    }

    fun venueConfig(venueId: String): VenueConfig {
        val groups = get("/groups", mapOf("id" to venueId)).optJSONArray("groups")
        val group = groups?.optJSONObject(0) ?: throw ApiException(404, "NotFound", "找不到会议 $venueId")
        return Parser.venueConfig(venueId, group)
    }

    /**
     * One page of a venue's submissions, ordered by id. Venues with public submissions list
     * everything; the others only expose accepted papers under the venue id.
     */
    fun submissionsPage(cfg: VenueConfig, after: String?): JSONArray {
        val params = HashMap<String, String>()
        if (cfg.publicSubmissions) params["invitation"] = cfg.submissionInvitation
        else params["content.venueid"] = cfg.venueId
        params["limit"] = PAGE_SIZE.toString()
        params["sort"] = "id"
        if (after != null) params["after"] = after
        return get("/notes", params).optJSONArray("notes") ?: JSONArray()
    }

    /** Every note in a forum: the submission, its reviews, comments and decision. */
    fun forumNotes(forumId: String): JSONArray =
        get("/notes", mapOf("forum" to forumId, "limit" to "1000")).optJSONArray("notes") ?: JSONArray()

    /** Looks up the signed-in user's own profile id: first as "my profile", then by email. */
    fun ownProfileId(email: String): String? {
        fun first(params: Map<String, String>): String? = runCatching {
            get("/profiles", params).optJSONArray("profiles")?.optJSONObject(0)?.optString("id")
        }.getOrNull()?.takeIf { it.startsWith("~") }
        return first(emptyMap()) ?: first(mapOf("email" to email))
    }

    /** The rating scale declared by the venue's review form, if this account may read it. */
    fun ratingScale(cfg: VenueConfig): Pair<Double, Double>? {
        val list = get("/invitations", mapOf("id" to "${cfg.venueId}/-/${cfg.reviewName}")).optJSONArray("invitations")
        val invitation = list?.optJSONObject(0) ?: return null
        return Parser.ratingScale(invitation, cfg.ratingField)
    }

    companion object {
        const val BASE = "https://api2.openreview.net"
        const val PAGE_SIZE = 1000
    }
}
