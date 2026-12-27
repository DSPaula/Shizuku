package dev.dspaula.ext.features.updater;

import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;

/**
 * Fetches release metadata from GitHub Releases API on explicit user demand.
 */
public final class GitHubReleaseClient {

    private static final String LOG_TAG = "Updater";
    private static final Pattern BODY_SHA256_PATTERN =
            Pattern.compile("(?i)sha-?256\\s*[:=]\\s*([0-9a-f]{64})");

    public interface HttpTransport {
        @NonNull
        HttpResponse get(@NonNull String url, @NonNull CancellationSignal signal) throws IOException;
    }

    public static final class HttpResponse {
        private final int statusCode;
        private final String body;

        public HttpResponse(int statusCode, @NonNull String body) {
            this.statusCode = statusCode;
            this.body = Objects.requireNonNull(body, "body");
        }

        public int getStatusCode() {
            return statusCode;
        }

        @NonNull
        public String getBody() {
            return body;
        }
    }

    public static final class CheckResult {
        private final boolean success;
        private final boolean cancelled;
        private final boolean updateAvailable;
        @Nullable
        private final ReleaseInfo release;
        @Nullable
        private final String errorCode;
        @Nullable
        private final String errorMessage;

        private CheckResult(
                boolean success,
                boolean cancelled,
                boolean updateAvailable,
                @Nullable ReleaseInfo release,
                @Nullable String errorCode,
                @Nullable String errorMessage) {
            this.success = success;
            this.cancelled = cancelled;
            this.updateAvailable = updateAvailable;
            this.release = release;
            this.errorCode = errorCode;
            this.errorMessage = errorMessage;
        }

        public static CheckResult upToDate(@NonNull ReleaseInfo latest) {
            return new CheckResult(true, false, false, latest, null, null);
        }

        public static CheckResult available(@NonNull ReleaseInfo latest) {
            return new CheckResult(true, false, true, latest, null, null);
        }

        public static CheckResult cancelled() {
            return new CheckResult(false, true, false, null, "CANCELLED", "Cancelled");
        }

        public static CheckResult failure(@NonNull String code, @NonNull String message) {
            return new CheckResult(false, false, false, null, code, message);
        }

        public boolean isSuccess() {
            return success;
        }

        public boolean isCancelled() {
            return cancelled;
        }

        public boolean isUpdateAvailable() {
            return updateAvailable;
        }

        @Nullable
        public ReleaseInfo getRelease() {
            return release;
        }

        @Nullable
        public String getErrorCode() {
            return errorCode;
        }

        @Nullable
        public String getErrorMessage() {
            return errorMessage;
        }
    }

    private final HttpTransport transport;
    @Nullable
    private final DiagnosticLog diagnosticLog;

    public GitHubReleaseClient(@Nullable DiagnosticLog diagnosticLog) {
        this(new DefaultHttpTransport(), diagnosticLog);
    }

