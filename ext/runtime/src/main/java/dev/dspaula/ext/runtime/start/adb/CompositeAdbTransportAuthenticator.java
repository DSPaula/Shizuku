package dev.dspaula.ext.runtime.start.adb;

import androidx.annotation.NonNull;

import java.util.Objects;

import dev.dspaula.ext.features.network.NetworkTransportSelector;

/** Routes each ADB candidate to the authenticator for its actual transport. */
public final class CompositeAdbTransportAuthenticator
        implements AdbTransportAuthenticator {

    private final AdbTransportAuthenticator classic;
    private final AdbTransportAuthenticator wireless;

    public CompositeAdbTransportAuthenticator(
            @NonNull AdbTransportAuthenticator classic,
            @NonNull AdbTransportAuthenticator wireless) {
        this.classic = Objects.requireNonNull(classic, "classic");
        this.wireless = Objects.requireNonNull(wireless, "wireless");
    }

    @NonNull
    @Override
    public AuthenticatedAdbConnection authenticate(
            @NonNull NetworkTransportSelector.Candidate candidate,
            @NonNull android.os.CancellationSignal cancellationSignal)
            throws AdbOperationException {

        Objects.requireNonNull(candidate, "candidate");

        switch (candidate.getTransport()) {
            case TCP_CLASSIC:
                return classic.authenticate(candidate, cancellationSignal);
            case WIRELESS_TLS:
                return wireless.authenticate(candidate, cancellationSignal);
            default:
                throw new AdbOperationException(
                        "UNSUPPORTED_ADB_TRANSPORT",
                        "The selected ADB transport is not supported.",
                        false);
        }
    }
}
