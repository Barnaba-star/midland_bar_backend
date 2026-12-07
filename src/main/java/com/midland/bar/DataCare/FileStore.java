package com.midland.bar.DataCare;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

/**
 * Where files the system keeps go (owner, 2026-12-07): archives of old
 * records and pictures. With FILES_S3_* set (Cloudflare R2, Backblaze, AWS -
 * any S3-compatible store) they go there, far cheaper than the server's disk
 * and never filling it; without, on the disk as before. Reading falls back to
 * the disk, so files from before the switch keep working.
 */
@Slf4j
@Component
public class FileStore {

    @Value("${file.upload-dir}")
    private String uploadDir;
    @Value("${FILES_S3_ENDPOINT:}")
    private String endpoint;
    @Value("${FILES_S3_BUCKET:}")
    private String bucket;
    @Value("${FILES_S3_KEY:}")
    private String key;
    @Value("${FILES_S3_SECRET:}")
    private String secret;
    @Value("${FILES_S3_REGION:auto}")
    private String region;

    private volatile S3Client s3;

    /** True when files go to the S3-compatible store. */
    public boolean remote() {
        return !endpoint.isBlank() && !bucket.isBlank() && !key.isBlank() && !secret.isBlank();
    }

    public String where() {
        return remote() ? "S3 (" + URI.create(endpoint).getHost() + "/" + bucket + ")" : "Diski ya server";
    }

    private S3Client client() {
        if (s3 == null) {
            synchronized (this) {
                if (s3 == null)
                    s3 = S3Client.builder()
                            .endpointOverride(URI.create(endpoint))
                            .region(Region.of(region))
                            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(key, secret)))
                            .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                            .httpClient(UrlConnectionHttpClient.create())
                            .build();
            }
        }
        return s3;
    }

    private Path local(String name) {
        Path base = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path p = base.resolve(name).normalize();
        if (!p.startsWith(base))
            throw new IllegalArgumentException("bad file name");
        return p;
    }

    /** Stores a file under this name (folders with "/"), from a file on disk. */
    public void put(String name, Path from, String contentType) throws IOException {
        if (remote()) {
            client().putObject(PutObjectRequest.builder().bucket(bucket).key(name).contentType(contentType).build(),
                    RequestBody.fromFile(from));
            return;
        }
        Path to = local(name);
        Files.createDirectories(to.getParent());
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Reads a stored file; null when there is none. */
    public InputStream open(String name) throws IOException {
        if (remote()) {
            try {
                return client().getObject(GetObjectRequest.builder().bucket(bucket).key(name).build());
            } catch (NoSuchKeyException e) {
                // From before the switch: still on the disk.
            }
        }
        Path p = local(name);
        return Files.isRegularFile(p) ? Files.newInputStream(p) : null;
    }

    /** Removes a stored file, wherever it is. */
    public void delete(String name) throws IOException {
        if (remote()) {
            try {
                client().deleteObject(software.amazon.awssdk.services.s3.model.DeleteObjectRequest.builder().bucket(bucket).key(name).build());
            } catch (Exception e) {
                log.warn("Could not delete {} from S3: {}", name, e.getMessage());
            }
        }
        Files.deleteIfExists(local(name));
    }

    public boolean exists(String name) {
        if (remote()) {
            try {
                client().headObject(HeadObjectRequest.builder().bucket(bucket).key(name).build());
                return true;
            } catch (Exception e) {
                // fall through to the disk
            }
        }
        return Files.isRegularFile(local(name));
    }
}
