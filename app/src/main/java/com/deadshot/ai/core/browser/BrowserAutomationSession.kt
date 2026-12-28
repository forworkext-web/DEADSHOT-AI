package com.deadshot.ai.core.browser

import android.graphics.Bitmap
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import com.deadshot.ai.core.network.PublicNetworkAddressPolicy
import java.net.URI
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import com.deadshot.ai.core.telemetry.ExecutionClockStage
import com.deadshot.ai.core.telemetry.ExecutionTelemetry
import kotlin.coroutines.resume

data class BrowserAutomationState(
    val currentUrl: String = "",
    val title: String = "",
    val loading: Boolean = false,
    val pageTextPreview: String = "",
    val error: String = ""
)

/** Visible Android WebView automation. HTTPS-only, no file access, no form submission. */
object BrowserAutomationSession {
    private val mutableState = MutableStateFlow(BrowserAutomationState())
    val state: StateFlow<BrowserAutomationState> = mutableState
    @Volatile private var webView: WebView? = null

    fun attach(view: WebView) {
        webView = view
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        view.webChromeClient = WebChromeClient()
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                !isAllowedUrlSyntax(request.url.toString())

            // WebView invokes this callback off the UI thread. Re-resolve every main-frame
            // and subresource URL so redirects and embedded resources cannot target LAN hosts.
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (isAllowedUrl(request.url.toString())) return null
                return WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    403,
                    "Blocked by DEADSHOT public-network policy",
                    mapOf("Cache-Control" to "no-store"),
                    ByteArrayInputStream(ByteArray(0))
                )
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                mutableState.value = mutableState.value.copy(currentUrl = url.orEmpty(), loading = true, error = "")
            }

            override fun onPageFinished(view: WebView, url: String?) {
                mutableState.value = mutableState.value.copy(
                    currentUrl = url.orEmpty(), title = view.title.orEmpty(), loading = false
                )
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError
            ) {
                if (request.isForMainFrame) {
                    mutableState.value = mutableState.value.copy(
                        currentUrl = request.url.toString(),
                        loading = false,
                        error = error.description?.toString()?.take(180) ?: "Page load failed."
                    )
                }
            }
        }
        mutableState.value = mutableState.value.copy(
            currentUrl = view.url.orEmpty(), title = view.title.orEmpty(), loading = view.progress < 100
        )
    }

    fun detach(view: WebView) {
        if (webView === view) {
            webView = null
            mutableState.value = BrowserAutomationState(error = "Browser view closed.")
        }
    }

    suspend fun navigate(rawUrl: String): String {
        val safeUrl = withContext(Dispatchers.IO) { normalizeAndValidateUrl(rawUrl) }
        val view = requireView()
        withContext(Dispatchers.Main.immediate) {
            mutableState.value = mutableState.value.copy(loading = true, error = "")
            view.loadUrl(safeUrl)
        }
        withTimeout(PAGE_LOAD_TIMEOUT_MS) {
            state.first { !it.loading && it.currentUrl.isNotBlank() }
        }
        val error = state.value.error
        check(error.isBlank()) { "Browser navigation failed: $error" }
        return snapshot()
    }

    suspend fun snapshot(): String {
        val view = requireView()
        val result = evaluate(view, """
            (() => ({
              url: location.href,
              title: document.title || "",
              text: (document.body && document.body.innerText || "").slice(0, 10000),
              forms: Array.from(document.querySelectorAll("input,textarea,select"))
                .filter(e => !!(e.offsetWidth || e.offsetHeight || e.getClientRects().length))
                .slice(0, 80)
                .map(e => ({
                  tag: e.tagName.toLowerCase(),
                  type: (e.getAttribute("type") || "").toLowerCase(),
                  label: (e.getAttribute("aria-label") || e.getAttribute("placeholder") ||
                    (e.labels && Array.from(e.labels).map(x => x.innerText).join(" ")) ||
                    e.getAttribute("name") || "").slice(0, 120),
                  disabled: !!e.disabled,
                  valuePresent: !!(e.value || "")
                }))
            }))()
        """.trimIndent())
        val text = result.optString("text").take(10_000)
        val title = result.optString("title").take(300)
        val url = result.optString("url").take(2_000)
        mutableState.value = mutableState.value.copy(currentUrl = url, title = title, pageTextPreview = text.take(600))
        return buildString {
            appendLine("BROWSER PAGE SNAPSHOT")
            appendLine("URL: $url")
            appendLine("TITLE: $title")
            appendLine("VISIBLE TEXT:")
            appendLine(text)
            appendLine("VISIBLE FORM FIELDS:")
            appendLine(result.optJSONArray("forms")?.toString().orEmpty())
            append("END BROWSER SNAPSHOT")
        }.take(MAX_SNAPSHOT_CHARS)
    }

    suspend fun clickExactVisibleLabel(label: String): String {
        require(label.isNotBlank() && label.length <= MAX_LABEL_CHARS) { "Visible label is empty or too long." }
        check(!isSensitiveLabel(label)) { "This control is classified as sensitive and cannot be automated." }
        val view = requireView()
        val appResponseStartedAt = System.nanoTime()
        val before = evaluate(view, "({url:location.href,text:(document.body&&document.body.innerText||'').slice(0,6000)})")
        val script = """
            (() => {
              const wanted = ${JSONObject.quote(label)};
              const visible = e => !!(e.offsetWidth || e.offsetHeight || e.getClientRects().length);
              const controls = Array.from(document.querySelectorAll("a,button,[role='button'],input[type='button']"))
                .filter(e => visible(e) && !e.disabled)
                .filter(e => (e.innerText || e.textContent || e.getAttribute("aria-label") || "").trim() === wanted);
              if (controls.length !== 1) return {ok:false,reason:controls.length === 0 ? "No exact visible control matched." : "More than one control matched."};
              const target = controls[0];
              if (target.tagName === "BUTTON" && (target.type || "").toLowerCase() === "submit")
                return {ok:false,reason:"Form-submit buttons are blocked."};
              if (target.tagName === "INPUT" && (target.type || "").toLowerCase() === "submit")
                return {ok:false,reason:"Form-submit controls are blocked."};
              target.click();
              return {ok:true};
            })()
        """.trimIndent()
        val outcome = evaluate(view, script)
        check(outcome.optBoolean("ok")) { outcome.optString("reason", "Browser rejected the click.") }
        delay(ACTION_SETTLE_DELAY_MS)
        val after = evaluate(view, "({url:location.href,text:(document.body&&document.body.innerText||'').slice(0,6000)})")
        val changed = before.optString("url") != after.optString("url") ||
            before.optString("text") != after.optString("text")
        check(changed) { "The click was dispatched, but no URL or visible-page change could be verified." }
        mutableState.value = mutableState.value.copy(currentUrl = after.optString("url"), title = view.title.orEmpty())
        ExecutionTelemetry.record(ExecutionClockStage.APP_RESPONSE, ((System.nanoTime() - appResponseStartedAt) / 1_000_000L).coerceAtLeast(0L))
        return "Verified: clicked the unique visible control '$label'; page state changed. Form submission is blocked."
    }

    suspend fun fillUniqueEmptyField(label: String, value: String): String {
        require(label.isNotBlank() && label.length <= MAX_LABEL_CHARS) { "Field label is empty or too long." }
        require(value.isNotBlank() && value.length <= MAX_FIELD_VALUE_CHARS) { "Text is empty or too long." }
        check(!isSensitiveLabel(label)) { "This field is classified as sensitive and cannot be filled." }
        val view = requireView()
        val appResponseStartedAt = System.nanoTime()
        val script = """
            (() => {
              const wanted = ${JSONObject.quote(label)};
              const value = ${JSONObject.quote(value)};
              const visible = e => !!(e.offsetWidth || e.offsetHeight || e.getClientRects().length);
              const fields = Array.from(document.querySelectorAll("input,textarea"))
                .filter(e => visible(e) && !e.disabled && !e.readOnly && !e.value)
                .filter(e => {
                  const type = (e.getAttribute("type") || "text").toLowerCase();
                  if (!["text","search","email","tel","url"].includes(type) && e.tagName !== "TEXTAREA") return false;
                  if (e.autocomplete && /current-password|new-password|one-time-code|cc-/i.test(e.autocomplete)) return false;
                  const text = (e.getAttribute("aria-label") || e.getAttribute("placeholder") ||
                    (e.labels && Array.from(e.labels).map(x => x.innerText).join(" ")) ||
                    e.getAttribute("name") || "").trim();
                  return text === wanted;
                });
              if (fields.length !== 1) return {ok:false,reason:fields.length === 0 ? "No unique empty visible field matched." : "More than one field matched."};
              const field = fields[0];
              const setter = Object.getOwnPropertyDescriptor(Object.getPrototypeOf(field), "value")?.set;
              if (setter) setter.call(field, value); else field.value = value;
              field.dispatchEvent(new Event("input", {bubbles:true}));
              field.dispatchEvent(new Event("change", {bubbles:true}));
              return {ok:field.value === value};
            })()
        """.trimIndent()
        val outcome = evaluate(view, script)
        check(outcome.optBoolean("ok")) { outcome.optString("reason", "Browser could not verify the field value.") }
        val verification = evaluate(view, """
            (() => {
              const wanted = ${JSONObject.quote(label)};
              const value = ${JSONObject.quote(value)};
              const fields = Array.from(document.querySelectorAll("input,textarea")).filter(e => {
                const text = (e.getAttribute("aria-label") || e.getAttribute("placeholder") ||
                  (e.labels && Array.from(e.labels).map(x => x.innerText).join(" ")) ||
                  e.getAttribute("name") || "").trim();
                return text === wanted && (e.offsetWidth || e.offsetHeight || e.getClientRects().length);
              });
              return {verified:fields.length === 1 && fields[0].value === value};
            })()
        """.trimIndent())
        check(verification.optBoolean("verified")) { "The entered text could not be read back from the same field." }
        ExecutionTelemetry.record(ExecutionClockStage.APP_RESPONSE, ((System.nanoTime() - appResponseStartedAt) / 1_000_000L).coerceAtLeast(0L))
        return "Verified: filled the empty field '$label'. The form was not submitted."
    }

    suspend fun goBack(): String {
        val view = requireView()
        val previousUrl = state.value.currentUrl
        val canGoBack = withContext(Dispatchers.Main.immediate) { view.canGoBack() }
        if (!canGoBack) return "There is no previous browser page."
        withContext(Dispatchers.Main.immediate) { view.goBack() }
        val destination = withTimeout(PAGE_LOAD_TIMEOUT_MS) {
            state.first { !it.loading && it.currentUrl.isNotBlank() && it.currentUrl != previousUrl }
        }
        return "Verified: browser navigated back to ${destination.currentUrl}."
    }

    private fun requireView(): WebView = webView ?: error("Open the Browser tab before asking DEADSHOT to automate a webpage.")

    private suspend fun evaluate(view: WebView, script: String): JSONObject =
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                view.evaluateJavascript(script) { raw ->
                    if (!continuation.isActive) return@evaluateJavascript
                    try { continuation.resume(JSONObject(raw ?: "{}")) }
                    catch (error: Exception) { continuation.resume(JSONObject().put("evaluation_error", error.message ?: "Invalid browser response.")) }
                }
            }
        }

    private fun normalizeAndValidateUrl(value: String): String {
        val trimmed = value.trim()
        val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        require(isAllowedUrl(candidate)) { "Only public HTTPS webpages are allowed in DEADSHOT Browser." }
        return candidate
    }

    private fun isAllowedUrlSyntax(value: String): Boolean = runCatching {
        val uri = URI(value)
        val host = uri.host?.lowercase(Locale.ROOT)?.trim('[', ']')?.trimEnd('.') ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.userInfo != null ||
            host.isBlank() || uri.port !in setOf(-1, 443)
        ) return false
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            host.endsWith(".internal") || host.endsWith(".lan")
        ) return false
        val isIpLiteral = host.contains(":") || host.matches(Regex("^\\d{1,3}(?:\\.\\d{1,3}){3}$"))
        !isIpLiteral || PublicNetworkAddressPolicy.resolvesOnlyToPublicAddresses(host)
    }.getOrDefault(false)

    private fun isAllowedUrl(value: String): Boolean = runCatching {
        isAllowedUrlSyntax(value).not() && return false
        val host = URI(value).host?.trim('[', ']') ?: return false
        PublicNetworkAddressPolicy.resolvesOnlyToPublicAddresses(host)
    }.getOrDefault(false)

    private fun isSensitiveLabel(value: String): Boolean = SENSITIVE_LABELS.containsMatchIn(value)

    private const val MAX_LABEL_CHARS = 120
    private const val MAX_FIELD_VALUE_CHARS = 500
    private const val MAX_SNAPSHOT_CHARS = 12_000
    private const val PAGE_LOAD_TIMEOUT_MS = 30_000L
    private const val ACTION_SETTLE_DELAY_MS = 500L
    private val SENSITIVE_LABELS = Regex(
        "(?i)(password|passcode|pin|otp|one.time|verification|security code|card number|cvv|cvc|payment|pay now|purchase|buy now|transfer|send money|delete|remove account|\\u09aa\\u09be\\u09b8\\u0993\\u09df\\u09be\\u09b0\\u09cd\\u09a1|\\u09aa\\u09bf\\u09a8|\\u0993\\u099f\\u09bf\\u09aa\\u09bf|\\u09aa\\u09c7\\u09ae\\u09c7\\u09a8\\u09cd\\u099f|\\u099f\\u09be\\u0995\\u09be \\u09aa\\u09be\\u09a0\\u09be\\u09a8|\\u09ae\\u09c1\\u099b\\u09c7 \\u09ab\\u09c7\\u09b2)"
    )
}
