package com.hanisul.librarium

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import java.util.Locale

/** The interface language: "ar", "en", or "" to follow the phone, which it does until one is chosen. Android 13 and later keep it themselves, and list it in the phone's settings too. */
object Language {
    private const val KEY = "language"
    private fun store(context: Context) = context.getSharedPreferences("interface", Context.MODE_PRIVATE)

    fun chosen(context: Context): String =
        if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).applicationLocales.let { if (it.isEmpty) "" else it[0].language }
        else store(context).getString(KEY, "").orEmpty()

    /** The language on screen now, chosen or the phone's: the app has these two only. */
    fun shown(context: Context): String = if (context.resources.configuration.locales[0].language == "ar") "ar" else "en"

    fun choose(activity: Activity, tag: String) {
        if (tag == chosen(activity)) return
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
        } else {
            store(activity).edit(commit = true) { putString(KEY, tag) }
            activity.recreate()
        }
    }

    /** What the activity must be laid over before Android 13; null when nothing is chosen. */
    fun configuration(base: Context): Configuration? {
        if (Build.VERSION.SDK_INT >= 33) return null
        val tag = chosen(base).ifEmpty { return null }
        return Configuration().apply { fontScale = 0f; setLocale(Locale.forLanguageTag(tag)) }
    }
}
