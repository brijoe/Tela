package app.tela.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * 语言切换走 AppCompat 的 per-app locale：立即生效，系统里也能看到这个 App 的语言设置。
 * 空字符串表示跟随系统。
 */
fun applyLanguage(tag: String) {
    val locales = if (tag.isBlank()) {
        LocaleListCompat.getEmptyLocaleList()
    } else {
        LocaleListCompat.forLanguageTags(tag)
    }
    AppCompatDelegate.setApplicationLocales(locales)
}
