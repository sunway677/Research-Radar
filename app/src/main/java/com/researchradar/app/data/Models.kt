package com.researchradar.app.data

import com.researchradar.app.tr

enum class Status(private val zh: String, private val en: String) {
    UNDER_REVIEW("审稿中", "Under review"),
    ACCEPTED("已录用", "Accepted"),
    REJECTED("被拒", "Rejected"),
    WITHDRAWN("已撤稿", "Withdrawn"),
    UNKNOWN("未知", "Unknown");

    val label: String get() = tr(zh, en)
}

/** A submission as listed by OpenReview, before local scoring and review data. */
data class ListedPaper(
    val id: String,
    val venueId: String,
    val number: Int,
    val title: String,
    val abstract: String,
    val keywords: List<String>,
    val authors: List<String>,
    val venueLabel: String,
    val status: Status,
    val mdate: Long,
)

data class Paper(
    val id: String,
    val venueId: String,
    val number: Int,
    val title: String,
    val abstract: String,
    val keywords: List<String>,
    val authors: List<String>,
    val venueLabel: String,
    val status: Status,
    val ratings: List<Double>,
    val avgRating: Double?,
    val reviewsAt: Long,
    val relevance: Double,
    val matched: List<String>,
    val starred: Boolean,
    val firstSeen: Long,
    /** Average rating as a 0..100 share of the venue's scale; null until the scale is known. */
    val ratingPct: Double? = null,
    val ratingMax: Double? = null,
) {
    val forumUrl: String get() = "https://openreview.net/forum?id=$id"
    val pdfUrl: String get() = "https://openreview.net/pdf?id=$id"
}

/** Per-venue settings published by OpenReview in the venue group. */
data class VenueConfig(
    val venueId: String,
    val name: String,
    val submissionInvitation: String,
    val reviewName: String,
    val ratingField: String,
    val decisionName: String,
    val publicSubmissions: Boolean,
    val withdrawnVenueId: String,
    val rejectedVenueId: String,
    val deskRejectedVenueId: String,
)

data class ReviewSummary(val ratings: List<Double>, val decision: Status?)
