package com.docpilot.scanner.service;

import com.docpilot.common.exception.ScanFailedException;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
public class GitCloneService {

    @Value("${docpilot.scan.workspace-dir}")
    private String workspaceDir;

    @Value("${docpilot.scan.clone-timeout-seconds:60}")
    private int cloneTimeoutSeconds;

    private static final Set<String> ALLOWED_SCHEMES = Set.of("http", "https");

    public Path cloneRepository(String repoUrl, String branch) {
        validateRepoUrl(repoUrl);
        Path targetDir = Paths.get(workspaceDir, UUID.randomUUID().toString());
        try {
            Files.createDirectories(targetDir);
            log.info("Cloning {} branch={} to {}", repoUrl, branch, targetDir);
            try (Git git = Git.cloneRepository()
                    .setURI(repoUrl)
                    .setDirectory(targetDir.toFile())
                    .setBranch(branch)
                    .setTimeout(cloneTimeoutSeconds)
                    .call()) {
                log.info("Clone complete: {}", targetDir);
            }
            return targetDir;
        } catch (GitAPIException | IOException e) {
            cleanup(targetDir);
            throw new ScanFailedException("Failed to clone repository: " + repoUrl, e);
        }
    }

    /**
     * Best-effort SSRF guard: only allow http(s) URLs and reject obviously-internal hosts.
     * Not exhaustive (DNS rebinding, redirects to internal hosts, etc. are not covered).
     */
    private void validateRepoUrl(String repoUrl) {
        URI uri;
        try {
            uri = new URI(repoUrl);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid repository URL: " + repoUrl);
        }

        String scheme = uri.getScheme();
        if (scheme == null || !ALLOWED_SCHEMES.contains(scheme.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Only http(s) repository URLs are supported: " + repoUrl);
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Repository URL is missing a host: " + repoUrl);
        }
        if (isInternalHost(host)) {
            throw new IllegalArgumentException("Repository host is not allowed: " + host);
        }
    }

    private boolean isInternalHost(String host) {
        String h = host.toLowerCase(Locale.ROOT);
        if (h.equals("localhost") || h.endsWith(".localhost")) return true;
        try {
            InetAddress addr = InetAddress.getByName(host);
            return addr.isLoopbackAddress() || addr.isLinkLocalAddress()
                    || addr.isSiteLocalAddress() || addr.isAnyLocalAddress();
        } catch (UnknownHostException e) {
            // Can't resolve — let the clone attempt fail naturally rather than blocking an unknown host.
            return false;
        }
    }

    public void cleanup(Path workDir) {
        if (workDir == null || !Files.exists(workDir)) return;
        try {
            Files.walk(workDir)
                    .sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try { Files.delete(path); }
                        catch (IOException e) { log.warn("Could not delete {}", path); }
                    });
        } catch (IOException e) {
            log.warn("Failed to cleanup workspace: {}", workDir);
        }
    }
}
