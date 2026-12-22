package dev.rootiest.status

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import dev.rootiest.status.data.AuthStore
import dev.rootiest.status.data.Credentials
import dev.rootiest.status.data.StatusView
import dev.rootiest.status.data.WatchSignIn
import dev.rootiest.status.data.WatchSnapshot
import kotlinx.coroutines.tasks.await

// Hands a new snapshot to the watch app over the Wearable Data Layer (rootiest-status's :wear), with the status page's sign-in
// so the watch's own fetch gets the same view while the phone is away. With no watch the items just stay on the phone; with no
// Google Play services there is no Data Layer and nothing is sent.
object Watch {
    suspend fun send(context: Context, view: StatusView) {
        val request = PutDataMapRequest.create(WatchSnapshot.PATH)
            .apply { dataMap.putString(WatchSnapshot.KEY, WatchSnapshot.encode(view)) }
            .asPutDataRequest()
            .setUrgent() // a change of status should reach the watch now, not at the next sync
        runCatching { Wearable.getDataClient(context).putDataItem(request).await() }
            .onFailure { Log.w("Watch", "snapshot not sent: ${it.message}") }
        sendSignIn(context, AuthStore.forStatus(context).credentials())
    }

    // The sign-in for the watch to keep, or null to take it away (signed out or expired). The Data Layer syncs only a changed
    // item, so sending the same sign-in after every fetch costs nothing.
    suspend fun sendSignIn(context: Context, credentials: Credentials?) {
        val client = Wearable.getDataClient(context)
        runCatching {
            if (credentials == null) {
                // no host: the item on every node
                client.deleteDataItems(Uri.Builder().scheme(PutDataRequest.WEAR_URI_SCHEME).path(WatchSignIn.PATH).build()).await()
            } else {
                val request = PutDataMapRequest.create(WatchSignIn.PATH)
                    .apply {
                        dataMap.putString(WatchSignIn.TOKEN, credentials.token)
                        dataMap.putString(WatchSignIn.PROOF, credentials.proof)
                    }
                    .asPutDataRequest()
                    .setUrgent()
                client.putDataItem(request).await()
            }
        }.onFailure { Log.w("Watch", "sign-in not sent: ${it.message}") }
    }
}
