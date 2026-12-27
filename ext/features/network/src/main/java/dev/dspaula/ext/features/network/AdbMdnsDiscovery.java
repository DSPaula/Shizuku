package dev.dspaula.ext.features.network;

import android.os.CancellationSignal;
import androidx.annotation.NonNull;

import java.util.List;

/**
 * Discovers ADB Wireless endpoints through mDNS.
 *
 * <p>Pairing and connection use different mDNS service types and must never
 * be treated as interchangeable endpoints.</p>
 *
 * <p>The implementation must preserve both host and port returned by mDNS.
 * It must not infer a port from a previous discovery or substitute a
 * remembered TCP port.</p>
 */
public interface AdbMdnsDiscovery {

    String SERVICE_PAIRING = "_adb-tls-pairing._tcp";
    String SERVICE_CONNECT = "_adb-tls-connect._tcp";

    /**
     * Discovers endpoints advertising the Wireless pairing service.
     *
     * <p>Discovery must use a bounded timeout and stop promptly when the
     * supplied cancellation signal is cancelled.</p>
     *
     * @return discovered pairing endpoints, possibly empty
     */
    @NonNull
    List<Endpoint> discoverPairingEndpoints(
            @NonNull CancellationSignal cancellationSignal);

    /**
     * Discovers endpoints advertising the authenticated Wireless connection
     * service.
     *
     * <p>Discovery must use a bounded timeout and stop promptly when the
     * supplied cancellation signal is cancelled.</p>
     *
     * @return discovered connection endpoints, possibly empty
     */
    @NonNull
    List<Endpoint> discoverConnectionEndpoints(
            @NonNull CancellationSignal cancellationSignal);

    /**
     * Complete network endpoint resolved through mDNS.
     */
    final class Endpoint {
        private final String host;
        private final int port;

        public Endpoint(@NonNull String host, int port) {
            if (host.trim().isEmpty()) {
                throw new IllegalArgumentException("Host must not be empty");
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("Invalid endpoint port");
            }

            this.host = host;
            this.port = port;
        }

        @NonNull
        public String getHost() {
            return host;
        }

        public int getPort() {
            return port;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Endpoint)) return false;

            Endpoint endpoint = (Endpoint) other;
            return port == endpoint.port && host.equals(endpoint.host);
        }

        @Override
        public int hashCode() {
            return 31 * host.hashCode() + port;
        }
    }
}
