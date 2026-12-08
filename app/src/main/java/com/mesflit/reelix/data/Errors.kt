package com.mesflit.reelix.data

import android.content.Context
import androidx.annotation.StringRes
import com.mesflit.reelix.R
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Ekranda gösterilecek mesaj: çeviri anahtarı veya bir hata. */
sealed interface UiMessage {
    data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiMessage
    data class Error(val error: Throwable) : UiMessage
}

fun UiMessage.text(context: Context): String = when (this) {
    is UiMessage.Res -> context.getString(id, *args.toTypedArray())
    is UiMessage.Error -> error.userMessage(context)
}

/** Hatayı kullanıcının dilinde, anlaşılır bir cümleye çevirir. */
fun Throwable.userMessage(context: Context): String {
    var c: Throwable? = this
    while (c != null) {
        when (c) {
            is ApiException -> {
                val base = context.getString(c.res, *c.args.toTypedArray())
                return if (c.detail.isNullOrBlank()) base else "$base\n(${c.detail})"
            }
            is UnknownHostException, is ConnectException, is NoRouteToHostException ->
                return context.getString(R.string.err_offline)
            is SocketTimeoutException -> return context.getString(R.string.err_timeout)
            is SSLException -> return context.getString(R.string.err_ssl)
        }
        c = c.cause
    }
    if (this is IOException) return context.getString(R.string.err_offline)
    return message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.err_unknown)
}
