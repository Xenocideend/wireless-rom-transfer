package com.xenocideend.wirelessromtransfer;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Which of the PC's addresses to try, and in what order: the home network first, then Tailscale. */
final class PcAddresses {
    enum Kind { HOME, TAILSCALE, OTHER }

    private PcAddresses() {}

    /** The four numbers of an IPv4 "a.b.c.d:port" address, or null when it isn't one. */
    static int[] ipv4(String address) {
        String host = address == null ? "" : address.trim();
        int colon = host.lastIndexOf(':');
        if (colon > 0) {
            host = host.substring(0, colon);
        }
        String[] parts = host.split("\\.");
        if (parts.length != 4) {
            return null;
        }
        int[] numbers = new int[4];
        try {
            for (int i = 0; i < 4; i++) {
                numbers[i] = Integer.parseInt(parts[i]);
                if (numbers[i] < 0 || numbers[i] > 255) {
                    return null;
                }
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return numbers;
    }

    static Kind kind(String address) {
        int[] ip = ipv4(address);
        if (ip == null) {
            return Kind.OTHER;
        }
        boolean home = ip[0] == 10 || (ip[0] == 172 && ip[1] >= 16 && ip[1] <= 31) || (ip[0] == 192 && ip[1] == 168);
        if (home) {
            return Kind.HOME;
        }
        // Tailscale hands out 100.64.0.0/10
        return ip[0] == 100 && ip[1] >= 64 && ip[1] <= 127 ? Kind.TAILSCALE : Kind.OTHER;
    }

    /**
     * The paired address and the ones the PC reported, home network ones first (the paired one leading),
     * then Tailscale. Anything else, such as a loopback or public address, is left out unless it was paired.
     */
    static List<String> order(String paired, List<String> fromPc) {
        Set<String> home = new LinkedHashSet<>();
        Set<String> tailscale = new LinkedHashSet<>();
        Set<String> other = new LinkedHashSet<>();
        List<String> all = new ArrayList<>();
        if (paired != null && !paired.trim().isEmpty()) {
            all.add(paired.trim());
        }
        if (fromPc != null) {
            all.addAll(fromPc);
        }
        for (String address : all) {
            String clean = address == null ? "" : address.trim();
            if (clean.isEmpty()) {
                continue;
            }
            switch (kind(clean)) {
                case HOME:
                    home.add(clean);
                    break;
                case TAILSCALE:
                    tailscale.add(clean);
                    break;
                default:
                    if (clean.equals(paired)) {
                        other.add(clean);
                    }
                    break;
            }
        }
        List<String> ordered = new ArrayList<>(home);
        ordered.addAll(tailscale);
        ordered.addAll(other);
        return ordered;
    }

    static String describe(String address) {
        switch (kind(address)) {
            case HOME:
                return "home network";
            case TAILSCALE:
                return "Tailscale";
            default:
                return address;
        }
    }
}
