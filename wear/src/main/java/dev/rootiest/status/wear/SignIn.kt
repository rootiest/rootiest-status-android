package dev.rootiest.status.wear

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import dev.rootiest.status.data.AuthStore
import dev.rootiest.status.data.Credentials
import dev.rootiest.status.data.WatchSignIn
import kotlinx.coroutines.tasks.await

// The phone's status-page sign-in, kept on the watch (data/Watch.kt, WatchSignIn) for WatchFetchWorker's own fetch.
// SnapshotListener saves each one the phone sends and clears it when the phone takes it away; before the first arrives (a new
// install), the Data Layer item the phone left is read once.
object SignIn {
    private fun store(context: Context) = AuthStore.forStatus(context)

    // A pair from the phone. Kept only when the proof matches the token, as the hub would check; anything else leaves the kept
    // sign-in as it was. False when it was not kept.
    fun save(context: Context, token: String?, proof: String?): Boolean {
        if (token.isNullOrEmpty() || proof.isNullOrEmpty()) return false
        return store(context).adopt(token, proof)
    }

    // The phone signed out: the watch's fetch is the public view again.
    fun clear(context: Context) = store(context).signOut()

    // What the watch's fetch sends, or null when it has no sign-in or it has expired.
    fun kept(context: Context): Credentials? = store(context).credentials()

    suspend fun credentials(context: Context): Credentials? = kept(context) ?: fromDataLayer(context)

    private suspend fun fromDataLayer(context: Context): Credentials? = runCatching {
        Wearable.getDataClient(context).dataItems.await().use { items ->
            items.firstOrNull { it.uri.path == WatchSignIn.PATH }?.let { DataMapItem.fromDataItem(it).dataMap }
        }
    }.onFailure { Log.w("SignIn", "no sign-in from the phone: ${it.message}") }.getOrNull()
        ?.let { if (save(context, it.getString(WatchSignIn.TOKEN), it.getString(WatchSignIn.PROOF))) kept(context) else null }
}
