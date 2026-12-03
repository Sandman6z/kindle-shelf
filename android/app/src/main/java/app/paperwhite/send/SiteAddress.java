package app.paperwhite.send;

import java.net.URI;
import java.net.URISyntaxException;

final class SiteAddress {
    static final String DEFAULT = "https://z-lib.sk/";

    static String normalize(String value) {
        String candidate = value.trim();
        if (!candidate.contains("://")) candidate = "https://" + candidate;
        URI address = parse(candidate);
        if (address == null || address.getRawQuery() != null || address.getRawFragment() != null) {
            throw new IllegalArgumentException("请输入 HTTPS 书库首页网址，例如 https://z-lib.sk/。");
        }
        return address.getRawPath().isEmpty() ? address.toASCIIString() + "/" : address.toASCIIString();
    }

    private static URI parse(String value) {
        try {
            URI address = new URI(value);
            if ("https".equalsIgnoreCase(address.getScheme()) && address.getHost() != null
                && address.getRawUserInfo() == null && address.getPort() != 0 && address.getPort() <= 65535) {
                return address;
            }
        } catch (URISyntaxException ignored) {
            // Invalid URL entered in maintenance or returned by navigation.
        }
        return null;
    }

}
