package com.barbersaas.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ClientIpResolverTest {
    @Test
    void directConnectionIgnoresForwardedHeadersByDefault() {
        ClientIpResolver resolver = new ClientIpResolver(new ClientIpProperties());
        MockHttpServletRequest request = request("198.51.100.8");
        request.addHeader("X-Forwarded-For", "203.0.113.99");
        request.addHeader("X-Real-IP", "203.0.113.99");
        request.addHeader("Forwarded", "for=203.0.113.99");

        assertEquals("198.51.100.8", resolver.resolve(request));
    }

    @Test
    void untrustedPeerCannotChooseAnAddressWithAForwardedHeader() {
        ClientIpProperties properties = properties("X-Forwarded-For", "10.0.0.0/8");
        ClientIpResolver resolver = new ClientIpResolver(properties);
        MockHttpServletRequest request = request("198.51.100.8");
        request.addHeader("X-Forwarded-For", "203.0.113.99");

        assertEquals("198.51.100.8", resolver.resolve(request));
    }

    @Test
    void untrustedPeerCannotChooseAnAddressWithProviderSpecificHeaders() {
        MockHttpServletRequest railway = request("198.51.100.8");
        railway.addHeader("X-Real-IP", "203.0.113.99");
        MockHttpServletRequest cloudflare = request("198.51.100.8");
        cloudflare.addHeader("CF-Connecting-IP", "203.0.113.99");

        assertEquals("198.51.100.8",
                new ClientIpResolver(properties("X-Real-IP", "10.0.0.0/8")).resolve(railway));
        assertEquals("198.51.100.8",
                new ClientIpResolver(properties("CF-Connecting-IP", "10.0.0.0/8")).resolve(cloudflare));
    }

    @Test
    void trustedForwardedChainIsWalkedFromTheRightAndIgnoresSpoofedPrefix() {
        ClientIpResolver resolver = new ClientIpResolver(properties("X-Forwarded-For", "10.0.0.0/8"));
        MockHttpServletRequest request = request("10.0.0.3");
        request.addHeader("X-Forwarded-For", "203.0.113.99, 198.51.100.17, 10.0.0.2");

        assertEquals("198.51.100.17", resolver.resolve(request));
    }

    @Test
    void chainContainingOnlyTrustedAddressesFallsBackToTheConnectionAddress() {
        ClientIpResolver resolver = new ClientIpResolver(properties("X-Forwarded-For", "10.0.0.0/8"));
        MockHttpServletRequest request = request("10.0.0.3");
        request.addHeader("X-Forwarded-For", "10.0.0.2, 10.0.0.4");

        assertEquals("10.0.0.3", resolver.resolve(request));
    }

    @Test
    void railwayStyleSingleAddressIsUsedOnlyFromTrustedProxy() {
        ClientIpResolver resolver = new ClientIpResolver(properties("X-Real-IP", "10.0.0.0/8"));
        MockHttpServletRequest request = request("10.0.0.3");
        request.addHeader("X-Real-IP", "198.51.100.17");

        assertEquals("198.51.100.17", resolver.resolve(request));
    }

    @Test
    void cloudflareStyleSingleAddressIsUsedOnlyFromTrustedProxy() {
        ClientIpResolver resolver = new ClientIpResolver(properties("CF-Connecting-IP", "10.0.0.0/8"));
        MockHttpServletRequest request = request("10.0.0.3");
        request.addHeader("CF-Connecting-IP", "2001:db8::17");

        assertEquals("2001:db8:0:0:0:0:0:17", resolver.resolve(request));
    }

    @Test
    void malformedOrAmbiguousForwardedHeaderFallsBackToTheConnectionAddress() {
        ClientIpResolver resolver = new ClientIpResolver(properties("X-Real-IP", "10.0.0.0/8"));
        MockHttpServletRequest request = request("10.0.0.3");
        request.addHeader("X-Real-IP", "198.51.100.17, 203.0.113.9");

        assertEquals("10.0.0.3", resolver.resolve(request));
    }

    @Test
    void malformedForwardedForChainFallsBackToTheConnectionAddress() {
        ClientIpResolver resolver = new ClientIpResolver(properties("X-Forwarded-For", "10.0.0.0/8"));
        MockHttpServletRequest request = request("10.0.0.3");
        request.addHeader("X-Forwarded-For", "198.51.100.17, unknown");

        assertEquals("10.0.0.3", resolver.resolve(request));
    }

    @Test
    void trustedIpv6ProxyRangeMatchesAnIpv6Connection() {
        ClientIpResolver resolver = new ClientIpResolver(properties("X-Real-IP", "2001:db8:1::/48"));
        MockHttpServletRequest request = request("2001:db8:1::3");
        request.addHeader("X-Real-IP", "198.51.100.17");

        assertEquals("198.51.100.17", resolver.resolve(request));
    }

    @Test
    void ipv4MappedIpv6ConnectionMatchesItsConfiguredIpv4ProxyRange() {
        ClientIpResolver resolver = new ClientIpResolver(properties("X-Real-IP", "10.0.0.0/8"));
        MockHttpServletRequest request = request("::ffff:10.0.0.3");
        request.addHeader("X-Real-IP", "198.51.100.17");

        assertEquals("198.51.100.17", resolver.resolve(request));
    }

    @Test
    void distinctClientsRemainDistinctWhenTheyComeThroughTrustedProxy() {
        ClientIpResolver resolver = new ClientIpResolver(properties("X-Real-IP", "10.0.0.0/8"));
        MockHttpServletRequest first = request("10.0.0.3");
        first.addHeader("X-Real-IP", "198.51.100.17");
        MockHttpServletRequest second = request("10.0.0.3");
        second.addHeader("X-Real-IP", "198.51.100.18");

        assertEquals("198.51.100.17", resolver.resolve(first));
        assertEquals("198.51.100.18", resolver.resolve(second));
    }

    @Test
    void invalidProxyRangesOrHeaderNamesFailConfiguration() {
        ClientIpProperties invalidCidr = properties("X-Forwarded-For", "10.0.0.0/99");
        assertThrows(IllegalArgumentException.class, () -> new ClientIpResolver(invalidCidr));

        ClientIpProperties universalProxyRange = properties("X-Forwarded-For", "0.0.0.0/0");
        assertThrows(IllegalArgumentException.class, () -> new ClientIpResolver(universalProxyRange));

        ClientIpProperties unsupportedHeader = properties("Forwarded", "10.0.0.0/8");
        assertThrows(IllegalArgumentException.class, () -> new ClientIpResolver(unsupportedHeader));
    }

    private static ClientIpProperties properties(String header, String... trustedProxies) {
        ClientIpProperties properties = new ClientIpProperties();
        properties.setForwardedHeader(header);
        properties.setTrustedProxies(String.join(",", trustedProxies));
        return properties;
    }

    private static MockHttpServletRequest request(String remoteAddress) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remoteAddress);
        return request;
    }
}
