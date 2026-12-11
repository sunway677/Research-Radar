package com.researchradar.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.researchradar.app.Lang
import com.researchradar.app.Language
import com.researchradar.app.data.Paper
import com.researchradar.app.data.Scorer
import com.researchradar.app.data.SortBy
import com.researchradar.app.data.Status
import com.researchradar.app.sync.Notifier
import com.researchradar.app.tr
import java.util.Locale

@Composable
fun RadarTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF7FD1FF))
    else lightColorScheme(primary = Color(0xFF1B5E8C))
    MaterialTheme(colorScheme = colors, content = content)
}

/** "ICLR.cc/2027/Conference" -> "ICLR 2027", "thecvf.com/CVPR/2026/Conference" -> "CVPR 2026". */
fun venueShort(venueId: String): String {
    val parts = venueId.split('/')
    val year = parts.firstOrNull { it.matches(Regex("""\d{4}""")) }.orEmpty()
    val name = if (parts[0].contains("thecvf") && parts.size > 1) parts[1] else parts[0].substringBefore('.')
    return "$name $year".trim()
}

private fun fmt(v: Double): String =
    if (v == Math.floor(v)) v.toInt().toString() else String.format(Locale.US, "%.1f", v)

/** List separator in the interface language. */
private fun sep(): String = tr("、", ", ")

