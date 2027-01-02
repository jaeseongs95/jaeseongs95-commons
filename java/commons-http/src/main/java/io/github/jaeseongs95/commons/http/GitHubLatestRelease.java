// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.RepositorySlug;
import io.github.jaeseongs95.commons.base.StableVersion;
import io.github.jaeseongs95.commons.base.VisibleText;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the latest release of a repository from the releases API of GitHub. The request goes through a {@link BoundedDownloader}, so the rules on the addresses, the redirects
 * and the times are those of its policy; this class only reads the document. The text of a release is not read, and nothing of the document is signed: a program that installs
 * a file of a release proves the file by a signature of its own. It needs Jackson on the class path.
 */
public final class GitHubLatestRelease {
    private final BoundedDownloader downloads;
    private final JsonMapper json;
    private final URI latest;
    private final long maxBytes;

    /** The fields of the API that are read, under their names there. */
    private record Document(@Nullable String tag_name, @Nullable String html_url, @Nullable Boolean draft, @Nullable Boolean prerelease,
            @Nullable List<@Nullable Item> assets) {
    }

    /** One file as the API lists it. */
    private record Item(@Nullable String name, @Nullable String browser_download_url, @Nullable Long size) {
    }

    /**
     * A file of a release.
     *
     * @param name the file name
     * @param downloadUrl where the file is; it has not been judged by any rule, which the download does
     * @param size the size in bytes that the API states
     */
    public record Asset(String name, URI downloadUrl, long size) {
    }

    /**
     * A published release that is neither a draft nor a prerelease.
     *
     * @param tag the tag
     * @param version the version that the tag names
     * @param page the page of the release for a person: an {@code http} or {@code https} address with a host and no user information, or empty when the document has no
     *        such address
     * @param assets the files, no name twice without regard to case
     */
    public record Release(String tag, StableVersion version, Optional<URI> page, List<Asset> assets) {
        /** Copies the files. */
        public Release {
            assets = List.copyOf(assets);
        }
    }

    /**
     * Creates the reader.
     *
     * @param downloads what requests the document
     * @param json what reads the document; its settings for unknown properties do not matter
     * @param latest the address of the latest release, such as {@link #latestOf} makes it
     * @param maxBytes the largest document that is taken
     * @throws IllegalArgumentException when {@code maxBytes} is not positive
     */
    public GitHubLatestRelease(BoundedDownloader downloads, JsonMapper json, URI latest, long maxBytes) {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        this.downloads = Objects.requireNonNull(downloads, "downloads");
        this.json = Objects.requireNonNull(json, "json");
        this.latest = Objects.requireNonNull(latest, "latest");
        this.maxBytes = maxBytes;
    }

    /**
     * The address of the latest release of a repository.
     *
     * @param apiBase the address of the API, such as {@code https://api.github.com}, with or without a slash at its end
     * @param repository the repository, {@code owner/name}
     * @return {@code <apiBase>/repos/<repository>/releases/latest}
     * @throws IllegalArgumentException when the repository does not have the form of one ({@link RepositorySlug})
     */
    public static URI latestOf(URI apiBase, String repository) {
        String base = apiBase.toString();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return URI.create(base + "/repos/" + RepositorySlug.require(repository) + "/releases/latest");
    }

    /**
     * Asks for the latest release.
     *
     * @return the release
     * @throws DownloadException when the document cannot be downloaded
     * @throws IOException when the document cannot be read, is a draft or a prerelease (or does not say that it is neither), has no tag that is a release version, lists a
     *         file name twice or a file without its size, or has a download address that is no URI
     */
    public Release fetch() throws IOException {
        Document document = parsed(downloads.bytes(latest, maxBytes));
        if (!Boolean.FALSE.equals(document.draft()) || !Boolean.FALSE.equals(document.prerelease())) {
            throw new IOException("latest release response is not a stable release");
        }
        String tag = document.tag_name();
        StableVersion version = StableVersion.tryParseTag(tag).orElse(null);
        if (tag == null || version == null) {
            throw new IOException("latest release tag is not a valid SemVer");
        }
        return new Release(tag, version, page(document.html_url()), assets(document));
    }

    private Document parsed(byte[] raw) throws IOException {
        try {
            // the JSON value null reads as null
            Document document = json.readerFor(Document.class).without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).<@Nullable Document>readValue(raw);
            if (document == null) {
                throw new IOException("latest release response is empty");
            }
            return document;
        } catch (JacksonException malformed) {
            throw new IOException("failed to parse latest release metadata", malformed);
        }
    }

    /** A name that is listed twice is refused: which of the two files is meant is not known. */
    private static List<Asset> assets(Document document) throws IOException {
        List<@Nullable Item> items = document.assets();
        List<Asset> assets = new ArrayList<>();
        if (items == null) {
            return assets;
        }
        Set<String> names = new HashSet<>();
        for (Item item : items) {
            if (item == null) {
                continue;
            }
            String name = item.name();
            String url = item.browser_download_url();
            if (name == null || url == null) {
                continue;
            }
            if (!names.add(name.toLowerCase(Locale.ROOT))) {
                throw new IOException("latest release lists a file name twice");
            }
            Long size = item.size();
            if (size == null || size < 0) {
                throw new IOException("release asset has no valid size");
            }
            try {
                assets.add(new Asset(name, URI.create(url.strip()), size));
            } catch (IllegalArgumentException invalid) {
                throw new IOException("release asset has an invalid download URL", invalid);
            }
        }
        return assets;
    }

    /** The address that may become a link; anything else is left out. */
    private static Optional<URI> page(@Nullable String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String text = raw.strip();
        if (VisibleText.firstDisallowed(text, false) >= 0) {
            return Optional.empty();
        }
        try {
            URI address = new URI(text);
            boolean web = "http".equalsIgnoreCase(address.getScheme()) || "https".equalsIgnoreCase(address.getScheme());
            return web && address.getHost() != null && address.getRawUserInfo() == null ? Optional.of(address) : Optional.empty();
        } catch (URISyntaxException malformed) {
            return Optional.empty();
        }
    }
}
