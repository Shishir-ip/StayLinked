package com.shishir.staylinked.auth

import android.app.Activity
import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.FirebaseUser
import com.shishir.staylinked.R
import com.shishir.staylinked.data.Repo
import kotlinx.coroutines.tasks.await

class AuthManager(private val ctx: Context) {

    val currentUser: FirebaseUser? get() = FirebaseAuth.getInstance().currentUser

    suspend fun googleSignIn(activity: Activity): FirebaseUser {
        val cm = CredentialManager.create(ctx)
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(ctx.getString(R.string.default_web_client_id))
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val result = cm.getCredential(activity, request)
        val cred = result.credential
        if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
            val user = Repo.auth.signInWithCredential(firebaseCred).await().user
                ?: throw IllegalStateException("Sign-in failed")
            Repo.ensureUser(user.uid, user.email, user.displayName)
            return user
        }
        throw IllegalStateException("Unexpected credential type")
    }

    suspend fun emailLogin(email: String, password: String): FirebaseUser {
        val user = Repo.auth.signInWithEmailAndPassword(email.trim(), password).await().user
            ?: throw IllegalStateException("Sign-in failed")
        Repo.ensureUser(user.uid, user.email, user.displayName)
        return user
    }

    suspend fun register(name: String, email: String, password: String): FirebaseUser {
        val user = Repo.auth.createUserWithEmailAndPassword(email.trim(), password).await().user
            ?: throw IllegalStateException("Registration failed")
        user.updateProfile(
            com.google.firebase.auth.UserProfileChangeRequest.Builder().setDisplayName(name).build()
        ).await()
        Repo.ensureUser(user.uid, user.email, name)
        return user
    }

    suspend fun resetPassword(email: String) {
        Repo.auth.sendPasswordResetEmail(email.trim()).await()
    }

    fun signOut() {
        Repo.auth.signOut()
    }
}