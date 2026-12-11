package com.researchradar.app.data

import org.json.JSONArray
import org.json.JSONObject

/** Pure JSON-to-model functions for OpenReview API v2 responses. */
object Parser {

    /** API v2 wraps every content field as {"value": ...}. */
    private fun field(content: JSONObject?, name: String): Any? {
        val f = content?.opt(name) ?: return null
        return if (f is JSONObject) f.opt("value") else f
    }

    private fun str(content: JSONObject?, name: String): String =
        (field(content, name) as? String)?.trim().orEmpty()

    private fun strList(content: JSONObject?, name: String): List<String> =
        when (val v = field(content, name)) {
            is JSONArray -> (0 until v.length()).mapNotNull { (v.opt(it) as? String)?.trim() }.filter { it.isNotEmpty() }
            is String -> v.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
            else -> emptyList()
        }

    fun venueConfig(venueId: String, group: JSONObject): VenueConfig {
        val c = group.optJSONObject("content")
        fun s(name: String, default: String) = str(c, name).ifEmpty { default }
        return VenueConfig(
            venueId = venueId,
            name = s("subtitle", venueId),
            submissionInvitation = s("submission_id", "$venueId/-/Submission"),
            reviewName = s("review_name", "Official_Review"),
            ratingField = s("review_rating", "rating"),
            decisionName = s("decision_name", "Decision"),
            publicSubmissions = field(c, "public_submissions") == true,
            withdrawnVenueId = s("withdrawn_venue_id", "$venueId/Withdrawn_Submission"),
            rejectedVenueId = s("rejected_venue_id", "$venueId/Rejected_Submission"),
            deskRejectedVenueId = s("desk_rejected_venue_id", "$venueId/Desk_Rejected_Submission"),
        )
    }

    fun submission(note: JSONObject, cfg: VenueConfig): ListedPaper? {
        val id = note.optString("id").ifEmpty { return null }
        val c = note.optJSONObject("content")
        val title = str(c, "title").ifEmpty { return null }
        val noteVenueId = str(c, "venueid")
        val venueLabel = str(c, "venue")
        val status = when {
            noteVenueId == cfg.withdrawnVenueId || venueLabel.contains("Withdrawn", true) -> Status.WITHDRAWN
            noteVenueId == cfg.rejectedVenueId || noteVenueId == cfg.deskRejectedVenueId ||
                venueLabel.contains("Rejected", true) -> Status.REJECTED
            noteVenueId == cfg.venueId -> Status.ACCEPTED
            noteVenueId.isEmpty() -> Status.UNKNOWN
            else -> Status.UNDER_REVIEW
        }
        return ListedPaper(
            id = id,
            venueId = cfg.venueId,
            number = note.optInt("number", 0),
            title = title,
            abstract = str(c, "abstract"),
            keywords = strList(c, "keywords"),
            authors = strList(c, "authors"),
            venueLabel = venueLabel.ifEmpty { cfg.name },
            status = status,
            mdate = note.optLong("mdate", 0L),
        )
    }

    /** Ratings are numbers at some venues and strings such as "8: accept, good paper" at others. */
    fun rating(value: Any?): Double? = when (value) {
        is Number -> value.toDouble()
        is String -> Regex("""^\s*(-?\d+(\.\d+)?)""").find(value)?.groupValues?.get(1)?.toDoubleOrNull()
        else -> null
    }

    /**
     * Finds the rating field's allowed values anywhere in a review invitation and returns their
     * (min, max). Options are numbers, strings like "8: accept", or {"value": 8, ...} objects.
     */
    fun ratingScale(invitation: JSONObject, ratingField: String): Pair<Double, Double>? {
        fun options(node: Any?): JSONArray? {
            when (node) {
                is JSONObject -> {
                    node.optJSONObject(ratingField)?.optJSONObject("value")?.optJSONObject("param")
                        ?.optJSONArray("enum")?.let { return it }
                    for (key in node.keys()) options(node.opt(key))?.let { return it }
                }
                is JSONArray -> for (i in 0 until node.length()) options(node.opt(i))?.let { return it }
            }
            return null
        }
        val list = options(invitation) ?: return null
        val values = (0 until list.length()).mapNotNull {
            val o = list.opt(it)
            rating(if (o is JSONObject) o.opt("value") else o)
        }
        val min = values.minOrNull() ?: return null
        val max = values.maxOrNull() ?: return null
        return if (max > min) min to max else null
    }

    private fun hasInvitation(note: JSONObject, suffix: String): Boolean {
        val inv = note.optJSONArray("invitations") ?: return false
        return (0 until inv.length()).any { inv.optString(it).endsWith(suffix) }
    }

    /** Summarises the reviews and decision among the notes of one forum. */
    fun reviews(notes: JSONArray, cfg: VenueConfig): ReviewSummary {
        val ratings = ArrayList<Double>()
        var decision: Status? = null
        for (i in 0 until notes.length()) {
            val n = notes.optJSONObject(i) ?: continue
            val c = n.optJSONObject("content")
            if (hasInvitation(n, "/-/${cfg.reviewName}")) {
                rating(field(c, cfg.ratingField))?.let { ratings.add(it) }
            } else if (hasInvitation(n, "/-/${cfg.decisionName}")) {
                val d = str(c, "decision")
                decision = when {
                    d.contains("accept", true) -> Status.ACCEPTED
                    d.contains("reject", true) -> Status.REJECTED
                    else -> decision
                }
            }
        }
        return ReviewSummary(ratings, decision)
    }
}
