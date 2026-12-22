package io.aatricks.easyreader.util

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

private val ASURA_TOKEN_REGEX = Regex("(/comics/[^/]+)-[0-9a-f]{8}(?=/|$)")
private const val HTTP_NOT_FOUND = 404
private const val HTTP_GONE = 410

internal fun isAsuraHost(host: String): Boolean = host == "asurascans.com" || host.endsWith(".asurascans.com")

/**
 * Asura ends every series slug with a site-wide token ("breakers-030ff47a") and replaces that
 * token from time to time. Library rows keep the old one, so identity has to ignore it.
 */
internal fun stripAsuraToken(path: String): String = path.replace(ASURA_TOKEN_REGEX, "$1")

/**
 * Retries a dead Asura link without its token; the site redirects the bare slug to the live one.
 * Must be installed outside [SafeRedirectInterceptor] so that redirect is followed.
 */
class StaleAsuraLinkInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val retryUrl = if (response.code == HTTP_NOT_FOUND || response.code == HTTP_GONE) {
            tokenlessUrl(request.url)
        } else {
            null
        }
        if (retryUrl == null) return response
        response.close()
        return chain.proceed(request.newBuilder().url(retryUrl).build())
    }

    private fun tokenlessUrl(url: HttpUrl): HttpUrl? {
        if (!isAsuraHost(url.host)) return null
        val stripped = stripAsuraToken(url.encodedPath)
        return if (stripped == url.encodedPath) null else url.newBuilder().encodedPath(stripped).build()
    }
}
