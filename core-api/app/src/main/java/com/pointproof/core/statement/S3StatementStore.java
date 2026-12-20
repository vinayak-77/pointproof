package com.pointproof.core.statement;

import java.net.URI;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketLifecycleConfiguration;
import software.amazon.awssdk.services.s3.model.ExpirationStatus;
import software.amazon.awssdk.services.s3.model.LifecycleExpiration;
import software.amazon.awssdk.services.s3.model.LifecycleRule;
import software.amazon.awssdk.services.s3.model.LifecycleRuleFilter;

/**
 * RustFS (or any S3 API) with path-style addressing. On first use it makes sure the bucket exists and that objects
 * under {@code statements/} expire after a day (F0 D11): a statement that is never parsed still disappears.
 */
@Component
@EnableConfigurationProperties(StatementProperties.class)
public class S3StatementStore implements StatementStore {

    private static final Logger log = LoggerFactory.getLogger(S3StatementStore.class);
    static final String PREFIX = "statements/";

    private final StatementProperties properties;
    private volatile S3Client client;

    public S3StatementStore(StatementProperties properties) {
        this.properties = properties;
    }

    @Override
    public void put(String key, byte[] pdf) {
        s3().putObject(b -> b.bucket(properties.bucket()).key(key).contentType("application/pdf"),
                RequestBody.fromBytes(pdf));
    }

    @Override
    public void delete(String key) {
        s3().deleteObject(b -> b.bucket(properties.bucket()).key(key));
    }

    private S3Client s3() {
        S3Client c = client;
        if (c == null) {
            synchronized (this) {
                if (client == null) {
                    client = connect();
                }
                c = client;
            }
        }
        return c;
    }

    private S3Client connect() {
        S3Client c = S3Client.builder()
                .endpointOverride(URI.create(properties.objectStoreUrl()))
                .region(Region.US_EAST_1)
                .forcePathStyle(true)
                .httpClient(UrlConnectionHttpClient.create())
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(properties.accessKey(), properties.secretKey())))
                .build();
        String bucket = properties.bucket();
        if (c.listBuckets().buckets().stream().noneMatch(b -> b.name().equals(bucket))) {
            c.createBucket(b -> b.bucket(bucket));
        }
        LifecycleRule expire = LifecycleRule.builder().id("statements-expire").status(ExpirationStatus.ENABLED)
                .filter(LifecycleRuleFilter.builder().prefix(PREFIX).build())
                .expiration(LifecycleExpiration.builder().days(1).build()).build();
        c.putBucketLifecycleConfiguration(b -> b.bucket(bucket)
                .lifecycleConfiguration(BucketLifecycleConfiguration.builder().rules(List.of(expire)).build()));
        log.info("statement store ready: bucket {}, {} expires after 1 day", bucket, PREFIX);
        return c;
    }
}
