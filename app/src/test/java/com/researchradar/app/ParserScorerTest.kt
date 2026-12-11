package com.researchradar.app

import com.researchradar.app.data.Parser
import com.researchradar.app.data.Scorer
import com.researchradar.app.data.Status
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserScorerTest {
    private val venue = "ICLR.cc/2027/Conference"
    private val group = JSONObject(
        """{"id":"$venue","content":{"subtitle":{"value":"ICLR 2027"},
           "submission_id":{"value":"$venue/-/Submission"},"review_name":{"value":"Official_Review"},
           "review_rating":{"value":"rating"},"decision_name":{"value":"Decision"},
           "public_submissions":{"value":true},
           "withdrawn_venue_id":{"value":"$venue/Withdrawn_Submission"},
           "rejected_venue_id":{"value":"$venue/Rejected_Submission"},
           "desk_rejected_venue_id":{"value":"$venue/Desk_Rejected_Submission"}}}"""
    )
    private val cfg = Parser.venueConfig(venue, group)

    private fun note(venueId: String, label: String) = JSONObject(
        """{"id":"abc123","number":42,"mdate":1700000000000,"content":{
           "title":{"value":"Flow-Matching for Video Diffusion Models"},
           "abstract":{"value":"We study diffusion models. Diffusion models are great."},
           "keywords":{"value":["video generation","flow matching"]},
           "authors":{"value":["A One","B Two"]},
           "venue":{"value":"$label"},"venueid":{"value":"$venueId"}}}"""
    )

    @Test fun venueConfigReadsGroup() {
        assertEquals("ICLR 2027", cfg.name)
        assertEquals("rating", cfg.ratingField)
        assertTrue(cfg.publicSubmissions)
    }

    @Test fun submissionStatusFromVenueId() {
        assertEquals(Status.UNDER_REVIEW, Parser.submission(note("$venue/Submission", "Submitted to ICLR 2027"), cfg)!!.status)
        assertEquals(Status.ACCEPTED, Parser.submission(note(venue, "ICLR 2027 Oral"), cfg)!!.status)
        assertEquals(Status.REJECTED, Parser.submission(note("$venue/Rejected_Submission", "Submitted to ICLR 2027"), cfg)!!.status)
        assertEquals(Status.WITHDRAWN, Parser.submission(note("$venue/Withdrawn_Submission", "ICLR 2027 Conference Withdrawn Submission"), cfg)!!.status)
        val p = Parser.submission(note(venue, "ICLR 2027 Poster"), cfg)!!
        assertEquals(42, p.number)
        assertEquals(listOf("video generation", "flow matching"), p.keywords)
    }

    @Test fun ratingFormats() {
        assertEquals(8.0, Parser.rating(8)!!, 0.0)
        assertEquals(6.0, Parser.rating("6: marginally above the acceptance threshold")!!, 0.0)
        assertNull(Parser.rating("n/a"))
    }

    @Test fun reviewsAndDecision() {
        val notes = JSONArray(
            """[{"invitations":["$venue/Submission42/-/Official_Review"],"content":{"rating":{"value":8}}},
                {"invitations":["$venue/Submission42/-/Official_Review","$venue/-/Edit"],"content":{"rating":{"value":"6: ok"}}},
                {"invitations":["$venue/Submission42/-/Official_Comment"],"content":{"comment":{"value":"hi"}}},
                {"invitations":["$venue/Submission42/-/Decision"],"content":{"decision":{"value":"Accept (Poster)"}}}]"""
        )
        val s = Parser.reviews(notes, cfg)
        assertEquals(listOf(8.0, 6.0), s.ratings)
        assertEquals(Status.ACCEPTED, s.decision)
    }

    @Test fun interestsParse() {
        val list = Scorer.parseInterests("diffusion model*2\nFlow-Matching, video generation:1.5\n# comment\n")
        assertEquals(listOf("diffusion model", "flow matching", "video generation"), list.map { it.term })
        assertEquals(listOf(2.0, 1.0, 1.5), list.map { it.weight })
    }

    @Test fun scoringRanksRelevantHigher() {
        val m = Scorer.matchers(Scorer.parseInterests("diffusion model*2\nflow matching\nprotein"))
        val hit = Scorer.score(
            "Flow-Matching for Video Diffusion Models", "We study diffusion models. Diffusion models are great.",
            listOf("video generation", "flow matching"), m
        )
        val miss = Scorer.score("Graph neural networks for chemistry", "Molecules and graphs.", listOf("gnn"), m)
        val partial = Scorer.score("A survey", "This touches on flow matching once.", emptyList(), m)
        assertEquals(listOf("diffusion model", "flow matching"), hit.matched)
        assertEquals(0.0, miss.relevance, 0.0)
        assertTrue(hit.relevance > partial.relevance && partial.relevance > 0)
        assertTrue(hit.relevance <= 100.0)
        // whole-word matching: "protein" must not match inside another word
        assertEquals(0.0, Scorer.score("Lipoproteinase study", "", emptyList(), m).relevance, 0.0)
    }
}

class RatingScaleTest {
    @Test fun scaleFromNestedInvitation() {
        val inv = JSONObject(
            """{"id":"V/-/Official_Review","edit":{"invitation":{"edit":{"note":{"content":{
               "summary":{"value":{"param":{"type":"string"}}},
               "rating":{"value":{"param":{"type":"integer","enum":[
                 {"value":0,"description":"0: strong reject"},{"value":2,"description":"2"},
                 {"value":10,"description":"10: strong accept"}]}}}}}}}}}"""
        )
        assertEquals(0.0 to 10.0, Parser.ratingScale(inv, "rating"))
        assertNull(Parser.ratingScale(inv, "overall_recommendation"))
    }

    @Test fun scaleFromStringOptions() {
        val inv = JSONObject(
            """{"edit":{"note":{"content":{"rating":{"value":{"param":{"enum":["1: reject","3: weak","5: accept"]}}}}}}}"""
        )
        assertEquals(1.0 to 5.0, Parser.ratingScale(inv, "rating"))
    }
}
