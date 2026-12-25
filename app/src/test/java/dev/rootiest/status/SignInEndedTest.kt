package dev.rootiest.status

import android.content.Context
import dev.rootiest.status.data.AuthStore
import dev.rootiest.status.data.Credentials
import dev.rootiest.status.data.StatusView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

// How the kept sign-in ends: by itself, or because the hub stopped counting it, but never by the person's own choice.
@RunWith(RobolectricTestRunner::class)
class SignInEndedTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val auth = AuthStore.forStatus(context)
    private val now = System.currentTimeMillis() / 1000

    private fun answer(staff: Boolean?, servers: Boolean? = staff) = StatusView(Now = "x", Level = "ok", Headline = "h", Admin = staff, ShowServers = servers)

    @Test
    fun neverSignedInIsNotEnded() {
        assertFalse(auth.ended())
        assertNull(auth.answered(null, answer(staff = false)))
        assertFalse(auth.ended())
        auth.start() // a sign-in begun and given up
        assertFalse(auth.ended())
    }

    @Test
    fun oneThatRanOutIsEnded() {
        signIn(auth, expires = now + 60)
        assertFalse(auth.ended(now))
        assertTrue(auth.ended(now + 60))
    }

    @Test
    fun staffAnsweredAsThePublicAreSignedOutUntilAHostCountsThem() {
        val sent = signIn(auth)
        assertEquals("Chris", auth.answered(sent, answer(staff = true)))
        assertFalse(auth.ended())

        assertNull(auth.answered(sent, answer(staff = false)))
        assertTrue(auth.ended())
        assertNull(auth.signedInAs()) // so the account menu offers Sign in
        assertNotNull(auth.credentials()) // still sent: the other host may count it

        assertEquals("Chris", auth.answered(sent, answer(staff = true)))
        assertFalse(auth.ended())
        assertEquals("Chris", auth.signedInAs())
    }

    @Test
    fun someoneWhoHadTheServersIsSignedOutWhenTheyAreGone() {
        val sent = signIn(auth, staff = false)
        assertEquals("Chris", auth.answered(sent, answer(staff = false, servers = false))) // not a sign of anything yet
        auth.answered(sent, answer(staff = false, servers = true))
        assertNull(auth.answered(sent, answer(staff = false, servers = false)))
        assertTrue(auth.ended())
    }

    @Test
    fun anAnswerToAnEarlierSignInSaysNothingOfThisOne() {
        val first = signIn(auth)
        val second = signIn(auth)
        assertNull(auth.answered(first, answer(staff = false)))
        assertFalse(auth.ended())
        assertEquals(second, auth.credentials())
    }

    @Test
    fun signingOutIsNotAnEnd() {
        val sent = signIn(auth)
        auth.answered(sent, answer(staff = false))
        auth.signOut()
        assertFalse(auth.ended())
        assertNull(auth.answered(sent, answer(staff = false))) // the answer came after
        assertFalse(auth.ended())
    }

    @Test
    fun signingInAgainStartsOver() {
        val sent = signIn(auth)
        auth.answered(sent, answer(staff = false))
        auth.endTold = true
        val again = signIn(auth)
        assertFalse(auth.ended())
        assertFalse(auth.endTold)
        assertEquals("Chris", auth.answered(again, answer(staff = true)))
    }
}

// Signs in as the hub would answer. What it returns is what the app then sends.
internal fun signIn(auth: AuthStore, staff: Boolean = true, expires: Long = 4_000_000_000): Credentials {
    assertTrue(auth.complete(tokenFor(auth.start(), staff, expires)))
    return auth.credentials(nowSeconds = 0)!!
}

// The token the hub sends back for a sign-in begun at this address: bound to the proof the app has just made.
internal fun tokenFor(signInUrl: String, staff: Boolean = true, expires: Long = 4_000_000_000): String {
    val body = """{"e":$expires,"v":{"At":1,"Name":"Chris","Admin":$staff,"Challenge":"${signInUrl.substringAfter("challenge=")}"}}"""
    return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(body.toByteArray()) + ".sig"
}
