package com.pointproof.core.card;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code pointproof.issuer-domains} from issuers.yml. */
@ConfigurationProperties("pointproof")
public record IssuerProperties(List<String> issuerDomains) {

    public IssuerProperties {
        issuerDomains = issuerDomains == null ? List.of() : List.copyOf(issuerDomains);
    }
}
