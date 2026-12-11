package com.researchradar.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.researchradar.app.tr

enum class SortBy(private val zh: String, private val en: String, val sql: String) {
    RELEVANCE("按相关性", "Relevance", "relevance DESC, rating_pct DESC"),
    RATING("按审稿分数", "Rating", "rating_pct IS NULL, rating_pct DESC, relevance DESC"),
    NEWEST("按最新发现", "Newest", "first_seen DESC, relevance DESC");

    val label: String get() = tr(zh, en)
}

data class PaperQuery(
    val venueId: String? = null,
    /** Null hides withdrawn papers; choosing a status shows exactly that status. */
    val status: Status? = null,
    val relevantOnly: Boolean = true,
    val starredOnly: Boolean = false,
    val text: String = "",
    val sortBy: SortBy = SortBy.RELEVANCE,
    val limit: Int = 300,
)

class PaperDb(context: Context) : SQLiteOpenHelper(context, "radar.db", null, 3) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE papers(
                id TEXT PRIMARY KEY, venue_id TEXT NOT NULL, number INTEGER, title TEXT NOT NULL,
                abstract TEXT, keywords TEXT, authors TEXT, venue_label TEXT, status TEXT,
                ratings TEXT DEFAULT '', avg_rating REAL, reviews_at INTEGER DEFAULT 0, mdate INTEGER,
                relevance REAL DEFAULT 0, matched TEXT DEFAULT '', starred INTEGER DEFAULT 0,
                notified INTEGER DEFAULT 0, first_seen INTEGER, rating_pct REAL, rating_max REAL)"""
        )
        db.execSQL("CREATE INDEX idx_papers_venue ON papers(venue_id)")
        db.execSQL("CREATE INDEX idx_papers_relevance ON papers(relevance)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 could mark papers as notified while notifications were not permitted.
        if (oldVersion < 2) db.execSQL("UPDATE papers SET notified=0")
        if (oldVersion < 3) {
            // Ratings are compared across venues as a percentage of each venue's scale.
            db.execSQL("ALTER TABLE papers ADD COLUMN rating_pct REAL")
            db.execSQL("ALTER TABLE papers ADD COLUMN rating_max REAL")
            // Abstracts are only kept for papers that match the interests or are starred.
            db.execSQL("UPDATE papers SET abstract='' WHERE relevance=0 AND starred=0")
        }
    }

    private fun join(list: List<String>) = list.joinToString(SEP)
    private fun split(s: String?) = if (s.isNullOrEmpty()) emptyList() else s.split(SEP)

    /**
     * Inserts or refreshes listed papers, scoring them against the full abstract, and returns how
     * many were new. The abstract itself is stored only for relevant or starred papers. With
     * [relevantOnly], papers that match no interest are not stored at all unless starred.
     */
    fun upsert(papers: List<ListedPaper>, matchers: List<Scorer.Matcher>, now: Long, relevantOnly: Boolean = false): Int {
        val db = writableDatabase
        var added = 0
        db.beginTransaction()
        try {
            val setAbstract = db.compileStatement(
                "UPDATE papers SET abstract = CASE WHEN relevance>0 OR starred=1 THEN ? ELSE '' END WHERE id=?"
            )
            val dropUnstarred = db.compileStatement("DELETE FROM papers WHERE id=? AND starred=0")
            for (p in papers) {
                val score = Scorer.score(p.title, p.abstract, p.keywords, matchers)
                val skip = relevantOnly && score.relevance == 0.0
                if (skip) {
                    dropUnstarred.bindString(1, p.id)
                    dropUnstarred.executeUpdateDelete()
                }
                val v = ContentValues().apply {
                    put("venue_id", p.venueId); put("number", p.number); put("title", p.title)
                    put("keywords", join(p.keywords)); put("authors", join(p.authors))
                    put("venue_label", p.venueLabel); put("status", p.status.name); put("mdate", p.mdate)
                    put("relevance", score.relevance); put("matched", join(score.matched))
                }
                if (db.update("papers", v, "id=?", arrayOf(p.id)) == 0) {
                    if (skip) continue
                    v.put("id", p.id); v.put("first_seen", now)
                    db.insert("papers", null, v)
                    added++
                }
                setAbstract.bindString(1, p.abstract); setAbstract.bindString(2, p.id)
                setAbstract.executeUpdateDelete()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return added
    }

    /**
     * Recomputes relevance after the interests change. Papers whose abstract was not kept are
     * scored on title and keywords until the next sync sees their abstract again.
     */
    fun rescoreAll(matchers: List<Scorer.Matcher>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.rawQuery("SELECT id, title, abstract, keywords FROM papers", null).use { c ->
                val stmt = db.compileStatement("UPDATE papers SET relevance=?, matched=? WHERE id=?")
                while (c.moveToNext()) {
                    val s = Scorer.score(c.getString(1), c.getString(2).orEmpty(), split(c.getString(3)), matchers)
                    stmt.bindDouble(1, s.relevance); stmt.bindString(2, join(s.matched)); stmt.bindString(3, c.getString(0))
                    stmt.executeUpdateDelete()
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun query(q: PaperQuery): List<Paper> {
        val where = ArrayList<String>()
        val args = ArrayList<String>()
        q.venueId?.let { where.add("venue_id=?"); args.add(it) }
        if (q.status != null) { where.add("status=?"); args.add(q.status.name) }
        else if (!q.starredOnly) where.add("status!='WITHDRAWN'")
        if (q.relevantOnly) where.add("relevance>0")
        if (q.starredOnly) where.add("starred=1")
        if (q.text.isNotBlank()) {
            where.add("(title LIKE ? OR abstract LIKE ? OR keywords LIKE ? OR authors LIKE ?)")
            repeat(4) { args.add("%${q.text.trim()}%") }
        }
        val sql = "SELECT $COLUMNS FROM papers" +
            (if (where.isEmpty()) "" else " WHERE " + where.joinToString(" AND ")) +
            " ORDER BY ${q.sortBy.sql} LIMIT ${q.limit}"
        return readableDatabase.rawQuery(sql, args.toTypedArray()).use { it.toPapers() }
    }

    fun get(id: String): Paper? =
        readableDatabase.rawQuery("SELECT $COLUMNS FROM papers WHERE id=?", arrayOf(id)).use { it.toPapers().firstOrNull() }

    /**
     * Relevant or starred papers whose reviews need fetching: never fetched, still under review,
     * or decided without visible ratings and not checked for a week. Most relevant first.
     */
    fun reviewCandidates(now: Long, limit: Int): List<Paper> =
        readableDatabase.rawQuery(
            """SELECT $COLUMNS FROM papers
               WHERE status!='WITHDRAWN' AND (starred=1 OR relevance>0)
                 AND (reviews_at=0 OR status='UNDER_REVIEW' OR (ratings='' AND reviews_at<?))
               ORDER BY starred DESC, relevance DESC LIMIT $limit""",
            arrayOf((now - WEEK_MS).toString()),
        ).use { it.toPapers() }

    fun updateReviews(id: String, summary: ReviewSummary, now: Long) {
        val v = ContentValues().apply {
            put("ratings", summary.ratings.joinToString(","))
            if (summary.ratings.isEmpty()) putNull("avg_rating") else put("avg_rating", summary.ratings.average())
            put("reviews_at", now)
        }
        writableDatabase.update("papers", v, "id=?", arrayOf(id))
        // A decision note only refines papers the listing still shows as under review.
        summary.decision?.let {
            writableDatabase.execSQL(
                "UPDATE papers SET status=? WHERE id=? AND status='UNDER_REVIEW'", arrayOf(it.name, id)
            )
        }
    }

    /** Lowest and highest individual rating stored for a venue, or null if there are none. */
    fun observedScale(venueId: String): Pair<Double, Double>? {
        var min = Double.MAX_VALUE
        var max = -Double.MAX_VALUE
        readableDatabase.rawQuery("SELECT ratings FROM papers WHERE venue_id=? AND ratings!=''", arrayOf(venueId)).use { c ->
            while (c.moveToNext()) {
                c.getString(0).split(',').mapNotNull { it.toDoubleOrNull() }.forEach {
                    if (it < min) min = it
                    if (it > max) max = it
                }
            }
        }
        return if (max > min) min to max else null
    }

    /** Converts a venue's average ratings to a 0..100 share of its rating scale. */
    fun applyScale(venueId: String, min: Double, max: Double) {
        if (max <= min) return
        writableDatabase.execSQL(
            """UPDATE papers SET rating_max=?,
                 rating_pct = CASE WHEN avg_rating IS NULL THEN NULL
                              ELSE MAX(0, MIN(100, (avg_rating - ?) * 100.0 / ?)) END
               WHERE venue_id=?""",
            arrayOf<Any>(max, min, max - min, venueId),
        )
    }

    /** Not-yet-notified papers that are relevant and either well rated, accepted, or very relevant. */
    fun takeNotifiable(minRelevance: Double, minRatingPct: Double, highRelevance: Double): List<Paper> {
        val list = readableDatabase.rawQuery(
            """SELECT $COLUMNS FROM papers WHERE notified=0 AND status NOT IN ('WITHDRAWN','REJECTED')
               AND (relevance>=? OR (relevance>=? AND (rating_pct>=? OR status='ACCEPTED')))
               ORDER BY relevance DESC, rating_pct DESC""",
            arrayOf(highRelevance.toString(), minRelevance.toString(), minRatingPct.toString()),
        ).use { it.toPapers() }
        if (list.isNotEmpty()) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                list.forEach { db.execSQL("UPDATE papers SET notified=1 WHERE id=?", arrayOf(it.id)) }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        return list
    }

    fun setStarred(id: String, starred: Boolean) {
        writableDatabase.execSQL("UPDATE papers SET starred=? WHERE id=?", arrayOf<Any>(if (starred) 1 else 0, id))
    }

    /**
     * Deletes papers that match no interest or belong to a venue no longer tracked. Starred
     * papers are always kept. Returns how many were deleted.
     */
    fun prune(trackedVenues: List<String>): Int {
        val marks = trackedVenues.joinToString(",") { "?" }
        val outside = if (trackedVenues.isEmpty()) "1" else "venue_id NOT IN ($marks)"
        val stmt = writableDatabase.compileStatement("DELETE FROM papers WHERE starred=0 AND (relevance=0 OR $outside)")
        trackedVenues.forEachIndexed { i, v -> stmt.bindString(i + 1, v) }
        return stmt.executeUpdateDelete()
    }

    /** Reclaims the space freed by deleted rows. Must run outside a transaction. */
    fun compact() = writableDatabase.execSQL("VACUUM")

    /** venue id -> (total papers, relevant papers) */
    fun counts(): Map<String, Pair<Int, Int>> =
        readableDatabase.rawQuery(
            "SELECT venue_id, COUNT(*), SUM(relevance>0) FROM papers GROUP BY venue_id", null
        ).use { c ->
            val m = LinkedHashMap<String, Pair<Int, Int>>()
            while (c.moveToNext()) m[c.getString(0)] = c.getInt(1) to c.getInt(2)
            m
        }

    private fun Cursor.toPapers(): List<Paper> {
        val out = ArrayList<Paper>(count)
        while (moveToNext()) {
            out.add(
                Paper(
                    id = getString(0), venueId = getString(1), number = getInt(2), title = getString(3),
                    abstract = getString(4).orEmpty(), keywords = split(getString(5)), authors = split(getString(6)),
                    venueLabel = getString(7).orEmpty(),
                    status = runCatching { Status.valueOf(getString(8)) }.getOrDefault(Status.UNKNOWN),
                    ratings = getString(9).orEmpty().split(',').mapNotNull { it.toDoubleOrNull() },
                    avgRating = if (isNull(10)) null else getDouble(10),
                    reviewsAt = getLong(11), relevance = getDouble(12), matched = split(getString(13)),
                    starred = getInt(14) == 1, firstSeen = getLong(15),
                    ratingPct = if (isNull(16)) null else getDouble(16),
                    ratingMax = if (isNull(17)) null else getDouble(17),
                )
            )
        }
        return out
    }

    private fun String?.orEmpty() = this ?: ""

    companion object {
        private const val SEP = "\u001F"
        private const val WEEK_MS = 7L * 24 * 3600 * 1000
        private const val COLUMNS =
            "id, venue_id, number, title, abstract, keywords, authors, venue_label, status, ratings, " +
                "avg_rating, reviews_at, relevance, matched, starred, first_seen, rating_pct, rating_max"
    }
}
