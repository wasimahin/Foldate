// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleasesTest {
    @Test
    fun versionsCompareLikeSemver() {
        assertTrue(Releases.compare("0.4.0", "0.3.0") > 0)
        assertTrue(Releases.compare("v0.10.0", "0.9.9") > 0)
        assertTrue(Releases.compare("1.0.0", "1.0.0-beta.2") > 0)
        assertTrue(Releases.compare("1.0.0-beta.10", "1.0.0-beta.2") > 0)
        assertTrue(Releases.compare("1.0.0-beta.1", "1.0.0-alpha.9") > 0)
        assertTrue(Releases.compare("0.4.0-lab", "0.4.0") < 0)
        // A small release after a beta, and the beta after that.
        assertTrue(Releases.compare("0.5.0-beta.5.1", "0.5.0-beta.4") > 0)
        assertTrue(Releases.compare("0.5.0-beta.5.1", "0.5.0-beta.5") > 0)
        assertTrue(Releases.compare("0.5.0-beta.6", "0.5.0-beta.5.1") > 0)
        assertEquals(0, Releases.compare("v1.2.3", "1.2.3+build.7"))
        assertEquals(0, Releases.compare("1.2", "1.2.0"))
    }

    private fun release(tag: String, pre: Boolean = false, draft: Boolean = false, apk: String? = "Foldate-${tag.removePrefix("v")}.apk") = """
        {"tag_name":"$tag","name":"Foldate $tag","body":"Notes for $tag","draft":$draft,"prerelease":$pre,
         "html_url":"https://github.com/o/r/releases/tag/$tag",
         "assets":[
           {"name":"SHA256SUMS.txt","browser_download_url":"https://x/sums","size":100},
           ${if (apk == null) "" else """{"name":"$apk","browser_download_url":"https://x/$apk","size":2600000,"digest":"sha256:ABCDEF"}"""}
         ]}
    """.trimIndent().let { if (apk == null) it.replace(",\n   ]", "]").replace("},\n  \n ]", "}]") else it }

    private fun list(vararg r: String) = "[" + r.joinToString(",") + "]"

    @Test
    fun picksTheNewestInstallableRelease() {
        val json = list(release("v0.5.0-beta.1", pre = true), release("v0.4.1"), release("v0.4.0"), release("v0.6.0", draft = true))
        val stable = Releases.pickUpdate(json, installed = "0.4.0", includeBeta = false)!!
        assertEquals("0.4.1", stable.version)
        assertEquals("Foldate-0.4.1.apk", stable.apkName)
        assertEquals("abcdef", stable.sha256)

        val beta = Releases.pickUpdate(json, installed = "0.4.0", includeBeta = true)!!
        assertEquals("0.5.0-beta.1", beta.version)
        assertTrue(beta.prerelease)
    }

    @Test
    fun offersNothingWhenUpToDateOrNoApk() {
        val json = list(release("v0.4.0"), release("v0.3.0"))
        assertNull(Releases.pickUpdate(json, installed = "0.4.0", includeBeta = true))
        assertNull(Releases.pickUpdate(list(release("v0.9.0", apk = null)), installed = "0.4.0", includeBeta = true))
        // The bridge test build is never offered.
        assertNull(Releases.pickUpdate(list(release("v0.9.0", apk = "Foldate-0.9.0-bridge.apk")), installed = "0.4.0", includeBeta = true))
    }

    @Test
    fun aLabBuildUpdatesToTheRelease() {
        val r = Releases.pickUpdate(list(release("v0.4.0")), installed = "0.4.0-lab", includeBeta = false)
        assertEquals("0.4.0", r?.version)
    }

    @Test
    fun onlyGitHubOverHttpsIsTrusted() {
        assertTrue(Releases.trusted("https://api.github.com/repos/wasimahin/Foldate/releases?per_page=20"))
        assertTrue(Releases.trusted("https://github.com/wasimahin/Foldate/releases/download/v0.4.0/foldate.apk"))
        assertTrue(Releases.trusted("https://objects.githubusercontent.com/some/asset"))
        assertFalse(Releases.trusted("http://github.com/wasimahin/Foldate/releases/download/v0.4.0/foldate.apk"))
        assertFalse(Releases.trusted("https://github.com.evil.example/foldate.apk"))
        assertFalse(Releases.trusted("https://evilgithub.com/foldate.apk"))
        assertFalse(Releases.trusted("not a url"))
    }

    @Test
    fun aFoundReleaseIsRememberedWhole() {
        val json = """[{"tag_name":"v0.6.0","name":"Foldate 0.6.0","body":"New \"things\"","published_at":"2026-12-22T21:00:00Z",
            "html_url":"https://github.com/o/r/releases/tag/v0.6.0","assets":[
            {"name":"Foldate-0.6.0.apk","browser_download_url":"https://github.com/o/r/a.apk","size":7,"digest":"sha256:ABCDEF"}]}]"""
        val r = Releases.pickUpdate(json, "0.5.0", includeBeta = false)!!
        assertEquals(java.time.Instant.parse("2026-12-22T21:00:00Z").toEpochMilli(), r.publishedAt)
        assertEquals(r, Releases.restore(Releases.save(r)))
        val unsigned = r.copy(sha256 = null, publishedAt = 0)
        assertEquals(unsigned, Releases.restore(Releases.save(unsigned)))
        assertNull(Releases.restore(null))
        assertNull(Releases.restore("{}"))
        assertNull(Releases.restore("not json"))
    }
}
