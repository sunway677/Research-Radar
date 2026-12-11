package com.researchradar.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.researchradar.app.Lang
import com.researchradar.app.Language
import com.researchradar.app.RadarApp
import com.researchradar.app.tr
import com.researchradar.app.sync.Notifier
import com.researchradar.app.data.ApiException
import com.researchradar.app.data.Paper
import com.researchradar.app.data.PaperQuery
import com.researchradar.app.sync.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AccountUi(val email: String = "", val loggedIn: Boolean = false, val busy: Boolean = false, val error: String = "")

@OptIn(ExperimentalCoroutinesApi::class)
class RadarViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as RadarApp).repository
    val settings = repo.settings
    val syncState = repo.state

    val query = MutableStateFlow(PaperQuery())
    private val localVersion = MutableStateFlow(0)

    /** The list re-queries when the filters change, a sync finishes, or a star is toggled. */
    val papers: StateFlow<List<Paper>> =
        combine(query, repo.state.map { it.version }.distinctUntilChanged(), localVersion) { q, _, _ -> q }
            .mapLatest { repo.db.query(it) }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selected = MutableStateFlow<Paper?>(null)
    val account = MutableStateFlow(AccountUi(settings.email, settings.hasAccount))
    val counts = MutableStateFlow<Map<String, Pair<Int, Int>>>(emptyMap())

    init {
        refreshCounts()
        viewModelScope.launch { repo.state.map { it.version }.distinctUntilChanged().collect { refreshCounts() } }
    }

    private fun refreshCounts() = viewModelScope.launch(Dispatchers.IO) {
        counts.value = repo.db.counts()
        storageBytes.value = repo.storageBytes()
    }

    fun open(paper: Paper) { selected.value = paper }
    fun close() { selected.value = null }

    fun openById(id: String) = viewModelScope.launch {
        withContext(Dispatchers.IO) { repo.db.get(id) }?.let { selected.value = it }
    }

    fun toggleStar(paper: Paper) = viewModelScope.launch {
        withContext(Dispatchers.IO) { repo.db.setStarred(paper.id, !paper.starred) }
        if (selected.value?.id == paper.id) selected.value = paper.copy(starred = !paper.starred)
        localVersion.value++
    }

    fun sync() = viewModelScope.launch { repo.sync() }

    fun login(email: String, password: String) = viewModelScope.launch {
        account.value = account.value.copy(busy = true, error = "")
        try {
            repo.login(email, password)
            account.value = AccountUi(settings.email, loggedIn = true)
        } catch (e: Exception) {
            val msg = when {
                e is ApiException && e.isChallenge ->
                    tr("OpenReview 要求人机验证，暂时无法登录，请稍后再试", "OpenReview asked for a human check; sign-in is unavailable for now, try again later")
                e is ApiException -> tr("登录失败", "Sign-in failed") + " (${e.status}): ${e.message}"
                else -> tr("登录失败：", "Sign-in failed: ") + (e.message ?: e.javaClass.simpleName)
            }
            account.value = account.value.copy(busy = false, error = msg)
        }
    }

    fun logout() {
        repo.logout()
        account.value = AccountUi(settings.email, loggedIn = false)
    }

    fun saveInterests(text: String) = viewModelScope.launch {
        settings.interests = text
        repo.rescore()
    }

    fun saveVenues(text: String) { settings.venues = text }

    val scaleMessage = MutableStateFlow("")

    val storageBytes = MutableStateFlow(0L)
    val storageMessage = MutableStateFlow("")

    fun refreshStorage() = viewModelScope.launch(Dispatchers.IO) { storageBytes.value = repo.storageBytes() }

    fun clearCache() = viewModelScope.launch {
        val before = withContext(Dispatchers.IO) { repo.storageBytes() }
        val deleted = repo.clearCache()
        val after = withContext(Dispatchers.IO) { repo.storageBytes() }
        storageBytes.value = after
        storageMessage.value = if (deleted == null) {
            tr("正在同步，暂时无法清理，请等同步结束后再试。", "A sync is running; try again when it finishes.")
        } else {
            val freed = String.format(java.util.Locale.US, "%.1f", (before - after).coerceAtLeast(0) / 1048576.0)
            tr("已删除 $deleted 篇论文，释放 $freed MB。", "Deleted $deleted papers and freed $freed MB.")
        }
    }

    fun setRelevantOnly(value: Boolean) { settings.relevantOnly = value }

    /**
     * Saves the rating range typed for each venue (venue id -> lowest, highest). Two blank fields
     * clear the venue back to automatic inference; anything else must be two numbers, lowest first.
     */
    fun saveScales(input: Map<String, Pair<String, String>>) = viewModelScope.launch {
        val invalid = ArrayList<String>()
        for ((venueId, range) in input) {
            val lo = range.first.trim()
            val hi = range.second.trim()
            if (lo.isEmpty() && hi.isEmpty()) { settings.setScale(venueId, null); continue }
            val min = lo.toDoubleOrNull()
            val max = hi.toDoubleOrNull()
            if (min == null || max == null || max <= min) invalid.add(venueShort(venueId))
            else settings.setScale(venueId, min to max)
        }
        repo.applyManualScales()
        scaleMessage.value =
            if (invalid.isEmpty()) tr("已保存。留空的会议在下次同步时自动推断。", "Saved. Venues left blank are inferred on the next sync.")
            else tr(
                "已保存其余会议；${invalid.joinToString("、")} 的范围无效（需填两个数字，且最高分大于最低分）。",
                "Saved the others; the range for ${invalid.joinToString(", ")} is invalid (two numbers, highest above lowest).",
            )
    }

    fun setLanguage(language: Language) {
        settings.language = language.code
        Lang.choice = language
        // The notification channel's name is shown by the system, so rename it too.
        Notifier.createChannel(getApplication())
    }

    fun saveScholar(text: String) { settings.scholar = text.trim() }

    /** Resolves the user's OpenReview profile address, then hands it to [open]. */
    fun openReviewProfile(open: (String) -> Unit) = viewModelScope.launch { open(repo.profileUrl()) }

    fun setAutoSync(value: Boolean) {
        settings.autoSync = value
        SyncWorker.schedule(getApplication(), value, settings.wifiOnly)
    }

    fun setWifiOnly(value: Boolean) {
        settings.wifiOnly = value
        SyncWorker.schedule(getApplication(), settings.autoSync, value)
    }
}
