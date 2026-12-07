// MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
package org.sdlcagents.urlshortener;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Only absolute http and https URLs to public hosts are accepted. Private, loopback and link-local
 * addresses are rejected. Host names are not resolved.
 */
@Component
public class UrlValidator {

    static final int MAX_LENGTH = 2048;
    private static final Pattern IPV4 = Pattern.compile("(\\d{1,3})\\.(\\d{1,3})\\.\\d{1,3}\\.\\d{1,3}");

    public boolean isValid(String url) {
        if (url == null || url.isBlank() || url.length() > MAX_LENGTH) {
            return false;
        }
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
                return false;
            }
            return uri.getHost() != null && uri.getUserInfo() == null && !isInternal(uri.getHost());
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static boolean isInternal(String host) {
        String name = host.toLowerCase(Locale.ROOT);
        if (name.startsWith("[")) {
            return isInternalIpv6(name.substring(1, name.length() - 1));
        }
        if (name.endsWith(".")) {
            name = name.substring(0, name.length() - 1);
        }
        if (name.equals("localhost") || name.endsWith(".localhost")) {
            return true;
        }
        Matcher ip = IPV4.matcher(name);
        if (!ip.matches()) {
            return false;
        }
        int first = Integer.parseInt(ip.group(1));
        int second = Integer.parseInt(ip.group(2));
        return first == 0 || first == 10 || first == 127 || (first == 169 && second == 254)
                || (first == 172 && second >= 16 && second <= 31) || (first == 192 && second == 168);
    }

    /** The argument is an address literal, so no name lookup happens. */
    private static boolean isInternalIpv6(String literal) {
        try {
            InetAddress address = InetAddress.getByName(literal);
            boolean uniqueLocal = address.getAddress().length == 16 && (address.getAddress()[0] & 0xfe) == 0xfc;
            return address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                    || address.isAnyLocalAddress() || uniqueLocal;
        } catch (UnknownHostException e) {
            return true;
        }
    }
}
