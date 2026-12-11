package com.researchradar.app.sync

import android.content.Context
import com.researchradar.app.data.ApiException
import com.researchradar.app.data.OpenReviewClient
import com.researchradar.app.data.PaperDb
import com.researchradar.app.data.Parser
import com.researchradar.app.data.Scorer
import com.researchradar.app.data.Settings
import com.researchradar.app.data.VenueConfig
import com.researchradar.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SyncState(val running: Boolean = false, val message: String = "", val version: Int = 0)

class NotLoggedInException :
    Exception(tr("请先在“设置”里登录 OpenReview 账号", "Sign in to OpenReview in Settings first"))

class Repository(private val context: Context) {
    val db = PaperDb(context)
    val settings = Settings(context)
    private val client = OpenReviewClient(settings.token)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(SyncState(message = settings.lastLog))
    val state: StateFlow<SyncState> = _state

    private fun progress(msg: String) {
        _state.value = _state.value.copy(message = msg)
    }

    /** Verifies the credentials with OpenReview and stores them encrypted on success. */
    suspend fun login(email: String, password: String) = withContext(Dispatchers.IO) {
        val token = client.login(email.trim(), password)
        settings.email = email.trim()
        settings.password = password
        settings.token = token
        settings.profileId = client.profileId.orEmpty()
    }

    /**
     * The address of the signed-in user's OpenReview profile. The profile id comes from sign-in;
     * for sessions older than that it is looked up once, and failing that the generic profile
     * page is used, which shows the user's own profile once they sign in on the website.
     */
    suspend fun profileUrl(): String = withContext(Dispatchers.IO) {
        if (settings.profileId.isEmpty() && settings.hasAccount) {
            runCatching { authed { client.ownProfileId(settings.email) } }.getOrNull()?.let { settings.profileId = it }
        }
        val id = settings.profileId
        if (id.isEmpty()) "https://openreview.net/profile"
        else "https://openreview.net/profile?id=" + java.net.URLEncoder.encode(id, "UTF-8")
    }

    fun logout() {
        settings.clearAccount()
        client.token = null
    }

    private fun relogin() {
        val pw = settings.password ?: throw NotLoggedInException()
        settings.token = client.login(settings.email, pw)
    }

    /** Runs an API call, signing in again once if the session has expired. */
    private fun <T> authed(call: () -> T): T {
        if (client.token == null) relogin()
        return try {
            call()
        } catch (e: ApiException) {
            if (!e.isAuth) throw e
            relogin()
            call()
        }
    }

    suspend fun rescore() = withContext(Dispatchers.IO) {
        db.rescoreAll(Scorer.matchers(Scorer.parseInterests(settings.interests)))
        _state.value = _state.value.copy(version = _state.value.version + 1)
    }

    /** Bytes used by the paper database and the app's cache folder. */
    fun storageBytes(): Long {
        val dbFiles = listOf("radar.db", "radar.db-wal", "radar.db-journal").sumOf { context.getDatabasePath(it).length() }
        val cache = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return dbFiles + cache
    }

    /**
     * Frees space: deletes papers that match no interest (starred ones stay), papers of venues no
     * longer tracked, and the cache folder. Returns the number of papers deleted, or null when a
     * sync is running and nothing was touched.
     */
    suspend fun clearCache(): Int? = withContext(Dispatchers.IO) {
        if (!mutex.tryLock()) return@withContext null
        try {
            val deleted = db.prune(settings.venueIds)
            db.compact()
            context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            _state.value = _state.value.copy(version = _state.value.version + 1)
            deleted
        } finally {
            mutex.unlock()
        }
    }

    /** Applies the rating ranges the user entered to the stored papers right away. */
    suspend fun applyManualScales() = withContext(Dispatchers.IO) {
        settings.venueIds.forEach { v -> settings.scaleFor(v)?.let { db.applyScale(v, it.first, it.second) } }
        _state.value = _state.value.copy(version = _state.value.version + 1)
    }

