package dev.dspaula.ext.features.updater;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;

/**
 * Downloads an update APK into app cache, verifies optional SHA-256 and
 * validates package name + signing certificate against the installed app.
 */
public final class ApkDownloaderAndVerifier {

    private static final String LOG_TAG = "Updater";

    public interface ProgressListener {
        void onProgress(long downloadedBytes, long totalBytes);
    }

    public static final class DownloadResult {
        private final boolean success;
        private final boolean cancelled;
        @Nullable
        private final File apkFile;
        @Nullable
        private final String errorCode;
        @Nullable
        private final String errorMessage;

        private DownloadResult(
                boolean success,
                boolean cancelled,
                @Nullable File apkFile,
                @Nullable String errorCode,
                @Nullable String errorMessage) {
            this.success = success;
            this.cancelled = cancelled;
            this.apkFile = apkFile;
            this.errorCode = errorCode;
            this.errorMessage = errorMessage;
        }

        public static DownloadResult verified(@NonNull File apkFile) {
            return new DownloadResult(true, false, apkFile, null, null);
        }

        public static DownloadResult cancelled() {
            return new DownloadResult(false, true, null, "CANCELLED", "Download cancelled.");
        }

        public static DownloadResult failure(@NonNull String errorCode, @NonNull String errorMessage) {
            return new DownloadResult(false, false, null, errorCode, errorMessage);
        }

        public boolean isSuccess() {
            return success;
        }

        public boolean isCancelled() {
            return cancelled;
        }

        @Nullable
        public File getApkFile() {
            return apkFile;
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

    private final Context context;
    @Nullable
    private final DiagnosticLog diagnosticLog;

    public ApkDownloaderAndVerifier(
            @NonNull Context context,
            @Nullable DiagnosticLog diagnosticLog) {
        this.context = Objects.requireNonNull(context, "context").getApplicationContext();
        this.diagnosticLog = diagnosticLog;
    }

    @NonNull
    public DownloadResult downloadAndVerify(
            @NonNull ReleaseInfo release,
            @NonNull CancellationSignal signal,
            @Nullable ProgressListener progressListener) {
        Objects.requireNonNull(release, "release");
        Objects.requireNonNull(signal, "signal");

        if (!release.getApkDownloadUrl().startsWith("https://")) {
            return DownloadResult.failure(
                    "INSECURE_URL",
                    "Refusing non-HTTPS APK download URL.");
        }

        File updatesDir = new File(context.getCacheDir(), "updates");
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            return DownloadResult.failure("CACHE_ERROR", "Cannot create updates cache directory.");
        }
        String safeName = release.getApkName().replaceAll("[^A-Za-z0-9._-]", "_");
        if (!safeName.endsWith(".apk")) {
            safeName = safeName + ".apk";
        }
        File targetFile = new File(updatesDir, safeName);
        if (targetFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            targetFile.delete();
        }

        try {
            downloadFile(release.getApkDownloadUrl(), targetFile, release.getApkSizeBytes(), signal, progressListener);
            signal.throwIfCanceled();

            String expectedSha = release.getSha256Hex();
            if (expectedSha != null && !expectedSha.isEmpty()) {
                String actualSha = sha256File(targetFile);
                if (!expectedSha.equalsIgnoreCase(actualSha)) {
                    //noinspection ResultOfMethodCallIgnored
                    targetFile.delete();
                    log("APK SHA-256 mismatch.");
                    return DownloadResult.failure(
                            "SHA256_MISMATCH",
                            "Downloaded APK SHA-256 checksum does not match release metadata.");
                }
            }

            DownloadResult sigCheck = verifyArchiveMatchesInstalledApp(targetFile);
            if (!sigCheck.isSuccess()) {
                //noinspection ResultOfMethodCallIgnored
                targetFile.delete();
                return sigCheck;
            }

            log("Verified update APK: " + targetFile.getName());
            return DownloadResult.verified(targetFile);

        } catch (OperationCanceledException cancelled) {
            //noinspection ResultOfMethodCallIgnored
            targetFile.delete();
            return DownloadResult.cancelled();
        } catch (IOException ioEx) {
            //noinspection ResultOfMethodCallIgnored
            targetFile.delete();
            if (signal.isCanceled()) {
                return DownloadResult.cancelled();
            }
            log("APK download failed: " + ioEx.getMessage());
            return DownloadResult.failure(
                    "DOWNLOAD_FAILED",
                    ioEx.getMessage() != null ? ioEx.getMessage() : "Download failed.");
        }
    }

