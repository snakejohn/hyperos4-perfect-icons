package com.hyperos4.perfecticons

import com.hyperos4.perfecticons.data.model.BuildConfigState
import com.hyperos4.perfecticons.data.model.MirrorPreset
import com.hyperos4.perfecticons.data.network.GitBlobVerifier
import com.hyperos4.perfecticons.data.network.GitHubEndpointResolver
import com.hyperos4.perfecticons.data.network.RepositoryPathRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GitBlobVerifierTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `computeBlobSha matches canonical git hash-object output`() {
        // printf "hello\n" | git hash-object --stdin -> ce013625030ba8dba906f756967f9e9ca394464a
        val payload = "hello\n".toByteArray(Charsets.UTF_8)
        val expectedSha = "ce013625030ba8dba906f756967f9e9ca394464a"

        assertEquals(expectedSha, GitBlobVerifier.computeBlobSha(payload))
        assertTrue(GitBlobVerifier.verify(payload, expectedSha, expectedSize = 6L))
        assertFalse(GitBlobVerifier.verify(payload, expectedSha, expectedSize = 5L))
        assertFalse(GitBlobVerifier.verify("hello".toByteArray(Charsets.UTF_8), expectedSha))

        val file = File(tempFolder.root, "blob.bin").apply { writeBytes(payload) }
        assertTrue(GitBlobVerifier.verify(file, expectedSha, expectedSize = 6L))
    }

    @Test
    fun `endpoint resolver formats jsdelivr and proxy urls without leaking github token`() {
        val secretToken = "ghp_secret_test_token_123"
        val directCfg = BuildConfigState(
            githubToken = secretToken,
            mirrorPreset = MirrorPreset.DIRECT,
        )
        val directResolver = GitHubEndpointResolver(directCfg)
        val officialApiUrl = directResolver.apiUrl("commits/main")
        assertEquals(secretToken, directResolver.authTokenForUrl(officialApiUrl))

        val mirrorCfg = BuildConfigState(
            githubToken = secretToken,
            mirrorPreset = MirrorPreset.GH_PROXY_COM,
        )
        val mirrorResolver = GitHubEndpointResolver(mirrorCfg)
        val proxiedApiUrl = mirrorResolver.apiUrl("commits/main")
        assertTrue(proxiedApiUrl.startsWith("https://gh-proxy.com/https://api.github.com/"))
        assertNull("Token must NEVER be sent to third-party mirror", mirrorResolver.authTokenForUrl(proxiedApiUrl))

        val jsdCfg = BuildConfigState(
            githubToken = secretToken,
            mirrorPreset = MirrorPreset.JSDELIVR_FASTLY,
        )
        val jsdResolver = GitHubEndpointResolver(jsdCfg)
        val rawUrl = jsdResolver.rawFileUrl("abc1234", "themes/HyperOS4/icons/android.png")
        assertEquals(
            "https://fastly.jsdelivr.net/gh/pzcn/Perfect-Icons-Completion-Project@abc1234/themes/HyperOS4/icons/android.png",
            rawUrl,
        )
        assertNull(jsdResolver.authTokenForUrl(rawUrl))
    }

    @Test
    fun `repository path rules enforce HyperOS4 prefixes and reject path traversal`() {
        assertTrue(RepositoryPathRules.isValidRepoPath("themes/HyperOS4/icons/com.android.camera.png"))
        assertFalse(RepositoryPathRules.isValidRepoPath("../etc/passwd"))
        assertFalse(RepositoryPathRules.isValidRepoPath("icons/..\\evil.png"))
        assertFalse(RepositoryPathRules.isValidRepoPath("/leading/slash.png"))

        val prefixes = RepositoryPathRules.requiredPrefixes("HyperOS4")
        assertTrue(RepositoryPathRules.matchesAnyPrefix("icons/com.tencent.mm/0.png", prefixes))
        assertTrue(RepositoryPathRules.matchesAnyPrefix("themes/HyperOS4/icons/android.png", prefixes))
        assertTrue(RepositoryPathRules.matchesAnyPrefix("themes/common/layer_animating_icons/com.android.deskclock/config.xml", prefixes))
        assertTrue(RepositoryPathRules.matchesAnyPrefix("addition/mtz/description.xml", prefixes))
        assertFalse(RepositoryPathRules.matchesAnyPrefix("themes/flyme10/icons/android.png", prefixes))
        assertFalse(RepositoryPathRules.matchesAnyPrefix("themes/Hyper/layer_animating_icons/com.android.settings/config.xml", prefixes))

        val backportPrefixes = RepositoryPathRules.requiredPrefixes(
            repoThemeId = "HyperOS4",
            restoreClassicSystemDynamicIcons = true,
        )
        assertTrue(RepositoryPathRules.matchesAnyPrefix("themes/Hyper/layer_animating_icons/com.android.settings/config.xml", backportPrefixes))
        assertFalse(
            "Classic backport must NOT pull HyperOS 1 static icons",
            RepositoryPathRules.matchesAnyPrefix("themes/Hyper/icons/com.android.settings.png", backportPrefixes),
        )
    }
}
