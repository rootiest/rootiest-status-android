package dev.rootiest.status.wear

import android.content.Context
import dev.rootiest.status.data.Credentials
import dev.rootiest.status.data.challengeOf
import dev.rootiest.status.data.newProof
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

// The sign-in the phone hands the watch: kept when its proof matches, ignored otherwise, cleared when the phone signs out.
@RunWith(RobolectricTestRunner::class)
class SignInTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        SignIn.clear(context)
    }

    // A token shaped like the hub's: base64url({"e":exp,"v":{...}}) + "." + signature, bound to the proof's challenge.
    private fun token(proof: String, expires: Long = 4_000_000_000) =
        Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"e":$expires,"v":{"Name":"Rootiest","Challenge":"${challengeOf(proof)}"}}""".toByteArray(),
        ) + ".sig"

    @Test
    fun keepsAMatchingSignIn() {
        val proof = newProof()
        val token = token(proof)
        assertTrue(SignIn.save(context, token, proof))
        assertEquals(Credentials(token, proof), SignIn.kept(context))
    }

    @Test
    fun ignoresAProofThatDoesNotMatchAndKeepsTheOneItHad() {
        val proof = newProof()
        val token = token(proof)
        SignIn.save(context, token, proof)
        assertFalse(SignIn.save(context, token(newProof()), proof))
        assertEquals(Credentials(token, proof), SignIn.kept(context))
    }

    @Test
    fun ignoresAnItemMissingTheTokenOrTheProof() {
        assertFalse(SignIn.save(context, null, newProof()))
        assertFalse(SignIn.save(context, token(newProof()), ""))
        assertNull(SignIn.kept(context))
    }

    @Test
    fun aNewSignInReplacesTheOld() {
        val first = newProof()
        SignIn.save(context, token(first), first)
        val second = newProof()
        val token = token(second)
        assertTrue(SignIn.save(context, token, second))
        assertEquals(Credentials(token, second), SignIn.kept(context))
    }

    @Test
    fun clearsWhenThePhoneSignsOut() {
        val proof = newProof()
        SignIn.save(context, token(proof), proof)
        SignIn.clear(context)
        assertNull(SignIn.kept(context))
    }

    @Test
    fun anExpiredSignInIsNotSent() {
        val proof = newProof()
        assertTrue(SignIn.save(context, token(proof, expires = 1), proof))
        assertNull(SignIn.kept(context))
    }
}
