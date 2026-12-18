/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.render.ResolvedSpan;
import de.splatgames.aether.nodes.json.JsonWriter;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.nio.file.Path;

/**
 * Freezes source spans into SARIF artifact locations and UTF-16 regions.
 *
 * <p>The helper is package-private because all models and serializers are details of {@link SarifLogWriter}. Location
 * conversion occurs while a diagnostic is accepted so a later source-map sweep cannot affect the finished log.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SarifLocations {

    /**
     * Largest region whose exact text is embedded as a snippet.
     */
    private static final int MAX_SNIPPET_LENGTH = 4_096;

    /**
     * Upper-case hexadecimal digits used by URI percent encoding.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Prevents construction of the helper namespace.
     */
    private SarifLocations() {
    }

    /**
     * Resolves one model span to its display location and provenance.
     *
     * @param span model span
     * @param sources live source map
     * @param options output options
     * @return frozen display location and resolution frames
     */
    @NotNull
    static ResolvedLocation resolve(@NotNull final Span span,
            @NotNull final SourceMap sources,
            @NotNull final SarifOptions options) {
        final ResolvedSpan resolved = Provenance.resolve(span, sources);
        final Span display = resolved.display();
        final Location location = display == null ? null : physical(display, sources, options, true);
        return new ResolvedLocation(location, resolved);
    }

    /**
     * Converts one physical span without provenance resolution.
     *
     * @param span physical span
     * @param sources live source map
     * @param options output options
     * @param allowSnippet whether a bounded snippet may be captured
     * @return frozen location, or {@code null} for an unknown or out-of-range span
     */
    @Nullable
    static Location physical(@NotNull final Span span,
            @NotNull final SourceMap sources,
            @NotNull final SarifOptions options,
            final boolean allowSnippet) {
        final SourceUnit unit = sources.findUnit(span.unit());
        if (unit == null || span.end() > unit.length()) {
            return null;
        }
        final SourceText text = unit.text();
        final LineMap lines = text.lines();
        final int startLineIndex = lines.lineOf(span.start());
        final int endLineIndex = lines.lineOf(span.end());
        final Integer charOffset = text.bomLength() == 0 ? span.start() : null;
        final Integer charLength = text.bomLength() == 0 ? span.length() : null;
        final String snippet = options.snippets() && allowSnippet && span.length() > 0
                && span.length() <= MAX_SNIPPET_LENGTH ? text.slice(span.start(), span.end()) : null;
        final Region region = new Region(
                oneBased(startLineIndex),
                oneBased(lines.column(span.start(), ColumnUnit.UTF16)),
                oneBased(endLineIndex),
                oneBased(lines.column(span.end(), ColumnUnit.UTF16)),
                charOffset,
                charLength,
                snippet);
        final String firstLine = text.slice(lines.lineStart(startLineIndex), lines.lineContentEnd(startLineIndex));
        return new Location(artifact(unit, options), region, firstLine);
    }

    /**
     * Returns a deterministic absolute file URI for a configured source root.
     *
     * @param root normalized absolute source root
     * @return URI ending in a slash
     */
    @NotNull
    static String sourceRootUri(@NotNull final Path root) {
        final URI uri = ResourceId.file(root).toUri();
        final String text = java.util.Objects.requireNonNull(uri, "root URI").toASCIIString();
        return text.endsWith("/") ? text : text + '/';
    }

    /**
     * Writes an artifact location object.
     *
     * @param json destination writer
     * @param artifact frozen artifact
     */
    static void writeArtifact(@NotNull final JsonWriter json,
            @NotNull final Artifact artifact) {
        json.beginObject().name("uri").value(artifact.uri());
        if (artifact.uriBaseId() != null) {
            json.name("uriBaseId").value(artifact.uriBaseId());
        }
        json.endObject();
    }

    /**
     * Writes a physical location object.
     *
     * @param json destination writer
     * @param location frozen location
     * @param snippet whether a captured snippet may be emitted
     */
    static void writePhysicalLocation(@NotNull final JsonWriter json,
            @NotNull final Location location,
            final boolean snippet) {
        json.beginObject().name("artifactLocation");
        writeArtifact(json, location.artifact());
        json.name("region");
        writeRegion(json, location.region(), snippet);
        json.endObject();
    }

    /**
     * Writes a SARIF region object in required key order.
     *
     * @param json destination writer
     * @param region frozen region
     * @param snippet whether a captured snippet may be emitted
     */
    static void writeRegion(@NotNull final JsonWriter json,
            @NotNull final Region region,
            final boolean snippet) {
        json.beginObject()
                .name("startLine").value(region.startLine())
                .name("startColumn").value(region.startColumn())
                .name("endLine").value(region.endLine())
                .name("endColumn").value(region.endColumn());
        if (region.charOffset() != null) {
            json.name("charOffset").value(region.charOffset())
                    .name("charLength").value(region.charLength());
        }
        if (snippet && region.snippet() != null) {
            json.name("snippet").beginObject().name("text").value(region.snippet()).endObject();
        }
        json.endObject();
    }

    /**
     * Builds one artifact location according to source-root and resource precedence.
     *
     * @param unit source unit
     * @param options output options
     * @return frozen artifact location
     */
    @NotNull
    private static Artifact artifact(@NotNull final SourceUnit unit,
            @NotNull final SarifOptions options) {
        final ResourceId resource = unit.resource();
        if (resource != null) {
            final Path resourcePath = resource.toPath();
            final Path root = options.sourceRoot();
            if (resourcePath != null && root != null) {
                final Path normalized = resourcePath.toAbsolutePath().normalize();
                if (!normalized.equals(root) && normalized.startsWith(root)) {
                    return new Artifact(encodeRelativePath(root.relativize(normalized)), "SRCROOT", false);
                }
            }
            final URI uri = resource.toUri();
            if (uri != null) {
                return new Artifact(uri.toASCIIString(), null, false);
            }
        }
        return new Artifact(percentEncode(unit.name(), true), null, true);
    }

    /**
     * Percent-encodes every segment of a relative path and joins segments with slash.
     *
     * @param path relative path
     * @return portable relative URI
     */
    @NotNull
    private static String encodeRelativePath(@NotNull final Path path) {
        final StringBuilder result = new StringBuilder();
        for (final Path segment : path) {
            if (!result.isEmpty()) {
                result.append('/');
            }
            result.append(percentEncode(segment.toString(), false));
        }
        return result.toString();
    }

    /**
     * Percent-encodes text using UTF-8 bytes, replacing unpaired surrogates with U+FFFD.
     *
     * @param value text to encode
     * @param preserveSlash whether slash remains a path separator
     * @return URI-safe text
     */
    @NotNull
    private static String percentEncode(@NotNull final String value, final boolean preserveSlash) {
        final StringBuilder result = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            final char first = value.charAt(index);
            final int codePoint;
            if (Character.isHighSurrogate(first)
                    && index + 1 < value.length()
                    && Character.isLowSurrogate(value.charAt(index + 1))) {
                codePoint = Character.toCodePoint(first, value.charAt(++index));
            } else if (Character.isSurrogate(first)) {
                codePoint = 0xFFFD;
            } else {
                codePoint = first;
            }
            if (isUnreserved(codePoint) || preserveSlash && codePoint == '/') {
                result.appendCodePoint(codePoint);
            } else {
                appendPercentEncoded(result, codePoint);
            }
        }
        return result.toString();
    }

    /**
     * Reports whether an ASCII code point belongs to RFC 3986's unreserved set.
     *
     * @param codePoint candidate code point
     * @return whether it can appear verbatim
     */
    private static boolean isUnreserved(final int codePoint) {
        return codePoint >= 'A' && codePoint <= 'Z'
                || codePoint >= 'a' && codePoint <= 'z'
                || codePoint >= '0' && codePoint <= '9'
                || codePoint == '-' || codePoint == '.' || codePoint == '_' || codePoint == '~';
    }

    /**
     * Appends one code point as percent-encoded UTF-8 bytes.
     *
     * <p>The byte layout matches {@link SarifFingerprint}, whose WTF-8 encoder retains lone surrogates before
     * scalar encoding begins; change both layouts together.
     *
     * @param result destination
     * @param codePoint Unicode scalar value
     */
    private static void appendPercentEncoded(@NotNull final StringBuilder result,
            final int codePoint) {
        if (codePoint <= 0x7F) {
            appendByte(result, codePoint);
        } else if (codePoint <= 0x7FF) {
            appendByte(result, 0xC0 | codePoint >>> 6);
            appendByte(result, 0x80 | codePoint & 0x3F);
        } else if (codePoint <= 0xFFFF) {
            appendByte(result, 0xE0 | codePoint >>> 12);
            appendByte(result, 0x80 | codePoint >>> 6 & 0x3F);
            appendByte(result, 0x80 | codePoint & 0x3F);
        } else {
            appendByte(result, 0xF0 | codePoint >>> 18);
            appendByte(result, 0x80 | codePoint >>> 12 & 0x3F);
            appendByte(result, 0x80 | codePoint >>> 6 & 0x3F);
            appendByte(result, 0x80 | codePoint & 0x3F);
        }
    }

    /**
     * Appends one percent-encoded byte.
     *
     * @param result destination
     * @param value unsigned byte value
     */
    private static void appendByte(@NotNull final StringBuilder result, final int value) {
        result.append('%').append(HEX[value >>> 4 & 0xF]).append(HEX[value & 0xF]);
    }

    /**
     * Converts a zero-based position to one-based form without integer overflow.
     *
     * @param value non-negative position
     * @return one-based saturated position
     */
    private static int oneBased(final int value) {
        return value == Integer.MAX_VALUE ? Integer.MAX_VALUE : value + 1;
    }

    /**
     * Holds one emitted artifact reference.
     *
     * @param uri emitted URI text
     * @param uriBaseId optional SARIF base id
     * @param virtual whether the location has no external resource
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Artifact(@NotNull String uri, @Nullable String uriBaseId, boolean virtual) {
    }

    /**
     * Holds one emitted UTF-16 region and optional source content.
     *
     * @param startLine one-based start line
     * @param startColumn one-based UTF-16 start column
     * @param endLine one-based end line
     * @param endColumn one-based UTF-16 end column
     * @param charOffset optional zero-based file offset
     * @param charLength optional UTF-16 length
     * @param snippet optional exact region text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Region(int startLine,
            int startColumn,
            int endLine,
            int endColumn,
            @Nullable Integer charOffset,
            @Nullable Integer charLength,
            @Nullable String snippet) {
    }

    /**
     * Holds one frozen artifact and region plus fingerprint source-line text.
     *
     * @param artifact artifact reference
     * @param region UTF-16 region
     * @param firstLine complete first physical line without its terminator
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Location(@NotNull Artifact artifact, @NotNull Region region, @NotNull String firstLine) {
    }

    /**
     * Pairs a possibly omitted display location with its provenance frames.
     *
     * @param location frozen display location, or {@code null}
     * @param resolved provenance resolution
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ResolvedLocation(@Nullable Location location, @NotNull ResolvedSpan resolved) {
    }
}
