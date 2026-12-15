package com.pointproof.core.card;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Card documents may only come from official issuer sites (F2-S1). A URL is allowed when it is https, has no
 * user info, uses the default port, and its host equals an allowed domain or is a subdomain of one.
 */
@Component
@EnableConfigurationProperties(IssuerProperties.class)
public class IssuerAllowList {

    private final List<String> domains;

    @Autowired
    public IssuerAllowList(IssuerProperties properties) {
        this(properties.issuerDomains());
    }

    public IssuerAllowList(List<String> domains) {
        this.domains = domains.stream().map(d -> d.trim().toLowerCase(Locale.ROOT)).filter(d -> !d.isEmpty()).toList();
    }

    public boolean isAllowed(String url) {
        try {
            return isAllowed(new URI(url));
        } catch (Exception e) {
            return false;
        }
    }

    public boolean isAllowed(URI url) {
        if (url == null || !"https".equalsIgnoreCase(url.getScheme()) || url.getRawUserInfo() != null) {
            return false;
        }
        if (url.getPort() != -1 && url.getPort() != 443) {
            return false;
        }
        String host = url.getHost();
        if (host == null) {
            return false;
        }
        String h = host.toLowerCase(Locale.ROOT);
        if (h.endsWith(".")) {
            h = h.substring(0, h.length() - 1);
        }
        for (String domain : domains) {
            if (h.equals(domain) || h.endsWith("." + domain)) {
                return true;
            }
        }
        return false;
    }

    public List<String> domains() {
        return domains;
    }
}
