package app.gubindpi.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleaseUpdaterTest {
    @Test
    fun comparesNumericVersionParts() {
        assertTrue(GitHubReleaseUpdater.isNewerVersion("1.8.10", "1.8.9"))
        assertTrue(GitHubReleaseUpdater.isNewerVersion("1.9.0", "1.8.99"))
        assertTrue(GitHubReleaseUpdater.isNewerVersion("2.0", "1.99.99"))
    }

    @Test
    fun treatsEqualOrOlderVersionsAsCurrent() {
        assertFalse(GitHubReleaseUpdater.isNewerVersion("1.8.6", "1.8.6"))
        assertFalse(GitHubReleaseUpdater.isNewerVersion("1.8.5", "1.8.6"))
    }

    @Test
    fun ignoresDebugSuffixWhenComparing() {
        assertFalse(GitHubReleaseUpdater.isNewerVersion("1.8.6", "1.8.6-debug"))
        assertTrue(GitHubReleaseUpdater.isNewerVersion("1.8.7", "1.8.6-debug"))
    }
}
