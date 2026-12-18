package com.barbersaas.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

@Component
public class ClientIpResolver {
    private static final int MAX_FORWARDED_HOPS = 32;
    private static final String X_FORWARDED_FOR = "X-Forwarded-For";
    private static final String X_REAL_IP = "X-Real-IP";
    private static final String CF_CONNECTING_IP = "CF-Connecting-IP";

    private final String forwardedHeader;
    private final List<Cidr> trustedProxies;

    public ClientIpResolver(ClientIpProperties properties) {
        this.forwardedHeader = validateHeader(properties.getForwardedHeader());
        this.trustedProxies = parseTrustedProxies(properties.getTrustedProxies());
    }

    public String resolve(HttpServletRequest request) {
        String remoteAddress = request.getRemoteAddr();
        InetAddress peer = parseAddress(remoteAddress);
        String connectionAddress = peer == null ? remoteAddress : peer.getHostAddress();
        if (peer == null || !isTrusted(peer)) return connectionAddress;

        List<String> values = headerValues(request, forwardedHeader);
        if (values.isEmpty()) return connectionAddress;

        if (!X_FORWARDED_FOR.equalsIgnoreCase(forwardedHeader)) {
            if (values.size() != 1 || values.get(0).contains(",")) return connectionAddress;
            InetAddress client = parseAddress(values.get(0));
            return client == null ? connectionAddress : client.getHostAddress();
        }

        List<InetAddress> chain = new ArrayList<>();
        for (String value : values) {
            for (String item : value.split(",", -1)) {
                if (chain.size() >= MAX_FORWARDED_HOPS) return connectionAddress;
                InetAddress address = parseAddress(item);
                if (address == null) return connectionAddress;
                chain.add(address);
            }
        }

        InetAddress current = peer;
        for (int index = chain.size() - 1; index >= 0; index--) {
            if (!isTrusted(current)) return current.getHostAddress();
            current = chain.get(index);
        }
        return isTrusted(current) ? connectionAddress : current.getHostAddress();
    }

    private boolean isTrusted(InetAddress address) {
        return trustedProxies.stream().anyMatch(cidr -> cidr.contains(address));
    }

    private static String validateHeader(String header) {
        if (header == null) throw new IllegalArgumentException("Cabeçalho de IP encaminhado inválido.");
        String normalized = header.trim().toLowerCase(Locale.ROOT);
        if (X_FORWARDED_FOR.toLowerCase(Locale.ROOT).equals(normalized)) return X_FORWARDED_FOR;
        if (X_REAL_IP.toLowerCase(Locale.ROOT).equals(normalized)) return X_REAL_IP;
        if (CF_CONNECTING_IP.toLowerCase(Locale.ROOT).equals(normalized)) return CF_CONNECTING_IP;
        throw new IllegalArgumentException("Cabeçalho de IP encaminhado não suportado.");
    }

    private static List<String> headerValues(HttpServletRequest request, String header) {
        List<String> values = new ArrayList<>();
        Enumeration<String> headers = request.getHeaders(header);
        while (headers != null && headers.hasMoreElements()) values.add(headers.nextElement());
        return values;
    }

    private static List<Cidr> parseTrustedProxies(String configured) {
        if (configured == null || configured.isBlank()) return List.of();
        List<Cidr> cidrs = new ArrayList<>();
        for (String value : configured.split(",", -1)) {
            if (value.isBlank()) throw new IllegalArgumentException("CIDR de proxy confiável inválido.");
            cidrs.add(Cidr.parse(value.trim()));
        }
        return List.copyOf(cidrs);
    }

    private static InetAddress parseAddress(String value) {
        if (value == null) return null;
        String address = value.trim();
        try {
            if (address.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
                String[] octets = address.split("\\.");
                byte[] bytes = new byte[4];
                for (int index = 0; index < octets.length; index++) {
                    int octet = Integer.parseInt(octets[index]);
                    if (octet > 255) return null;
                    bytes[index] = (byte) octet;
                }
                return InetAddress.getByAddress(bytes);
            }
            if (!address.contains(":") || !address.matches("[0-9a-fA-F:.]+")) return null;
            InetAddress parsed = InetAddress.getByName(address);
            if (parsed instanceof Inet4Address) return parsed;
            if (!(parsed instanceof Inet6Address)) return null;
            byte[] bytes = parsed.getAddress();
            boolean ipv4Mapped = true;
            for (int index = 0; index < 10; index++) ipv4Mapped &= bytes[index] == 0;
            ipv4Mapped &= bytes[10] == (byte) 0xff && bytes[11] == (byte) 0xff;
            return ipv4Mapped ? InetAddress.getByAddress(Arrays.copyOfRange(bytes, 12, 16)) : parsed;
        } catch (UnknownHostException | NumberFormatException exception) {
            return null;
        }
    }

    private record Cidr(byte[] network, int prefixLength) {
        private static Cidr parse(String value) {
            String[] parts = value.split("/", -1);
            if (parts.length != 2) throw new IllegalArgumentException("CIDR de proxy confiável inválido.");
            InetAddress address = parseAddress(parts[0]);
            if (address == null || !parts[1].matches("[0-9]{1,3}")) {
                throw new IllegalArgumentException("CIDR de proxy confiável inválido.");
            }
            int prefix = Integer.parseInt(parts[1]);
            byte[] network = address.getAddress().clone();
            int maxPrefix = network.length * 8;
            if (prefix < 1 || prefix > maxPrefix) {
                throw new IllegalArgumentException("Prefixo CIDR de proxy confiável inválido.");
            }
            for (int index = 0; index < network.length; index++) {
                int remaining = prefix - index * 8;
                int mask = remaining >= 8 ? 0xff : remaining <= 0 ? 0 : (0xff << (8 - remaining)) & 0xff;
                network[index] = (byte) (network[index] & mask);
            }
            return new Cidr(network, prefix);
        }

        private boolean contains(InetAddress candidate) {
            byte[] bytes = candidate.getAddress();
            if (bytes.length != network.length) return false;
            int fullBytes = prefixLength / 8;
            int remainingBits = prefixLength % 8;
            for (int index = 0; index < fullBytes; index++) {
                if (network[index] != bytes[index]) return false;
            }
            if (remainingBits == 0) return true;
            int mask = (0xff << (8 - remainingBits)) & 0xff;
            return (network[fullBytes] & mask) == (bytes[fullBytes] & mask);
        }
    }
}
