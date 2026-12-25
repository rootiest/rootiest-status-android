package dev.rootiest.status.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class AuthTest {
    // The same vector as rootiest-hub's challengeOf: SHA-256 of 43 "p"s, base64url without padding.
    @Test
    fun challengeMatchesTheHub() {
        assertEquals("lu5JzTzx1yIf6O9E1Dz2hEOQE5ZzlWKecRyEPPmGdSw", challengeOf("p".repeat(43)))
    }

    @Test
    fun proofsAre43RandomCharacters() {
        val a = newProof()
        assertEquals(43, a.length)
        assertTrue(a.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertTrue(a != newProof())
    }

    // A token shaped like the hub's session.Seal: base64url({"e":exp,"v":{...}}) + "." + signature.
    private fun token(challenge: String, picture: String = "", staff: Boolean = true): String {
        val body = """{"e":1800000000,"v":{"At":1,"Name":"Rootiest","Admin":$staff,"Picture":"$picture","Challenge":"$challenge"}}"""
        return Base64.getUrlEncoder().withoutPadding().encodeToString(body.toByteArray()) + ".sig"
    }

    @Test
    fun readsNameExpiryAndChallengeFromAToken() {
        assertEquals(TokenInfo("Rootiest", 1800000000, "x", staff = true), tokenInfo(token("x")))
        assertEquals(TokenInfo("Rootiest", 1800000000, "x"), tokenInfo(token("x", staff = false)))
        assertNull(tokenInfo("not a token"))
    }

    @Test
    fun keepsAProfilePictureOnlyFromRootiestId() {
        val own = "https://auth.rootiest.dev/api/users/1/profile-picture.png"
        assertEquals(own, tokenInfo(token("x", own))?.picture)
        assertEquals("", tokenInfo(token("x", "https://elsewhere.example/me.png"))?.picture)
        assertEquals("", tokenInfo(token("x", "https://auth.rootiest.dev.example/me.png"))?.picture)
    }

    private fun answer(staff: Boolean?, servers: Boolean?) = StatusView(Now = "x", Level = "ok", Headline = "h", Admin = staff, ShowServers = servers)

    @Test
    fun staffAnsweredAsThePublicAreSignedOut() {
        val staff = tokenInfo(token("x"))!!
        assertFalse(staff.refusedBy(answer(staff = true, servers = true), hadServers = true))
        assertTrue(staff.refusedBy(answer(staff = false, servers = false), hadServers = false))
        assertTrue(staff.refusedBy(answer(staff = false, servers = true), hadServers = true)) // the public may see the servers
        assertFalse(staff.refusedBy(answer(staff = null, servers = null), hadServers = true)) // a hub that does not say
    }

    @Test
    fun othersAreSignedOutWhenTheServersTheyHadAreGone() {
        val family = tokenInfo(token("x", staff = false))!!
        assertTrue(family.refusedBy(answer(staff = false, servers = false), hadServers = true))
        assertFalse(family.refusedBy(answer(staff = false, servers = true), hadServers = true))
        assertFalse(family.refusedBy(answer(staff = false, servers = false), hadServers = false)) // never had them: it says nothing
        assertFalse(family.refusedBy(answer(staff = null, servers = null), hadServers = true))
    }

    @Test
    fun onlyTheTokenForThisSignInMatches() {
        val proof = newProof()
        assertTrue(tokenMatches(token(challengeOf(proof)), proof))
        assertFalse(tokenMatches(token(challengeOf(newProof())), proof)) // another sign-in's token
        assertFalse(tokenMatches(token(""), proof)) // a token without a challenge
        assertFalse(tokenMatches("not a token", proof))
    }
}
