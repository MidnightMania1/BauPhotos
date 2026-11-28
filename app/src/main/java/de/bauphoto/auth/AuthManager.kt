package de.bauphoto.auth

import android.app.Activity
import android.content.Context
import com.microsoft.identity.client.AcquireTokenSilentParameters
import com.microsoft.identity.client.AuthenticationCallback
import com.microsoft.identity.client.IAccount
import com.microsoft.identity.client.IAuthenticationResult
import com.microsoft.identity.client.IPublicClientApplication
import com.microsoft.identity.client.ISingleAccountPublicClientApplication
import com.microsoft.identity.client.PublicClientApplication
import com.microsoft.identity.client.SignInParameters
import com.microsoft.identity.client.exception.MsalException
import com.microsoft.identity.client.exception.MsalUiRequiredException
import de.bauphoto.R
import de.bauphoto.graph.GraphPermanentError
import de.bauphoto.graph.TokenProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val RELOGIN = "Bitte in den Einstellungen neu anmelden"

data class SignedInAccount(val username: String, val displayName: String)

/** Microsoft sign-in (personal accounts) via MSAL; provides Graph access tokens. */
class AuthManager(private val context: Context) : TokenProvider {
    // offline_access/openid/profile are added by MSAL itself.
    private val scopes = listOf("Files.ReadWrite.All", "User.Read")

    private val _account = MutableStateFlow<SignedInAccount?>(null)
    val account: StateFlow<SignedInAccount?> = _account

    private val _error = MutableStateFlow<String?>(null)
    /** Set when MSAL cannot be initialised (e.g. auth_config.json not filled in) or sign-in fails. */
    val error: StateFlow<String?> = _error

    private val lock = Mutex()
    private var app: ISingleAccountPublicClientApplication? = null

    private suspend fun app(): ISingleAccountPublicClientApplication = lock.withLock {
        app ?: suspendCancellableCoroutine { cont ->
            PublicClientApplication.createSingleAccountPublicClientApplication(
                context, R.raw.auth_config,
                object : IPublicClientApplication.ISingleAccountApplicationCreatedListener {
                    override fun onCreated(application: ISingleAccountPublicClientApplication) = cont.resume(application)
                    override fun onError(exception: MsalException) = cont.resumeWithException(exception)
                },
            )
        }.also { app = it }
    }

    private fun IAccount.toSignedIn() = SignedInAccount(
        username = username,
        displayName = (claims?.get("name") as? String)?.takeIf { it.isNotBlank() } ?: username.substringBefore('@'),
    )

    /** Loads the cached account (call at start). */
    suspend fun refresh() {
        try {
            val acct = withContext(Dispatchers.IO) { app().currentAccount.currentAccount }
            _account.value = acct?.toSignedIn()
            _error.value = null
        } catch (e: Exception) {
            _error.value = "Anmeldung nicht eingerichtet: ${e.message}"
        }
    }

    suspend fun signIn(activity: Activity) {
        val a = try { app() } catch (e: Exception) {
            _error.value = "Anmeldung nicht eingerichtet: ${e.message}"; return
        }
        val result = suspendCancellableCoroutine<IAuthenticationResult?> { cont ->
            a.signIn(
                SignInParameters.builder().withActivity(activity).withScopes(scopes)
                    .withCallback(object : AuthenticationCallback {
                        override fun onSuccess(r: IAuthenticationResult) = cont.resume(r)
                        override fun onError(e: MsalException) { _error.value = "Anmeldung fehlgeschlagen: ${e.message}"; cont.resume(null) }
                        override fun onCancel() = cont.resume(null)
                    }).build(),
            )
        }
        if (result != null) { _account.value = result.account.toSignedIn(); _error.value = null }
    }

    suspend fun signOut() {
        withContext(Dispatchers.IO) { runCatching { app().signOut() } }
        _account.value = null
    }

    override suspend fun accessToken(): String = withContext(Dispatchers.IO) {
        val a = app()
        val acct = a.currentAccount.currentAccount ?: throw GraphPermanentError(RELOGIN)
        try {
            a.acquireTokenSilent(
                AcquireTokenSilentParameters.Builder().forAccount(acct).fromAuthority(acct.authority).withScopes(scopes).build(),
            ).accessToken
        } catch (_: MsalUiRequiredException) {
            throw GraphPermanentError(RELOGIN)
        }
    }
}
