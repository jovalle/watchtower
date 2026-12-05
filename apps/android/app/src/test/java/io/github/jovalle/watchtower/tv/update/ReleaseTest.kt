package io.github.jovalle.watchtower.tv.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ReleaseTest {
    @Test
    fun offersOnlyNewerStableTvReleasesWithBothAssets() {
        assertEquals(TvRelease("v1.10.0", 1_010_000), release(1_009_999))
        assertNull(release(1_010_000))
        assertNull(release(1_011_000))
        assertNull(release(1, tag = "v1.10.0-beta.1"))
        assertThrows(java.io.IOException::class.java) {
            release(1, checksum = "watchtower-remote-startup.apk.sha256")
        }
    }

    private fun release(installed: Int, tag: String = "v1.10.0", checksum: String = "watchtower-tv.apk.sha256") =
        findTvRelease(
            """{"tag_name":"$tag","draft":false,"prerelease":false,"assets":[{"name":"watchtower-tv.apk"},{"name":"$checksum"}]}""",
            installed,
        )
}
