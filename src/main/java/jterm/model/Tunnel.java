package jterm.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** An SSH port forwarding (-L, -R or -D). */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Tunnel {

    public enum Type {
        LOCAL("Local", "L"), REMOTE("Remote", "R"), DYNAMIC("Dynamic (SOCKS)", "D");

        public final String label;
        public final String code;

        Type(String label, String code) {
            this.label = label;
            this.code = code;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public Type type = Type.LOCAL;
    /** Optional listen address, e.g. 127.0.0.1. */
    public String listenAddress = "";
    public int listenPort;
    public String destinationHost = "";
    public int destinationPort;

    public Tunnel() {
    }

    public Tunnel(Type type, String listenAddress, int listenPort, String destinationHost, int destinationPort) {
        this.type = type;
        this.listenAddress = listenAddress == null ? "" : listenAddress;
        this.listenPort = listenPort;
        this.destinationHost = destinationHost == null ? "" : destinationHost;
        this.destinationPort = destinationPort;
    }

    /** "[listen-ip:]port" */
    public String listenSpec() {
        return (listenAddress == null || listenAddress.isBlank() ? "" : listenAddress.trim() + ":") + listenPort;
    }

    /** "host:port", empty for dynamic forwardings. */
    public String destinationSpec() {
        return type == Type.DYNAMIC ? "" : destinationHost.trim() + ":" + destinationPort;
    }

    /** Argument of -L / -R / -D. */
    public String commandLineSpec() {
        return type == Type.DYNAMIC ? listenSpec() : listenSpec() + ":" + destinationSpec();
    }

    @Override
    public String toString() {
        return type.code + " " + commandLineSpec();
    }
}
