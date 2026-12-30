package com.wordsnap.app.i18n

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import android.telephony.TelephonyManager
import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import com.google.mlkit.nl.translate.TranslateLanguage
import com.wordsnap.app.data.gamePrefs
import java.util.Locale
import java.util.TimeZone

// 遊戲可以選的語言：介面文字和單字解釋都會換成這個語言
// 介面文字放在 res/values（中文）、values-ja（日文）
enum class AppLanguage(val tag: String, val nativeName: String, val translateTarget: String) {
    Chinese("zh-TW", "中文", TranslateLanguage.CHINESE),
    Japanese("ja", "日本語", TranslateLanguage.JAPANESE);

    val locale: Locale get() = Locale.forLanguageTag(tag)

    companion object {
        // 手機語言是日文就用日文、是中文就用中文；
        // 其他語言（例如英文）看人在哪裡：在日本用日文，其他地區用中文
        fun fromSystem(context: Context): AppLanguage {
            val system = Resources.getSystem().configuration.locales[0]
            return when {
                system.language == "ja" -> Japanese
                system.language == "zh" -> Chinese
                inJapan(context, system) -> Japanese
                else -> Chinese
            }
        }

        // 先看 SIM 卡和電信網路的國家（不需要權限），沒有的話看時區，最後看手機語言設定的地區
        private fun inJapan(context: Context, system: Locale): Boolean {
            val phone = runCatching { context.getSystemService(TelephonyManager::class.java) }.getOrNull()
            val country = listOfNotNull(
                runCatching { phone?.simCountryIso }.getOrNull(),
                runCatching { phone?.networkCountryIso }.getOrNull(),
            ).firstOrNull { it.isNotBlank() }
            if (country != null) return country.equals("jp", ignoreCase = true)
            if (TimeZone.getDefault().id == "Asia/Tokyo") return true
            return system.country.equals("JP", ignoreCase = true)
        }
    }
}

private const val KEY_LANGUAGE = "language"

// 目前選的語言：還沒手動選過就跟著手機系統
fun appLanguage(context: Context): AppLanguage {
    val saved = context.gamePrefs().getString(KEY_LANGUAGE, null)
    return AppLanguage.entries.find { it.name == saved } ?: AppLanguage.fromSystem(context)
}

fun saveAppLanguage(context: Context, language: AppLanguage) {
    context.gamePrefs().edit().putString(KEY_LANGUAGE, language.name).commit()
    Strings.init(context)
}

// 換成遊戲選的語言的 Context，讀到的文字就是那個語言
fun Context.withAppLanguage(): Context {
    val locale = appLanguage(this).locale
    val config = Configuration(resources.configuration)
    config.setLocales(LocaleList(locale))
    return createConfigurationContext(config)
}

// 在任何地方（畫面、資料、通知）都能讀到目前語言的文字
object Strings {
    private var context: Context? = null

    fun init(base: Context) {
        val app = base.applicationContext ?: base
        context = app.withAppLanguage()
    }

    fun get(@StringRes id: Int, vararg args: Any): String {
        val ctx = context ?: error("Strings.init 還沒呼叫")
        return if (args.isEmpty()) ctx.getString(id) else ctx.getString(id, *args)
    }

    fun array(@ArrayRes id: Int): Array<String> {
        val ctx = context ?: error("Strings.init 還沒呼叫")
        return ctx.resources.getStringArray(id)
    }
}

// 讀一句介面文字，例如 tr(R.string.cancel)、tr(R.string.word_count, 12)
fun tr(@StringRes id: Int, vararg args: Any): String = Strings.get(id, *args)

fun trArray(@ArrayRes id: Int): Array<String> = Strings.array(id)
