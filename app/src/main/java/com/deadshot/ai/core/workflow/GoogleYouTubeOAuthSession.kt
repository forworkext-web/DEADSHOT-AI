package com.deadshot.ai.core.workflow

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Google Identity OAuth session. Access tokens remain in memory; no refresh token or client secret is stored on-device. */
class GoogleYouTubeOAuthSession(context: Context) : CreatorYouTubeOAuthSession {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences("deadshot_youtube_oauth", Context.MODE_PRIVATE)
    @Volatile private var token: String? = null
    @Volatile private var scopes: Set<String> =
        preferences.getStringSet(KEY_GRANTED_SCOPES, emptySet()).orEmpty().toSet()
    @Volatile private var connected: Boolean = scopes.contains(SCOPE_YOUTUBE_READ)
    @Volatile private var tokenExpiresAtMillis: Long = 0L

    val connectedState = androidx.compose.runtime.mutableStateOf(connected)
    val statusState = androidx.compose.runtime.mutableStateOf(
        if (connected) "PERMISSIONS SAVED · ACCESS TOKEN WILL REFRESH ON DEMAND" else "NOT CONNECTED"
    )

    fun beginAuthorization(activity: Activity, launcher: ActivityResultLauncher<IntentSenderRequest>) {
        statusState.value = "REQUESTING GOOGLE PERMISSION"
        Identity.getAuthorizationClient(activity).authorize(buildRequest())
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pending = result.pendingIntent
                    if (pending == null) {
                        statusState.value = "AUTHORIZATION NEEDS USER ACTION"
                    } else {
                        runCatching {
                            launcher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                        }.onFailure { statusState.value = "AUTHORIZATION COULD NOT OPEN: ${it.message}" }
                    }
                } else {
                    accept(result.accessToken, result.grantedScopes)
                }
            }
            .addOnFailureListener { error ->
                statusState.value = "GOOGLE AUTHORIZATION FAILED: ${error.message ?: "Unknown error"}"
                connectedState.value = false
            }
    }

    fun completeAuthorization(activity: Activity, data: Intent?): Boolean {
        if (data == null) {
            statusState.value = "GOOGLE AUTHORIZATION CANCELLED"
            connectedState.value = false
            connected = false
            return false
        }
        return runCatching {
            val result = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data)
            check(!result.hasResolution()) { "Google authorization did not complete." }
            accept(result.accessToken, result.grantedScopes)
            connectedState.value
        }.getOrElse { error ->
            token = null
            scopes = emptySet()
            tokenExpiresAtMillis = 0L
            connectedState.value = false
            connected = false
            statusState.value = "GOOGLE AUTHORIZATION FAILED: ${error.message ?: "Unknown error"}"
            false
        }
    }

    fun disconnectLocalSession() {
        token = null
        scopes = emptySet()
        tokenExpiresAtMillis = 0L
        check(preferences.edit().remove(KEY_GRANTED_SCOPES).commit()) {
            "Could not clear saved YouTube permission scopes."
        }
        connectedState.value = false
        connected = false
        statusState.value = "NOT CONNECTED"
    }

    override suspend fun accessToken(): String? = withContext(Dispatchers.IO) {
        val current = token
        if (!current.isNullOrBlank() && System.currentTimeMillis() < tokenExpiresAtMillis) {
            return@withContext current
        }
        check(scopes.isNotEmpty()) { "Connect your Google/YouTube account in DEADSHOT Security settings first." }
        val result = try {
            Tasks.await(Identity.getAuthorizationClient(appContext).authorize(buildRequest()))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            connected = false
            connectedState.value = false
            statusState.value = "GOOGLE TOKEN REFRESH FAILED: ${error.message ?: "Reconnect YouTube."}"
            throw IllegalStateException("Google could not refresh YouTube authorization. Reconnect from DEADSHOT Security settings.", error)
        }
        if (result.hasResolution()) {
            connected = false
            connectedState.value = false
            statusState.value = "YOUTUBE REAUTHORIZATION REQUIRED"
            throw IllegalStateException("Google needs renewed consent. Open DEADSHOT Security and reconnect YouTube.")
        }
        accept(result.accessToken, result.grantedScopes)
        token?.takeIf(String::isNotBlank)
    }

    override suspend fun grantedScopes(): Set<String> = scopes
    override suspend fun isConnected(): Boolean = scopes.contains(SCOPE_YOUTUBE_READ) && connected

    private fun accept(accessToken: String?, grantedScopes: List<String>?) {
        val granted = grantedScopes.orEmpty().toSet()
        val received = accessToken?.takeIf(String::isNotBlank)
        if (received == null || SCOPE_YOUTUBE_READ !in granted) {
            token = null
            scopes = emptySet()
            check(preferences.edit().remove(KEY_GRANTED_SCOPES).commit()) {
                "Could not clear incomplete YouTube permission scopes."
            }
            tokenExpiresAtMillis = 0L
            connectedState.value = false
            connected = false
            statusState.value = "CONNECTED PERMISSIONS INCOMPLETE — GRANT YOUTUBE READ ACCESS"
            return
        }
        // Persist only granted scope names, never access or refresh tokens. This lets a
        // WorkManager worker reacquire a short-lived access token after process death.
        check(preferences.edit().putStringSet(KEY_GRANTED_SCOPES, granted.toSet()).commit()) {
            "Could not persist granted YouTube permission scope names."
        }
        token = received
        scopes = granted
        tokenExpiresAtMillis = System.currentTimeMillis() + TOKEN_LIFETIME_MILLIS
        connectedState.value = true
        connected = true
        statusState.value = "CONNECTED · ${granted.size} PERMISSIONS GRANTED"
    }

    private fun buildRequest() = AuthorizationRequest.builder()
        .setRequestedScopes(REQUESTED_SCOPES)
        .build()

    private companion object {
        const val SCOPE_YOUTUBE_READ = "https://www.googleapis.com/auth/youtube.readonly"
        private const val KEY_GRANTED_SCOPES = "granted_scope_names"
        const val TOKEN_LIFETIME_MILLIS = 55L * 60L * 1000L
        val REQUESTED_SCOPES = listOf(
            Scope(SCOPE_YOUTUBE_READ),
            Scope("https://www.googleapis.com/auth/youtube.upload"),
            Scope("https://www.googleapis.com/auth/youtube"),
            Scope("https://www.googleapis.com/auth/yt-analytics.readonly")
        )
    }
}
