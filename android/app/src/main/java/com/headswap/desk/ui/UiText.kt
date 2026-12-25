package com.headswap.desk.ui

import android.content.Context
import java.util.Locale

/**
 * Text for the user without a Context: a resource + format arguments, or a ready string (e.g. an exception message).
 * Pure logic (HomeLogic, Readiness) returns UiText, the UI or a notification turns it into a string via [get].
 */
sealed class UiText {
    data class Res(val id: Int, val args: List<Any> = emptyList()) : UiText()

    data class Plural(val id: Int, val count: Int, val args: List<Any> = listOf(count)) : UiText()

    data class Raw(val text: String) : UiText()

    fun get(ctx: Context): String = when (this) {
        is Res -> if (args.isEmpty()) ctx.getString(id) else ctx.getString(id).fill(args, ctx)
        is Plural -> ctx.resources.getQuantityString(id, count).fill(args, ctx)
        is Raw -> text
    }

    companion object {
        fun res(id: Int, vararg args: Any): UiText = Res(id, args.toList())

        fun raw(text: String): UiText = Raw(text)

        /** An argument may itself be UiText: resolved with the same context. */
        private fun Any.resolve(ctx: Context): Any = if (this is UiText) get(ctx) else this

        /** Resources would write numbers in the digits of the phone's language, the app's text is English. */
        private fun String.fill(args: List<Any>, ctx: Context): String =
            format(Locale.ROOT, *args.map { it.resolve(ctx) }.toTypedArray())
    }
}
