package dev.dspaula.ext.features.updater;

import android.os.CancellationSignal;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class GitHubReleaseClientTest {

    @Test
    public void detectsNewerReleasePrefersNonDebugApkAndExtractsSha256() {
        String json = "{"
                + "\"tag_name\": \"v13.6.0.r1110.beef123\","
                + "\"name\": \"Release r1110\","
                + "\"body\": \"Changelog\\nSHA-256: AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA\","
                + "\"prerelease\": false,"
                + "\"draft\": false,"
                + "\"assets\": ["
                + "  {\"name\": \"shizuku-debug.apk\", \"browser_download_url\": \"https://example.com/debug.apk\", \"size\": 100},"
                + "  {\"name\": \"shizuku-release.apk\", \"browser_download_url\": \"https://example.com/release.apk\", \"size\": 200}"
                + "]"
                + "}";

        GitHubReleaseClient client = new GitHubReleaseClient(
                (url, signal) -> new GitHubReleaseClient.HttpResponse(200, json),
                new DiagnosticLog());

        GitHubReleaseClient.CheckResult result = client.checkLatest(
                "fernando/Shizuku_Molules",
                "13.6.0.r1100.d950de53",
                false,
                new CancellationSignal());

        assertTrue(result.isSuccess());
        assertTrue(result.isUpdateAvailable());
        assertNotNull(result.getRelease());
        assertEquals("shizuku-release.apk", result.getRelease().getApkName());
        assertEquals(
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                result.getRelease().getSha256Hex());
    }

    @Test
    public void reportsUpToDateAndRejectsInvalidSlug() {
        String json = "{"
                + "\"tag_name\": \"v13.6.0.r1100.d950de53\","
                + "\"assets\": [{\"name\": \"app.apk\", \"browser_download_url\": \"https://example.com/app.apk\", \"size\": 100}]"
                + "}";

        GitHubReleaseClient client = new GitHubReleaseClient(
                (url, signal) -> new GitHubReleaseClient.HttpResponse(200, json),
                null);

        GitHubReleaseClient.CheckResult upToDate = client.checkLatest(
                "fernando/Shizuku_Molules",
                "13.6.0.r1100.d950de53",
                false,
                new CancellationSignal());
        assertTrue(upToDate.isSuccess());
        assertFalse(upToDate.isUpdateAvailable());

        GitHubReleaseClient.CheckResult invalid = client.checkLatest(
                "not-a-slug",
                "13.6.0",
                false,
                new CancellationSignal());
        assertFalse(invalid.isSuccess());
        assertEquals("INVALID_REPOSITORY", invalid.getErrorCode());
    }
}