    public GitHubReleaseClient(
            @NonNull HttpTransport transport,
            @Nullable DiagnosticLog diagnosticLog) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.diagnosticLog = diagnosticLog;
    }

    @NonNull
    public CheckResult checkLatest(
            @NonNull String repositorySlug,
            @NonNull String currentVersionName,
            boolean includePrereleases,
            @NonNull CancellationSignal signal) {
        Objects.requireNonNull(repositorySlug, "repositorySlug");
        Objects.requireNonNull(currentVersionName, "currentVersionName");
        Objects.requireNonNull(signal, "signal");

        String trimmedSlug = repositorySlug.trim();
        if (!SharedPreferencesUpdaterPreferences.isValidRepositorySlug(trimmedSlug)) {
            return CheckResult.failure(
                    "INVALID_REPOSITORY",
                    "Configure a valid GitHub repository (owner/repo) first.");
        }

        String apiUrl = includePrereleases
                ? "https://api.github.com/repos/" + trimmedSlug + "/releases?per_page=10"
                : "https://api.github.com/repos/" + trimmedSlug + "/releases/latest";

        try {
            signal.throwIfCanceled();
            log("Checking updates at " + trimmedSlug + " (prereleases=" + includePrereleases + ")");
            HttpResponse response = transport.get(apiUrl, signal);
            signal.throwIfCanceled();

            if (response.getStatusCode() == 404) {
                return CheckResult.failure(
                        "RELEASE_NOT_FOUND",
                        "No published GitHub release was found for " + trimmedSlug + ".");
            }
            if (response.getStatusCode() < 200 || response.getStatusCode() >= 300) {
                return CheckResult.failure(
                        "HTTP_" + response.getStatusCode(),
                        "GitHub API returned HTTP " + response.getStatusCode() + ".");
            }

            ReleaseInfo latest = includePrereleases
                    ? parseFirstReleaseFromList(response.getBody())
                    : parseReleaseObject(new JSONObject(response.getBody()));

            if (latest == null) {
                return CheckResult.failure(
                        "NO_APK_ASSET",
                        "No APK asset was found in the latest GitHub release.");
            }

            boolean newer = UpdateVersionComparator.isNewer(
                    latest.getTagName(), currentVersionName);
            log("Latest release=" + latest.getTagName()
                    + ", current=" + currentVersionName + ", newer=" + newer);
            return newer ? CheckResult.available(latest) : CheckResult.upToDate(latest);

        } catch (OperationCanceledException cancelled) {
            return CheckResult.cancelled();
        } catch (JSONException jsonEx) {
            log("Invalid release JSON: " + jsonEx.getMessage());
            return CheckResult.failure("INVALID_RESPONSE", "Malformed GitHub release response.");
        } catch (IOException ioEx) {
            if (signal.isCanceled()) {
                return CheckResult.cancelled();
            }
            log("Update check network error: " + ioEx.getMessage());
            return CheckResult.failure(
                    "NETWORK_ERROR",
                    ioEx.getMessage() != null ? ioEx.getMessage() : "Network error");
        }
    }

    @Nullable
    private static ReleaseInfo parseFirstReleaseFromList(String json) throws JSONException {
        JSONArray array = new JSONArray(json);
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj == null || obj.optBoolean("draft", false)) {
                continue;
            }
            ReleaseInfo info = parseReleaseObject(obj);
            if (info != null) {
                return info;
            }
        }
        return null;
    }

    @Nullable
    private static ReleaseInfo parseReleaseObject(JSONObject obj) {
        if (obj.optBoolean("draft", false)) {
            return null;
        }
        String tagName = obj.optString("tag_name", "").trim();
        if (tagName.isEmpty()) {
            return null;
        }
        String name = obj.optString("name", tagName).trim();
        if (name.isEmpty()) {
            name = tagName;
        }
        String body = obj.optString("body", "");
        boolean prerelease = obj.optBoolean("prerelease", false);

        JSONArray assets = obj.optJSONArray("assets");
        if (assets == null || assets.length() == 0) {
            return null;
        }

        JSONObject selectedAsset = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) {
                continue;
            }
            String assetName = asset.optString("name", "");
            String url = asset.optString("browser_download_url", "");
            if (!assetName.toLowerCase(Locale.ROOT).endsWith(".apk") || url.isEmpty()) {
                continue;
            }
            if (selectedAsset == null) {
                selectedAsset = asset;
            } else {
                String currentLower = selectedAsset.optString("name", "").toLowerCase(Locale.ROOT);
                String candidateLower = assetName.toLowerCase(Locale.ROOT);
                // Prefer non-debug release APK when multiple APKs exist.
                if (currentLower.contains("debug") && !candidateLower.contains("debug")) {
                    selectedAsset = asset;
                }
            }
        }

        if (selectedAsset == null) {
            return null;
        }

        String apkName = selectedAsset.optString("name", "update.apk");
        String downloadUrl = selectedAsset.optString("browser_download_url", "");
        long size = selectedAsset.optLong("size", -1L);
        String sha256 = extractSha256(selectedAsset.optString("digest", ""), body);

        return new ReleaseInfo(
                tagName, name, body, prerelease, apkName, downloadUrl, size, sha256);
    }

    @Nullable
    static String extractSha256(@Nullable String assetDigest, @Nullable String body) {
        if (assetDigest != null) {
            String trimmed = assetDigest.trim().toLowerCase(Locale.ROOT);
            if (trimmed.startsWith("sha256:")) {
                trimmed = trimmed.substring(7).trim();
            }
            if (trimmed.matches("^[0-9a-f]{64}$")) {
                return trimmed;
            }
        }
        if (body != null) {
            Matcher matcher = BODY_SHA256_PATTERN.matcher(body);
            if (matcher.find()) {
                return matcher.group(1).toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    private void log(String message) {
        if (diagnosticLog != null) {
            diagnosticLog.log(LOG_TAG, message);
        }
    }

    private static final class DefaultHttpTransport implements HttpTransport {
        @NonNull
        @Override
        public HttpResponse get(@NonNull String url, @NonNull CancellationSignal signal)
                throws IOException {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            CancellationSignal.OnCancelListener cancelListener = conn::disconnect;
            signal.setOnCancelListener(cancelListener);
            try {
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10_000);
                conn.setReadTimeout(15_000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "Shizuku-Modules-Updater");

                int code = conn.getResponseCode();
                InputStream stream = code >= 200 && code < 300
                        ? conn.getInputStream()
                        : conn.getErrorStream();
                String body = readStream(stream);
                return new HttpResponse(code, body);
            } finally {
                signal.setOnCancelListener(null);
                conn.disconnect();
            }
        }

        private static String readStream(@Nullable InputStream stream) throws IOException {
            if (stream == null) {
                return "";
            }
            try (InputStream in = stream;
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int read;
                while ((read = in.read(buf)) != -1) {
                    out.write(buf, 0, read);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        }
    }
}
