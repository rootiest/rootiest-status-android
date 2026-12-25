package dev.rootiest.status.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

// Signing in, as rootiest-hub's /app/login expects (its docs/README.md, "The Android app"): the app keeps a random proof,
// sends the proof's SHA-256 as the challenge, gets back a token bound to it, and sends both with every request.

data class Credentials(val token: String, val proof: String)

private val base64Url = Base64.getUrlEncoder().withoutPadding()

// 32 random bytes: 43 base64url characters.
fun newProof(): String = base64Url.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))

fun challengeOf(proof: String): String =
    base64Url.encodeToString(MessageDigest.getInstance("SHA-256").digest(proof.toByteArray()))

// What the app reads from a token: who it names and when it runs out. The hub signs the token, so the app only reads
// it; tampering with it just makes the hub ignore it. On the support desk, guest is a sign-in from a link mailed to email
// (no RootiestID); the status page's tokens carry neither. picture is the person's profile picture on RootiestID, from
// the status page's tokens, or "" when they have none. staff is whether the status page signed them in as staff.
data class TokenInfo(
    val name: String,
    val expiresAt: Long,
    val challenge: String,
    val email: String = "",
    val guest: Boolean = false,
    val picture: String = "",
    val staff: Boolean = false,
)

// RootiestID, where people sign in: their account page and profile pictures are there.
const val ROOTIESTID_URL = "https://auth.rootiest.dev"
const val ROOTIESTID_ACCOUNT_URL = "$ROOTIESTID_URL/settings/account"

@Serializable
private data class Envelope(val e: Long, val v: Visitor)

@Serializable
private data class Visitor(val Name: String = "", val Challenge: String = "", val Email: String = "", val Guest: Boolean = false, val Picture: String = "", val Admin: Boolean = false)

private val json = Json { ignoreUnknownKeys = true }

fun tokenInfo(token: String): TokenInfo? = runCatching {
    val body = String(Base64.getUrlDecoder().decode(token.substringBefore('.')))
    val env = json.decodeFromString<Envelope>(body)
    TokenInfo(env.v.Name, env.e, env.v.Challenge, env.v.Email, env.v.Guest, rootiestIdPicture(env.v.Picture), env.v.Admin)
}.getOrNull()

// A picture address only if it is on RootiestID itself, as the hub's own check: the app loads nothing from anywhere else.
private fun rootiestIdPicture(address: String): String = if (address.startsWith("$ROOTIESTID_URL/")) address else ""

// Whether a token answers the sign-in started with this proof. Any app can open dev.rootiest.status:/signed-in, so a
// token for some other sign-in must not replace this one.
fun tokenMatches(token: String, proof: String): Boolean = tokenInfo(token)?.challenge == challengeOf(proof)

// Whether an answer to this sign-in shows that the hub no longer counts it. The hub never refuses such a token (after its signout-all, say): it
// answers as it answers the public, and does not say so. So staff who are not answered as staff are signed out, and so is anyone who no
// longer gets the Servers section this sign-in got them before (hadServers). For someone who never got more than the public does, no answer tells.
fun TokenInfo.refusedBy(answer: StatusView, hadServers: Boolean): Boolean =
    if (staff) answer.Admin == false else hadServers && answer.ShowServers == false

// The sign-in kept in the app's private storage. The pending proof is saved before the browser opens, so a sign-in
// still completes if Android stops the app meanwhile. The status page and the support desk each have their own (forStatus,
// forSupport): they are separate RootiestID clients with separate keys, so neither's token works on the other.
class AuthStore(context: Context, prefsName: String = "auth", private val baseUrl: String = STATUS_URL) {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    companion object {
        const val STATUS_URL = "https://status.rootiest.dev"
        const val SUPPORT_URL = "https://support.rootiest.dev"

        fun forStatus(context: Context) = AuthStore(context)

        // rootiest-hub's support desk: /app/login there returns to dev.rootiest.status:/support-signed-in
        fun forSupport(context: Context) = AuthStore(context, "support-auth", SUPPORT_URL)
    }

    // The address to open: starts a sign-in with a new proof.
    fun start(): String {
        val proof = newProof()
        prefs.edit { putString("pending", proof) }
        return "$baseUrl/app/login?challenge=${challengeOf(proof)}"
    }

    // Keeps the token the hub sent back; false when no sign-in was waiting for it or it answers another one (the
    // pending sign-in then stays open for the real token).
    fun complete(token: String): Boolean {
        val proof = prefs.getString("pending", null) ?: return false
        if (!tokenMatches(token, proof)) return false
        keep(token, proof)
        return true
    }

    // A new sign-in in place of the one kept, with nothing yet known of how the hub answers it.
    private fun keep(token: String, proof: String) =
        prefs.edit { clear().putString("token", token).putString("proof", proof) }

    // Keeps a token the desk gave for a link from an email (rootiest-hub's /api/guest/confirm and /api/guest/open), asked for with this
    // proof's challenge. It replaces whatever sign-in was kept, as opening the link in a browser would.
    fun adopt(token: String, proof: String): Boolean {
        if (!tokenMatches(token, proof)) return false
        keep(token, proof)
        return true
    }

    // The sign-in to send, or null when signed out or expired. One the hub stopped counting (answered) is still sent: each of its hosts keeps its own
    // record of who it signed out, so another may count it.
    fun credentials(nowSeconds: Long = System.currentTimeMillis() / 1000): Credentials? {
        val token = prefs.getString("token", null) ?: return null
        val proof = prefs.getString("proof", null) ?: return null
        val info = tokenInfo(token) ?: return null
        return if (info.expiresAt > nowSeconds) Credentials(token, proof) else null
    }

    fun signedInAs(): String? = whoAmI()?.name

    // The signed-in person's profile picture, or null when they have none or are signed out.
    fun picture(): String? = whoAmI()?.picture?.ifEmpty { null }

    // Who the kept sign-in names, or null when signed out or expired, or when the hub stopped counting it.
    fun whoAmI(): TokenInfo? = credentials()?.takeIf { !refused }?.let { tokenInfo(it.token) }

    private val refused get() = prefs.getBoolean("refused", false)

    // Notes what the status page's answer to a request sent with this sign-in says about it (refusedBy), and returns the name of the person the answer is for,
    // or null when it is the public's.
    fun answered(sent: Credentials?, answer: StatusView): String? {
        val info = sent?.let { tokenInfo(it.token) } ?: return null
        val kept = prefs.getString("token", null) == sent.token // not signed out or in again since it was sent
        val refused = info.refusedBy(answer, hadServers = kept && prefs.getBoolean("had-servers", false))
        if (kept) prefs.edit {
            putBoolean("refused", refused)
            if (answer.ShowServers == true) putBoolean("had-servers", true)
        }
        return if (refused) null else info.name
    }

    // Whether the sign-in is over though the person did not end it: it expired, or the hub stopped counting it. Never for someone who has not signed in, or who
    // signed out (nothing is kept then).
    fun ended(nowSeconds: Long = System.currentTimeMillis() / 1000): Boolean {
        val info = prefs.getString("token", null)?.let(::tokenInfo) ?: return false
        return info.expiresAt <= nowSeconds || refused
    }

    // Whether the person has been told that it ended (Notifier.signInEnded). Forgotten with the next sign-in, so each end is told once.
    var endTold: Boolean
        get() = prefs.getBoolean("end-told", false)
        set(value) = prefs.edit { putBoolean("end-told", value) }

    fun signOut() {
        prefs.edit { clear() }
    }
}
