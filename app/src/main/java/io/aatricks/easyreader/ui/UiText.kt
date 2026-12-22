package io.aatricks.easyreader.ui

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

/** Text a ViewModel wants shown, turned into words by the screen so it follows the user's language. */
sealed interface UiText {
    /** Already worded elsewhere, e.g. the reason a site or the system gave. */
    data class Raw(val text: String) : UiText

    /** Takes up to two arguments; one that is itself a [UiText] is resolved first. */
    data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText

    data class Plural(@PluralsRes val id: Int, val count: Int) : UiText

    companion object {
        fun of(@StringRes id: Int, vararg args: Any): UiText = Res(id, args.toList())
    }
}

fun UiText.resolve(resources: Resources): String = when (this) {
    is UiText.Raw -> text
    is UiText.Res -> {
        val words = args.map { if (it is UiText) it.resolve(resources) else it }
        // Formatting ignores arguments the string does not use.
        resources.getString(id, words.getOrNull(0), words.getOrNull(1))
    }
    is UiText.Plural -> resources.getQuantityString(id, count, count)
}
