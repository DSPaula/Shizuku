package dev.dspaula.ext.features.updater;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

public final class ReleaseInfo {

    private final String tagName;
    private final String name;
    private final String body;
    private final boolean prerelease;
    private final String apkName;
    private final String apkDownloadUrl;
    private final long apkSizeBytes;
    @Nullable
    private final String sha256Hex;

    public ReleaseInfo(
            @NonNull String tagName,
            @NonNull String name,
            @NonNull String body,
            boolean prerelease,
            @NonNull String apkName,
            @NonNull String apkDownloadUrl,
            long apkSizeBytes,
            @Nullable String sha256Hex) {
        this.tagName = Objects.requireNonNull(tagName, "tagName");
        this.name = Objects.requireNonNull(name, "name");
        this.body = Objects.requireNonNull(body, "body");
        this.prerelease = prerelease;
        this.apkName = Objects.requireNonNull(apkName, "apkName");
        this.apkDownloadUrl = Objects.requireNonNull(apkDownloadUrl, "apkDownloadUrl");
        this.apkSizeBytes = apkSizeBytes;
        this.sha256Hex = sha256Hex;
    }

    @NonNull
    public String getTagName() {
        return tagName;
    }

    @NonNull
    public String getName() {
        return name;
    }

    @NonNull
    public String getBody() {
        return body;
    }

    public boolean isPrerelease() {
        return prerelease;
    }

    @NonNull
    public String getApkName() {
        return apkName;
    }

    @NonNull
    public String getApkDownloadUrl() {
        return apkDownloadUrl;
    }

    public long getApkSizeBytes() {
        return apkSizeBytes;
    }

    @Nullable
    public String getSha256Hex() {
        return sha256Hex;
    }
}