private fun browse(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadarApp(vm: RadarViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val selected by vm.selected.collectAsStateWithLifecycle()
    val paper = selected
    if (paper != null) {
        BackHandler { vm.close() }
        DetailScreen(paper, vm)
        return
    }
    val tabs = listOf(
        Triple(tr("科研雷达", "Research Radar"), tr("雷达", "Radar"), "◎"),
        Triple(tr("收藏", "Starred"), tr("收藏", "Starred"), "★"),
        Triple(tr("设置", "Settings"), tr("设置", "Settings"), "⚙"),
    )
    Scaffold(
        topBar = { TopAppBar(title = { Text(tabs[tab].first) }) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, (_, label, glyph) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Text(glyph, style = MaterialTheme.typography.titleMedium) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { padding ->
        when (tab) {
            0 -> ListScreen(vm, starredOnly = false, padding = padding)
            1 -> ListScreen(vm, starredOnly = true, padding = padding)
            else -> SettingsScreen(vm, padding)
        }
    }
}

@Composable
private fun ListScreen(vm: RadarViewModel, starredOnly: Boolean, padding: PaddingValues) {
    val query by vm.query.collectAsStateWithLifecycle()
    val papers by vm.papers.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()
    if (query.starredOnly != starredOnly) {
        vm.query.value = query.copy(starredOnly = starredOnly, relevantOnly = if (starredOnly) false else query.relevantOnly)
    }
    val venues = remember(sync.version) { vm.settings.venueIds }
    val hasInterests = remember(sync.version) { Scorer.parseInterests(vm.settings.interests).isNotEmpty() }

    Column(Modifier.padding(padding).fillMaxSize()) {
        OutlinedTextField(
            value = query.text,
            onValueChange = { vm.query.value = query.copy(text = it) },
            placeholder = { Text(tr("搜索标题、摘要、关键词、作者", "Search title, abstract, keywords, authors")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                query.venueId == null, { vm.query.value = query.copy(venueId = null) },
                { Text(tr("全部会议", "All venues")) },
            )
            venues.forEach { v ->
                FilterChip(query.venueId == v, { vm.query.value = query.copy(venueId = v) }, { Text(venueShort(v)) })
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SortBy.entries.forEach { s ->
                FilterChip(query.sortBy == s, { vm.query.value = query.copy(sortBy = s) }, { Text(s.label) })
            }
            if (!starredOnly) {
                FilterChip(
                    query.relevantOnly,
                    { vm.query.value = query.copy(relevantOnly = !query.relevantOnly) },
                    { Text(tr("只看相关", "Relevant only")) },
                )
            }
            listOf(Status.ACCEPTED, Status.UNDER_REVIEW, Status.REJECTED, Status.WITHDRAWN).forEach { st ->
                FilterChip(
                    query.status == st,
                    { vm.query.value = query.copy(status = if (query.status == st) null else st) },
                    { Text(st.label) },
                )
            }
        }
        if (sync.running) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(sync.message, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
        }
        if (papers.isEmpty()) {
            val hint = when {
                starredOnly -> tr(
                    "还没有收藏的论文。在论文详情页点“收藏”即可加入。",
                    "No starred papers yet. Tap Star on a paper's page to add it.",
                )
                !vm.settings.hasAccount -> tr(
                    "请先到“设置”登录 OpenReview 账号，然后点“立即同步”。",
                    "Sign in to OpenReview in Settings, then tap Sync now.",
                )
                !hasInterests && query.relevantOnly -> tr(
                    "请先到“设置”填写研究兴趣关键词，论文会按相关性排序。",
                    "Add your research interests in Settings; papers are ranked by how well they match.",
                )
                else -> tr(
                    "没有符合条件的论文。可以到“设置”点“立即同步”，或放宽筛选条件。",
                    "No papers match. Tap Sync now in Settings, or loosen the filters.",
                )
            }
            Text(hint, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(papers, key = { it.id }) { p -> PaperCard(p) { vm.open(p) } }
            }
        }
    }
}

@Composable
private fun RatingLine(p: Paper) {
    val text = if (p.ratings.isEmpty()) tr("暂无审稿分数", "No ratings yet") else {
        val avg = String.format(Locale.US, "%.2f", p.avgRating ?: 0.0)
        val scale = p.ratingMax?.let { " / ${fmt(it)}" }.orEmpty()
        val each = p.ratings.joinToString(sep()) { fmt(it) }
        tr("均分 $avg$scale（$each）", "Avg $avg$scale ($each)")
    }
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun PaperCard(p: Paper, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                (if (p.starred) "★ " else "") + p.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${p.venueLabel} · ${p.status.label}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RatingLine(p)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("相关度", "Relevance") + " ${p.relevance.toInt()}", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(8.dp))
                LinearProgressIndicator(
                    progress = { (p.relevance / 100.0).toFloat() },
                    modifier = Modifier.weight(1f).height(6.dp),
                )
            }
            if (p.matched.isNotEmpty()) {
                Text(
                    tr("命中：", "Matched: ") + p.matched.joinToString(sep()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailScreen(p: Paper, vm: RadarViewModel) {
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(venueShort(p.venueId)) },
                navigationIcon = { TextButton(onClick = { vm.close() }) { Text(tr("← 返回", "← Back")) } },
                actions = {
                    TextButton(onClick = { vm.toggleStar(p) }) {
                        Text(if (p.starred) tr("★ 已收藏", "★ Starred") else tr("☆ 收藏", "☆ Star"))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(p.title, style = MaterialTheme.typography.headlineSmall)
            Text(
                "${p.venueLabel} · ${p.status.label} · " + tr("编号", "No.") + " ${p.number}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RatingLine(p)
            Text(
                tr("相关度", "Relevance") + " ${p.relevance.toInt()}" +
                    if (p.matched.isEmpty()) "" else tr("，命中：", ", matched: ") + p.matched.joinToString(sep())
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { browse(context, p.forumUrl) }) { Text(tr("打开 OpenReview", "Open on OpenReview")) }
                OutlinedButton(onClick = { browse(context, p.pdfUrl) }) { Text("PDF") }
            }
            if (p.authors.isNotEmpty()) Text(p.authors.joinToString(", "), style = MaterialTheme.typography.bodyMedium)
            if (p.keywords.isNotEmpty()) {
                Text(tr("关键词：", "Keywords: ") + p.keywords.joinToString("; "), style = MaterialTheme.typography.bodyMedium)
            }
            HorizontalDivider()
            Text(
                p.abstract.ifEmpty {
                    tr(
                        "未保存摘要（与当前关键词不相关的论文只存标题和关键词），可点上方按钮在 OpenReview 查看。",
                        "Abstract not stored (papers that do not match your interests keep only title and keywords). Use the button above to read it on OpenReview.",
                    )
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        content()
        HorizontalDivider(Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall)

@Composable
private fun SettingsScreen(vm: RadarViewModel, padding: PaddingValues) {
    val context = LocalContext.current
    val account by vm.account.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()
    val counts by vm.counts.collectAsStateWithLifecycle()
    val s = vm.settings

    Column(
        Modifier.padding(padding).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Section(tr("语言", "Language")) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    Language.SYSTEM to tr("跟随系统", "System"),
                    Language.ZH to "中文",
                    Language.EN to "English",
                ).forEach { (language, label) ->
                    FilterChip(Lang.choice == language, { vm.setLanguage(language) }, { Text(label) })
                }
            }
        }

        Section(tr("OpenReview 账号", "OpenReview account")) {
            if (account.loggedIn) {
                Text(tr("已登录：", "Signed in: ") + account.email)
                OutlinedButton(onClick = { vm.logout() }) { Text(tr("退出登录", "Sign out")) }
            } else {
                var email by rememberSaveable { mutableStateOf(account.email) }
                var password by remember { mutableStateOf("") }
                Note(
                    tr(
                        "OpenReview 不再允许匿名读取论文数据，需要用你自己的账号登录。密码加密保存在本机，只发送给 openreview.net。",
                        "OpenReview no longer serves paper data anonymously, so you sign in with your own account. The password is stored encrypted on this device and sent only to openreview.net.",
                    )
                )
                OutlinedTextField(
                    email, { email = it }, label = { Text(tr("邮箱", "Email")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    password, { password = it }, label = { Text(tr("密码", "Password")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { vm.login(email, password) },
                    enabled = !account.busy && email.isNotBlank() && password.isNotEmpty(),
                ) { Text(if (account.busy) tr("登录中…", "Signing in…") else tr("登录", "Sign in")) }
                if (account.error.isNotEmpty()) Text(account.error, color = MaterialTheme.colorScheme.error)
            }
        }

        Section(tr("我的主页", "My profiles")) {
            var scholar by rememberSaveable { mutableStateOf(s.scholar) }
            var savedScholar by remember { mutableStateOf(s.scholar) }
            Note(tr("主页会在浏览器中打开。", "Profiles open in your browser."))
            Button(onClick = { vm.openReviewProfile { browse(context, it) } }, enabled = account.loggedIn) {
                Text(tr("我的 OpenReview 主页", "My OpenReview profile"))
            }
            if (!account.loggedIn) Note(tr("登录后可用。", "Available after you sign in."))
            OutlinedTextField(
                scholar, { scholar = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(tr("Google Scholar 主页网址或用户 ID", "Google Scholar profile URL or user ID")) },
                placeholder = { Text("https://scholar.google.com/citations?user=…") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { vm.saveScholar(scholar); savedScholar = scholar.trim() },
                    enabled = scholar.trim() != savedScholar,
                ) { Text(tr("保存", "Save")) }
                Button(
                    onClick = { vm.saveScholar(scholar); savedScholar = scholar.trim(); s.scholarUrl?.let { browse(context, it) } },
                    enabled = scholar.isNotBlank(),
                ) { Text(tr("我的 Google Scholar 主页", "My Google Scholar profile")) }
            }
        }

        Section(tr("研究兴趣", "Research interests")) {
            var interests by rememberSaveable { mutableStateOf(s.interests) }
            Note(
                tr(
                    "每行一个关键词或短语（建议用英文，与论文一致）。末尾加 *2 可提高权重，例如：diffusion model*2。修改后会立即按标题和关键词重新排序，再同步一次才会把所有论文的摘要也计入。",
                    "One keyword or phrase per line, in the language of the papers. Add *2 to raise a weight, for example: diffusion model*2. Saving re-ranks at once by title and keywords; abstracts of all papers count again after the next sync.",
                )
            )
            OutlinedTextField(
                interests, { interests = it }, minLines = 5, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("diffusion model*2\nvideo generation\nflow matching") },
            )
            Button(onClick = { vm.saveInterests(interests) }) { Text(tr("保存并重新排序", "Save and re-rank")) }
        }

        Section(tr("追踪的会议", "Tracked venues")) {
            var venues by rememberSaveable { mutableStateOf(s.venues) }
            Note(
                tr(
                    "每行一个 OpenReview 会议编号。投稿不公开的会议只能看到录用论文。",
                    "One OpenReview venue id per line. Venues with private submissions show accepted papers only.",
                )
            )
            OutlinedTextField(venues, { venues = it }, minLines = 5, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { vm.saveVenues(venues) }) { Text(tr("保存会议列表", "Save venues")) }
        }

        Section(tr("推送条件", "Notification rules")) {
            var minRel by remember { mutableFloatStateOf(s.minRelevance) }
            var minRating by remember { mutableFloatStateOf(s.minRatingPct) }
            Text(
                tr(
                    "相关度不低于 ${minRel.toInt()}，且均分达到该会议满分的 ${minRating.toInt()}% 或已录用时推送。相关度达到 85 的论文一出现就推送。",
                    "Notify when relevance is at least ${minRel.toInt()} and the average rating reaches ${minRating.toInt()}% of the venue's scale, or the paper is accepted. Papers with relevance 85 or more are pushed as soon as they appear.",
                )
            )
            Note(tr("最低相关度：", "Minimum relevance: ") + minRel.toInt())
            Slider(minRel, { minRel = it }, valueRange = 10f..100f, onValueChangeFinished = { s.minRelevance = minRel })
            Note(
                tr("最低均分（占满分的百分比，各会议量表不同）：", "Minimum average rating (share of each venue's scale): ") +
                    "${minRating.toInt()}%"
            )
            Slider(
                minRating, { minRating = Math.round(it / 5) * 5f }, valueRange = 0f..100f,
                onValueChangeFinished = { s.minRatingPct = minRating },
            )
            if (Build.VERSION.SDK_INT >= 33) {
                var granted by remember { mutableStateOf(Notifier.canNotify(context)) }
                val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
                if (granted) Note(tr("通知权限已开启", "Notifications are allowed"))
                else OutlinedButton(onClick = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                    Text(tr("开启通知权限", "Allow notifications"))
                }
            }
        }

        Section(tr("各会议评分范围", "Rating range per venue")) {
            val message by vm.scaleMessage.collectAsStateWithLifecycle()
            val venueIds = remember(sync.version) { s.venueIds }
            val fields = remember(venueIds) {
                mutableStateOf(
                    venueIds.associateWith { v ->
                        s.scaleFor(v)?.let { fmt(it.first) to fmt(it.second) } ?: ("" to "")
                    }
                )
            }
            Note(
                tr(
                    "各会议的打分量表不同。填上最低分和最高分后，均分会按这个范围换算成百分比来比较和推送；留空则按已抓到的分数自动推断，可能不准。",
                    "Venues rate on different scales. Enter the lowest and highest score and averages are compared as a share of that range; left blank, the range is inferred from the ratings seen, which can be off.",
                )
            )
            venueIds.forEach { v ->
                val (lo, hi) = fields.value[v] ?: ("" to "")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(venueShort(v), Modifier.weight(1f))
                    OutlinedTextField(
                        lo, { fields.value = fields.value + (v to (it to hi)) }, singleLine = true,
                        label = { Text(tr("最低", "Min")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.width(96.dp),
                    )
                    OutlinedTextField(
                        hi, { fields.value = fields.value + (v to (lo to it)) }, singleLine = true,
                        label = { Text(tr("最高", "Max")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.width(96.dp),
                    )
                }
            }
            Button(onClick = { vm.saveScales(fields.value) }) { Text(tr("保存评分范围", "Save rating ranges")) }
            if (message.isNotEmpty()) Note(message)
        }

        Section(tr("存储空间", "Storage")) {
            val bytes by vm.storageBytes.collectAsStateWithLifecycle()
            val message by vm.storageMessage.collectAsStateWithLifecycle()
            var relevantOnly by remember { mutableStateOf(s.relevantOnly) }
            var confirming by remember { mutableStateOf(false) }
            Text(tr("当前占用：", "In use: ") + String.format(Locale.US, "%.1f MB", bytes / 1048576.0))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("只保存相关和收藏的论文", "Store relevant and starred papers only"), Modifier.weight(1f))
                Switch(relevantOnly, { relevantOnly = it; vm.setRelevantOnly(it) })
            }
            Note(
                tr(
                    "开启后，同步时不再保存与关键词无关的论文，占用空间很小。代价是：修改关键词后要再同步一次才能看到新匹配的论文，“只看相关”关闭时也看不到其他论文。",
                    "When on, syncs no longer store papers that match none of your interests, so very little space is used. In exchange, new matches after you change your interests only appear after the next sync, and turning off Relevant only shows nothing more.",
                )
            )
            OutlinedButton(onClick = { confirming = true }, enabled = !sync.running) { Text(tr("清除缓存", "Clear cache")) }
            if (message.isNotEmpty()) Note(message)
            if (confirming) {
                AlertDialog(
                    onDismissRequest = { confirming = false },
                    title = { Text(tr("清除缓存？", "Clear cache?")) },
                    text = {
                        Text(
                            tr(
                                "将删除与关键词无关的论文、已不再追踪的会议的论文，以及临时文件。相关论文、收藏、审稿分数和所有设置都会保留。" +
                                    (if (relevantOnly) "" else "未开启“只保存相关和收藏的论文”时，下次同步会重新下载这些论文。"),
                                "This deletes papers that match none of your interests, papers of venues you no longer track, and temporary files. Relevant papers, starred papers, ratings and all settings are kept." +
                                    (if (relevantOnly) "" else " Unless you store relevant and starred papers only, the next sync downloads them again."),
                            )
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { confirming = false; vm.clearCache() }) { Text(tr("清除", "Clear")) }
                    },
                    dismissButton = { TextButton(onClick = { confirming = false }) { Text(tr("取消", "Cancel")) } },
                )
            }
        }

        Section(tr("同步", "Sync")) {
            var autoSync by remember { mutableStateOf(s.autoSync) }
            var wifiOnly by remember { mutableStateOf(s.wifiOnly) }
            Note(
                tr(
                    "点“立即同步”获取最新论文和分数，高价值论文的通知也在同步时发出。首次同步 ICLR 全部投稿需要几分钟。",
                    "Tap Sync now to fetch the latest papers and ratings; notifications about high-value papers are sent during a sync. The first sync of all ICLR submissions takes a few minutes.",
                )
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("每 12 小时自动同步", "Auto-sync every 12 hours"), Modifier.weight(1f))
                Switch(autoSync, { autoSync = it; vm.setAutoSync(it) })
            }
            if (autoSync) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("仅在 Wi-Fi 下自动同步", "Auto-sync on Wi-Fi only"), Modifier.weight(1f))
                    Switch(wifiOnly, { wifiOnly = it; vm.setWifiOnly(it) })
                }
            }
            Button(onClick = { vm.sync() }, enabled = !sync.running && account.loggedIn) {
                Text(if (sync.running) tr("同步中…", "Syncing…") else tr("立即同步", "Sync now"))
            }
            if (sync.running) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (sync.message.isNotEmpty()) Note(sync.message)
            if (counts.isNotEmpty()) {
                Note(
                    counts.entries.joinToString("\n") { (v, c) ->
                        tr(
                            "${venueShort(v)}：共 ${c.first} 篇，相关 ${c.second} 篇",
                            "${venueShort(v)}: ${c.first} papers, ${c.second} relevant",
                        )
                    }
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
