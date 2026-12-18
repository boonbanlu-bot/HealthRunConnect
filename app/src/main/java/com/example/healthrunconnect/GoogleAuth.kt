package com.example.healthrunconnect

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

/** ข้อมูลบัญชี Google ที่เก็บไว้ในเครื่อง (ไม่ส่งไปที่ใด) */
data class GoogleAccount(val id: String, val name: String, val email: String)

sealed interface SignInResult {
    data class Success(val account: GoogleAccount) : SignInResult
    data object Cancelled : SignInResult
    data class Failure(val message: String) : SignInResult
}

/**
 * Login ด้วย Google ผ่าน Credential Manager
 * ต้องตั้งค่า GOOGLE_WEB_CLIENT_ID (OAuth client ชนิด "Web application") ดูขั้นตอนใน README
 */
class GoogleAuth(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("google_account", Context.MODE_PRIVATE)

    val isConfigured: Boolean get() = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    fun savedAccount(): GoogleAccount? {
        val id = prefs.getString(KEY_ID, null) ?: return null
        return GoogleAccount(
            id = id,
            name = prefs.getString(KEY_NAME, "").orEmpty(),
            email = prefs.getString(KEY_EMAIL, "").orEmpty()
        )
    }

    /** activityContext ต้องเป็น Activity เพื่อให้แสดงหน้าต่างเลือกบัญชีได้ */
    suspend fun signIn(activityContext: Context): SignInResult {
        if (!isConfigured) {
            return SignInResult.Failure("ยังไม่ได้ตั้งค่า GOOGLE_WEB_CLIENT_ID (ดู README)")
        }
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(
                GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build()
            )
            .build()
        return try {
            val result = CredentialManager.create(activityContext).getCredential(activityContext, request)
            val cred = result.credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val g = GoogleIdTokenCredential.createFrom(cred.data)
                val account = GoogleAccount(
                    id = g.id,
                    name = g.displayName ?: g.id,
                    email = g.id
                )
                prefs.edit()
                    .putString(KEY_ID, account.id)
                    .putString(KEY_NAME, account.name)
                    .putString(KEY_EMAIL, account.email)
                    .apply()
                SignInResult.Success(account)
            } else {
                SignInResult.Failure("ได้รับข้อมูลบัญชีในรูปแบบที่ไม่รองรับ")
            }
        } catch (_: GetCredentialCancellationException) {
            SignInResult.Cancelled
        } catch (_: NoCredentialException) {
            SignInResult.Failure("ไม่พบบัญชี Google บนเครื่อง กรุณาเพิ่มบัญชีใน การตั้งค่า > บัญชี")
        } catch (e: GetCredentialException) {
            SignInResult.Failure(e.localizedMessage ?: "เข้าสู่ระบบไม่สำเร็จ")
        } catch (e: GoogleIdTokenParsingException) {
            SignInResult.Failure(e.localizedMessage ?: "อ่านข้อมูลบัญชีไม่สำเร็จ")
        }
    }

    suspend fun signOut() {
        prefs.edit().clear().apply()
        try {
            CredentialManager.create(appContext).clearCredentialState(ClearCredentialStateRequest())
        } catch (_: Exception) {
            // ล้างสถานะในเครื่องแล้ว ถือว่าออกจากระบบสำเร็จ
        }
    }

    private companion object {
        const val KEY_ID = "id"
        const val KEY_NAME = "name"
        const val KEY_EMAIL = "email"
    }
}
