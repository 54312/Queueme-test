package com.example.ui.auth

import android.content.Context

object TermsConsentStore {
    const val TERMS_OF_SERVICE_URL =
        "https://hundraath.blogspot.com/p/terms-of-services-queueme.html"

    private const val PREFS_NAME = "queueme_consent_prefs"
    private const val KEY_TERMS_ACCEPTED = "terms_of_service_accepted"
    private const val KEY_TERMS_URL = "terms_of_service_url"
    private const val KEY_TERMS_ACCEPTED_AT = "terms_of_service_accepted_at"

    fun hasAcceptedTerms(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val accepted = prefs.getBoolean(KEY_TERMS_ACCEPTED, false)
        val acceptedUrl = prefs.getString(KEY_TERMS_URL, null)
        return accepted && acceptedUrl == TERMS_OF_SERVICE_URL
    }

    fun markTermsAccepted(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_TERMS_ACCEPTED, true)
            .putString(KEY_TERMS_URL, TERMS_OF_SERVICE_URL)
            .putLong(KEY_TERMS_ACCEPTED_AT, System.currentTimeMillis())
            .apply()
    }

    fun clearTermsAcceptance(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
    }
}
