package com.researchradar.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** User preferences. The OpenReview password and token are encrypted with an Android Keystore key. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("radar", Context.MODE_PRIVATE)

    var email: String
        get() = prefs.getString("email", "").orEmpty()
        set(v) = prefs.edit().putString("email", v).apply()

    var language: String
        get() = prefs.getString("language", "system").orEmpty()
        set(v) = prefs.edit().putString("language", v).apply()

    /** The OpenReview profile id, such as "~First_Last1", learned at sign-in. */
    var profileId: String
        get() = prefs.getString("profileId", "").orEmpty()
        set(v) = prefs.edit().putString("profileId", v).apply()

    /** Google Scholar profile: a full URL or just the user id from it. */
    var scholar: String
        get() = prefs.getString("scholar", "").orEmpty()
        set(v) = prefs.edit().putString("scholar", v).apply()

    val scholarUrl: String?
        get() {
            val s = scholar.trim()
            return when {
                s.isEmpty() -> null
                s.startsWith("http://") || s.startsWith("https://") -> s
                s.startsWith("scholar.google") -> "https://$s"
                else -> "https://scholar.google.com/citations?user=" + java.net.URLEncoder.encode(s, "UTF-8")
            }
        }

    var interests: String
        get() = prefs.getString("interests", "").orEmpty()
        set(v) = prefs.edit().putString("interests", v).apply()

    var venues: String
        get() = prefs.getString("venues", DEFAULT_VENUES).orEmpty()
        set(v) = prefs.edit().putString("venues", v).apply()

    val venueIds: List<String>
        get() = venues.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.distinct()

    /** Relevance a paper needs, together with a good rating or acceptance, to be pushed. */
    var minRelevance: Float
        get() = prefs.getFloat("minRelevance", 50f)
        set(v) = prefs.edit().putFloat("minRelevance", v).apply()

    /** Minimum average rating, as a percentage of the venue's rating scale. */
    var minRatingPct: Float
        get() = prefs.getFloat("minRatingPct", 60f)
        set(v) = prefs.edit().putFloat("minRatingPct", v).apply()

    /** Whether the database has been compacted since abstracts of unrelated papers were dropped. */
    var compacted: Boolean
        get() = prefs.getBoolean("compacted", false)
        set(v) = prefs.edit().putBoolean("compacted", v).apply()

    /** The rating range the user entered for a venue, which overrides the inferred one. */
    fun scaleFor(venueId: String): Pair<Double, Double>? {
        val parts = prefs.getString("scale_$venueId", null)?.split(',') ?: return null
        val min = parts.getOrNull(0)?.toDoubleOrNull() ?: return null
        val max = parts.getOrNull(1)?.toDoubleOrNull() ?: return null
        return if (max > min) min to max else null
    }

    fun setScale(venueId: String, scale: Pair<Double, Double>?) {
        val edit = prefs.edit()
        if (scale == null) edit.remove("scale_$venueId") else edit.putString("scale_$venueId", "${scale.first},${scale.second}")
        edit.apply()
    }

    /** Store only papers that match the interests or are starred, to keep the database small. */
    var relevantOnly: Boolean
        get() = prefs.getBoolean("relevantOnly", false)
        set(v) = prefs.edit().putBoolean("relevantOnly", v).apply()

    /** Background sync every 12 hours. Off by default: syncing happens when the user asks. */
    var autoSync: Boolean
        get() = prefs.getBoolean("autoSync", false)
        set(v) = prefs.edit().putBoolean("autoSync", v).apply()

    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifiOnly", true)
        set(v) = prefs.edit().putBoolean("wifiOnly", v).apply()

    var lastSync: Long
        get() = prefs.getLong("lastSync", 0L)
        set(v) = prefs.edit().putLong("lastSync", v).apply()

    var lastLog: String
        get() = prefs.getString("lastLog", "").orEmpty()
        set(v) = prefs.edit().putString("lastLog", v).apply()

    var password: String?
        get() = decrypt(prefs.getString("pw", null))
        set(v) = prefs.edit().putString("pw", v?.let(::encrypt)).apply()

    var token: String?
        get() = decrypt(prefs.getString("tok", null))
        set(v) = prefs.edit().putString("tok", v?.let(::encrypt)).apply()

    val hasAccount: Boolean get() = email.isNotEmpty() && prefs.contains("pw") && prefs.getString("pw", null) != null

    fun clearAccount() = prefs.edit().remove("pw").remove("tok").remove("profileId").apply()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String?): String? {
        if (stored.isNullOrEmpty()) return null
        return runCatching {
            val (iv, data) = stored.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.getOrNull()
    }

    companion object {
        private const val KEY_ALIAS = "radar_secret"
        const val HIGH_RELEVANCE = 85.0
        const val DEFAULT_VENUES =
            "ICLR.cc/2027/Conference\nICLR.cc/2026/Conference\nNeurIPS.cc/2026/Conference\n" +
                "ICML.cc/2026/Conference\nthecvf.com/CVPR/2026/Conference"
    }
}
