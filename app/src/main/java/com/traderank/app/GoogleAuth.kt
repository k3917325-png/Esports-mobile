package com.traderank.app

import android.app.Activity
import android.os.CancellationSignal
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialOption
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/** Native "Continue with Google": gets a Google ID token and hands it to the web page (Firebase signs in with it). */
class GoogleAuth(private val act: Activity, private val web: WebView) {

    companion object {
        // Web client ID of the TradeRank Firebase project (public value)
        const val WEB_CLIENT_ID = "967513327255-rco5b1574sseloafca3b9q5fdjdv2icp.apps.googleusercontent.com"
    }

    @JavascriptInterface
    fun signIn() {
        act.runOnUiThread {
            try {
                val cm = CredentialManager.create(act)
                val opt: CredentialOption = GetSignInWithGoogleOption.Builder(WEB_CLIENT_ID).build()
                val req = GetCredentialRequest.Builder().addCredentialOption(opt).build()
                cm.getCredentialAsync(act, req, CancellationSignal(), act.mainExecutor,
                    object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                        override fun onResult(result: GetCredentialResponse) {
                            val c = result.credential
                            if (c is CustomCredential && c.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                                try { done(GoogleIdTokenCredential.createFrom(c.data).idToken, "") }
                                catch (e: Exception) { done("", "Google sign-in failed. Please try again.") }
                            } else done("", "Google sign-in failed. Please try again.")
                        }
                        override fun onError(e: GetCredentialException) {
                            if (e is GetCredentialCancellationException) done("", "cancelled")
                            else done("", "Google sign-in is unavailable on this device right now. Please use email.")
                        }
                    })
            } catch (e: Exception) { done("", "Google sign-in is unavailable on this device right now. Please use email.") }
        }
    }

    private fun q(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'"
    private fun done(token: String, err: String) {
        web.post { web.evaluateJavascript("window.__gDone&&window.__gDone(${q(token)},${q(err)})", null) }
    }
}