    @SuppressWarnings("deprecation")
    @NonNull
    public DownloadResult verifyArchiveMatchesInstalledApp(@NonNull File apkFile) {
        PackageManager pm = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;

        PackageInfo archiveInfo = pm.getPackageArchiveInfo(apkFile.getAbsolutePath(), flags);
        if (archiveInfo == null) {
            return DownloadResult.failure(
                    "INVALID_APK",
                    "Downloaded file is not a valid Android APK.");
        }

        if (!context.getPackageName().equals(archiveInfo.packageName)) {
            return DownloadResult.failure(
                    "PACKAGE_MISMATCH",
                    "Downloaded APK package (" + archiveInfo.packageName
                            + ") does not match installed package (" + context.getPackageName() + ").");
        }

        try {
            PackageInfo installedInfo = pm.getPackageInfo(context.getPackageName(), flags);
            Set<String> installedDigests = extractSigningCertDigests(installedInfo);
            Set<String> archiveDigests = extractSigningCertDigests(archiveInfo);

            if (installedDigests.isEmpty() || archiveDigests.isEmpty()) {
                return DownloadResult.failure(
                        "MISSING_SIGNATURE",
                        "Could not read APK signing certificate.");
            }
            if (!installedDigests.equals(archiveDigests)) {
                return DownloadResult.failure(
                        "SIGNATURE_MISMATCH",
                        "Downloaded APK signing certificate differs from the currently installed app.");
            }
        } catch (PackageManager.NameNotFoundException e) {
            return DownloadResult.failure("PACKAGE_ERROR", "Installed package info unavailable.");
        }

        return DownloadResult.verified(apkFile);
    }

    @SuppressWarnings("deprecation")
    private static Set<String> extractSigningCertDigests(PackageInfo info) {
        Set<String> digests = new HashSet<>();
        Signature[] signatures = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && info.signingInfo != null) {
            SigningInfo signingInfo = info.signingInfo;
            signatures = signingInfo.hasMultipleSigners()
                    ? signingInfo.getApkContentsSigners()
                    : signingInfo.getSigningCertificateHistory();
        } else if (info.signatures != null) {
            signatures = info.signatures;
        }
        if (signatures != null) {
            for (Signature sig : signatures) {
                if (sig != null) {
                    digests.add(sha256Bytes(sig.toByteArray()));
                }
            }
        }
        return digests;
    }

    private static void downloadFile(
            String downloadUrl,
            File targetFile,
            long expectedSize,
            CancellationSignal signal,
            @Nullable ProgressListener progressListener) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(downloadUrl).openConnection();
        CancellationSignal.OnCancelListener cancelListener = conn::disconnect;
        signal.setOnCancelListener(cancelListener);
        try {
            conn.setRequestMethod("GET");
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(30_000);
            conn.setRequestProperty("User-Agent", "Shizuku-Modules-Updater");

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("Download returned HTTP " + code);
            }
            long total = conn.getContentLengthLong() > 0 ? conn.getContentLengthLong() : expectedSize;

            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(targetFile)) {
                byte[] buffer = new byte[16 * 1024];
                long downloaded = 0L;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    signal.throwIfCanceled();
                    out.write(buffer, 0, read);
                    downloaded += read;
                    if (progressListener != null) {
                        progressListener.onProgress(downloaded, total);
                    }
                }
                out.flush();
            }
        } finally {
            signal.setOnCancelListener(null);
            conn.disconnect();
        }
    }

    static String sha256File(File file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (FileInputStream in = new FileInputStream(file)) {
                byte[] buf = new byte[16 * 1024];
                int read;
                while ((read = in.read(buf)) != -1) {
                    md.update(buf, 0, read);
                }
            }
            return toHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha256Bytes(byte[] bytes) {
        try {
            return toHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        }
        return sb.toString();
    }

    private void log(String message) {
        if (diagnosticLog != null) {
            diagnosticLog.log(LOG_TAG, message);
        }
    }
}
