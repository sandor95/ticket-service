package hu.otp.ticket.service.system;

import java.io.IOException;

import eu.rekawek.toxiproxy.Proxy;
import eu.rekawek.toxiproxy.ToxiproxyClient;
import org.testcontainers.toxiproxy.ToxiproxyContainer;

// NOTE: ticket-api reaches core-api and the partner only through these proxies; a disabled proxy refuses the connection,
// so the service is unreachable for ticket-api while its other callers keep working
final class Outages {

    static final int CORE_PORT = 8666;

    static final int PARTNER_PORT = 8667;

    private final Proxy core;

    private final Proxy partner;

    Outages(ToxiproxyContainer toxiproxy) {
        ToxiproxyClient client = new ToxiproxyClient(toxiproxy.getHost(), toxiproxy.getControlPort());
        try {
            core = client.createProxy("core", "0.0.0.0:" + CORE_PORT, "wiremock-core:8080");
            partner = client.createProxy("partner", "0.0.0.0:" + PARTNER_PORT, "wiremock-partner:8080");
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot create the Toxiproxy proxies", ex);
        }
    }

    void cutCore() {
        set(core, false);
    }

    void restoreCore() {
        set(core, true);
    }

    void cutPartner() {
        set(partner, false);
    }

    void restorePartner() {
        set(partner, true);
    }

    void restoreAll() {
        restoreCore();
        restorePartner();
    }

    private static void set(Proxy proxy, boolean enabled) {
        try {
            if (enabled) {
                proxy.enable();
            } else {
                proxy.disable();
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot switch proxy " + proxy.getName(), ex);
        }
    }
}
