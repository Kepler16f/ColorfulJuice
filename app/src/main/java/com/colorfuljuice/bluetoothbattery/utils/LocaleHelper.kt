package com.colorfuljuice.bluetoothbattery.utils

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale

/**
 * 应用语言的切换与持久化。
 *
 * Compose 的 `stringResource` 是从 `LocalContext.current.resources` 取文案的,
 * 而 Activity 的 resources 只有在"用带目标 locale 的 Configuration 重建"之后才会变。
 * 之前用的是早已废弃的 `resources.updateConfiguration()`:它改了 Configuration,
 * 却不会触发 Activity 重建,Compose 因此不会重新读取资源 —— 表现就是"切换语言没反应"。
 *
 * 现在的做法:
 *  1. 把选中的语言镜像进 SharedPreferences。
 *     必须用 SharedPreferences 而不是 DataStore:attachBaseContext 阶段要同步读到,
 *     而 DataStore 是 suspend API,那时拿不到。
 *  2. attachBaseContext 里用 createConfigurationContext 造一个带目标 locale 的 Context,
 *     Activity 从此就基于这个 Context 取资源。
 *  3. 语言真的变了才 recreate() 重建 Activity,重建后走第 2 步,文案随之更新。
 *
 * 之所以不用 AppCompatDelegate.setApplicationLocales:它要求 Activity 继承 AppCompatActivity,
 * 而本项目的窗口主题是平台的 android:Theme.Material.*(不是 AppCompat 主题),
 * 换基类就必须连带换主题,风险面比这个方案大得多。
 */
object LocaleHelper {

    private const val PREFS_NAME = "settings_locale"
    private const val KEY_LOCALE = "locale"

    /**
     * 语言代码 -> Locale。
     * "system" 表示跟随系统,返回系统当前默认 locale。
     */
    fun localeFor(language: String): Locale = when (language) {
        "zh" -> Locale.SIMPLIFIED_CHINESE
        "zh-rTW" -> Locale.TRADITIONAL_CHINESE
        "en" -> Locale.ENGLISH
        else -> Locale.getDefault()
    }

    /** 读取已保存的语言代码,没存过返回 "system"。 */
    fun savedLanguage(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LOCALE, "system") ?: "system"

    /** 镜像语言选择,供下次 attachBaseContext 同步读取。 */
    fun saveLanguage(context: Context, language: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_LOCALE, language).apply()
    }

    /**
     * 给 base context 套上目标 locale。
     * 在 Activity.attachBaseContext 里调用。
     */
    fun wrap(base: Context): Context {
        val locale = localeFor(savedLanguage(base))
        // 进程级默认值也一起切掉,少数格式化代码(如日期/数字)依赖它
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }

    /**
     * 应用语言设置。
     *
     * @return true 表示语言确实变了、已经触发 Activity 重建。
     */
    fun apply(activity: Activity, language: String): Boolean {
        saveLanguage(activity, language)
        val target = localeFor(language)
        val current = activity.resources.configuration.locales[0]
        // 已经是对的目标语言就别重建,否则会陷入"重建 -> 重新应用 -> 再重建"的死循环
        if (current == target) return false
        activity.recreate()
        return true
    }
}