    /** Full sync: list every venue, fetch reviews for the most relevant papers, then notify. */
    suspend fun sync(): Boolean = withContext(Dispatchers.IO) {
        if (!mutex.tryLock()) return@withContext false
        val log = StringBuilder()
        var ok = true
        try {
            _state.value = _state.value.copy(running = true, message = tr("开始同步…", "Starting sync…"))
            if (!settings.hasAccount) throw NotLoggedInException()
            if (!settings.compacted) {
                progress(tr("整理数据库…", "Compacting database…"))
                db.compact()
                settings.compacted = true
            }
            val matchers = Scorer.matchers(Scorer.parseInterests(settings.interests))
            val configs = HashMap<String, VenueConfig>()

            for (venueId in settings.venueIds) {
                try {
                    val cfg = authed { client.venueConfig(venueId) }
                    configs[venueId] = cfg
                    var after: String? = null
                    var total = 0
                    var added = 0
                    while (true) {
                        progress(tr("${cfg.name}：已获取 $total 篇…", "${cfg.name}: $total papers fetched…"))
                        val page = authed { client.submissionsPage(cfg, after) }
                        if (page.length() == 0) break
                        val papers = (0 until page.length()).mapNotNull { Parser.submission(page.getJSONObject(it), cfg) }
                        added += db.upsert(papers, matchers, System.currentTimeMillis(), settings.relevantOnly)
                        total += page.length()
                        after = page.getJSONObject(page.length() - 1).optString("id")
                        if (page.length() < OpenReviewClient.PAGE_SIZE || after.isNullOrEmpty()) break
                        delay(300)
                    }
                    val scope = if (cfg.publicSubmissions) tr("全部投稿", "all submissions") else tr("仅录用论文", "accepted only")
                    log.appendLine(tr("${cfg.name}：$total 篇（$scope），新增 $added", "${cfg.name}: $total papers ($scope), $added new"))
                } catch (e: ApiException) {
                    if (e.isChallenge || e.isAuth) throw e
                    ok = false
                    log.appendLine(tr("$venueId：失败 ${e.status} ${e.message}", "$venueId: failed ${e.status} ${e.message}"))
                }
            }

            val candidates = db.reviewCandidates(System.currentTimeMillis(), REVIEW_BATCH)
            var fetched = 0
            for (p in candidates) {
                val cfg = configs[p.venueId] ?: continue
                progress(tr("获取审稿分数", "Fetching reviews") + " ${fetched + 1}/${candidates.size}…")
                try {
                    val notes = authed { client.forumNotes(p.id) }
                    db.updateReviews(p.id, Parser.reviews(notes, cfg), System.currentTimeMillis())
                    fetched++
                } catch (e: ApiException) {
                    if (e.isChallenge || e.isAuth) throw e
                }
                delay(350)
            }
            log.appendLine(tr("已更新 $fetched 篇相关论文的审稿分数", "Reviews updated for $fetched relevant papers"))

            // Put every venue's ratings on a common 0..100 scale: the declared scale when this
            // account can read it and it covers what was seen, otherwise the observed range.
            for ((venueId, cfg) in configs) {
                val observed = db.observedScale(venueId)
                val declared = runCatching { authed { client.ratingScale(cfg) } }.getOrNull()
                val manual = settings.scaleFor(venueId)
                val scale = when {
                    manual != null -> manual
                    declared == null -> observed
                    observed == null -> declared
                    observed.first < declared.first || observed.second > declared.second -> observed
                    else -> declared
                } ?: continue
                db.applyScale(venueId, scale.first, scale.second)
                val source = when {
                    scale === manual -> tr("手动设置", "set manually")
                    scale === declared -> tr("官方量表", "official scale")
                    else -> tr("按已见分数推断", "inferred from ratings seen")
                }
                val range = "${scale.first.toInt()}–${scale.second.toInt()}"
                log.appendLine(tr("${cfg.name} 评分范围 $range（$source）", "${cfg.name} rating range $range ($source)"))
            }

            // Papers are only marked as notified once a notification can really be shown.
            if (Notifier.canNotify(context)) {
                val notifiable = db.takeNotifiable(
                    settings.minRelevance.toDouble(), settings.minRatingPct.toDouble(), Settings.HIGH_RELEVANCE
                )
                if (notifiable.isNotEmpty()) {
                    Notifier.notifyPapers(context, notifiable)
                    log.appendLine(tr("推送高价值论文 ${notifiable.size} 篇", "Notified about ${notifiable.size} high-value papers"))
                }
            } else {
                log.appendLine(
                    tr(
                        "通知权限未开启，高价值论文暂未推送；开启后下次同步会补发",
                        "Notifications are not allowed, so nothing was pushed; pending papers go out on the next sync once allowed",
                    )
                )
            }
            settings.lastSync = System.currentTimeMillis()
        } catch (e: Exception) {
            ok = false
            log.appendLine(
                when {
                    e is NotLoggedInException -> e.message
                    e is ApiException && e.isChallenge ->
                        tr(
                            "OpenReview 要求人机验证，拒绝了本次请求。请稍后再试，或先在浏览器登录 openreview.net 后重试。",
                            "OpenReview asked for a human check and refused this request. Try again later, or sign in at openreview.net in a browser first.",
                        )
                    e is ApiException -> tr("OpenReview 返回错误", "OpenReview returned error") + " ${e.status}: ${e.message}"
                    else -> tr("同步出错：", "Sync failed: ") + "${e.javaClass.simpleName} ${e.message.orEmpty()}"
                }
            )
        } finally {
            val stamp = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())
            val text = "[$stamp] " + (if (ok) tr("同步完成", "Sync finished") else tr("同步未完成", "Sync incomplete")) + "\n" + log.toString().trim()
            settings.lastLog = text
            _state.value = SyncState(running = false, message = text, version = _state.value.version + 1)
            mutex.unlock()
        }
        ok
    }

    companion object {
        /** Reviews are fetched one forum at a time; this caps the requests of a single sync. */
        const val REVIEW_BATCH = 400
    }
}
