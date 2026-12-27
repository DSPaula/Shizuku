package dev.dspaula.ext.runtime.start.adb;

import androidx.annotation.NonNull;

import java.security.GeneralSecurityException;

/** Shared ADB identity supplied by the application composition root. */
public interface SharedAdbIdentity {
    @NonNull
    byte[] signToken(@NonNull byte[] token) throws GeneralSecurityException;

    @NonNull
    byte[] publicKeyForAuthentication();
}
