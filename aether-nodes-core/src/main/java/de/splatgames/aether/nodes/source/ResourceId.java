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

package de.splatgames.aether.nodes.source;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * Identifies a source resource by a deterministic canonical string.
 *
 * <h2>Canonical form</h2>
 * Every id has the form {@code scheme:rest}, with a lower-case ASCII scheme. {@link #parse(String)} preserves the rest
 * exactly. File ids use decoded absolute slash-separated paths: authorities and Windows drive letters are lower-case,
 * while path names preserve case and characters such as spaces and percent signs. {@link #file(Path)} normalizes
 * components without resolving symbolic links or consulting file contents. It does not append a trailing slash for a
 * directory;
 * {@link #parent()} returns directory ids that do end in a slash.
 *
 * <h2>Resolution</h2>
 * An id is hierarchical when its rest begins with {@code /}. {@link #resolve(String)} resolves a decoded path reference
 * and removes dot segments without I/O. A leading slash replaces the path, backslash is an ordinary character and
 * attempts to walk above the root are discarded. To keep a resolved no-authority path beginning with {@code //} from
 * becoming an authority, its canonical spelling inserts {@code /.} after the scheme delimiter. Opaque ids have neither
 * a parent nor resolvable children.
 *
 * <h2>URI and path conversion</h2>
 * {@link #toUri()} percent-encodes file paths as UTF-8 while preserving unreserved characters, path separators and a
 * drive-letter colon. It returns {@code null} for virtual ids, malformed URI syntax or unpaired surrogates. {@link
 * #toPath()} additionally returns {@code null} when the runtime has no matching file-system representation. Conversion
 * performs no resource I/O.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=resourceIds :
 * final ResourceId app = ResourceId.parse("file:///project/conf/app.cfg");
 * final List<String> identities = List.of(
 *         Objects.requireNonNull(app.resolve("../shared/net.cfg")).canonical(),
 *         Objects.requireNonNull(app.parent()).canonical(),
 *         app.displayName());
 * // ["file:///project/shared/net.cfg", "file:///project/conf/", "app.cfg"]
 * return identities;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceUnit#resource()
 */
public final class ResourceId implements Comparable<ResourceId> {

    /**
     * Upper-case digits used for deterministic percent encoding.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * The complete canonical identity.
     */
    @NotNull
    private final String canonical;

    /**
     * Index of the colon terminating the scheme.
     */
    private final int schemeLength;

    /**
     * Stores a canonical value whose scheme has already been validated.
     *
     * @param canonical the complete canonical identity
     * @param schemeLength the index of the scheme delimiter
     */
    private ResourceId(@NotNull final String canonical, final int schemeLength) {
        this.canonical = canonical;
        this.schemeLength = schemeLength;
    }

    /**
     * Parses an already canonical resource identity.
     *
     * <p>The scheme must match {@code [a-z][a-z0-9+.-]*}. The remainder is preserved verbatim and may be empty or
     * contain arbitrary UTF-16 code units. No path, percent or case normalization is performed.
     *
     * @param canonical the canonical {@code scheme:rest} string
     * @return a new resource id preserving the supplied string
     * @throws NullPointerException if {@code canonical} is {@code null}
     * @throws IllegalArgumentException if the string has no valid lower-case ASCII scheme
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ResourceId parse(@NotNull final String canonical) {
        Objects.requireNonNull(canonical, "canonical");
        final int delimiter = canonical.indexOf(':');
        if (!hasValidScheme(canonical, delimiter)) {
            throw new IllegalArgumentException(
                    "invalid resource id " + quote(canonical)
                            + ": expected scheme:rest with a scheme matching [a-z][a-z0-9+.-]*");
        }
        return new ResourceId(canonical, delimiter);
    }

    /**
     * Creates a canonical id for a path on the default file-system provider.
     *
     * <p>A relative path is resolved against the JVM working directory. The absolute path is lexically normalized, but
     * no real-path resolution, symbolic-link handling or file-system query is performed. Path names remain decoded.
     *
     * @param path the default-provider path to identify
     * @return a new decoded canonical file id
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path does not use the {@code file} provider or has an unsupported root
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ResourceId file(@NotNull final Path path) {
        Objects.requireNonNull(path, "path");
        final String providerScheme = path.getFileSystem().provider().getScheme();
        if (!"file".equals(providerScheme)) {
            throw new IllegalArgumentException("path does not belong to the default file system: " + providerScheme);
        }

        final Path absolute = path.toAbsolutePath().normalize();
        final Path rootPath = absolute.getRoot();
        final String root = rootPath == null ? "" : rootPath.toString();
        final String names = joinNames(absolute);
        final String value;
        if ("/".equals(root)) {
            value = "file:///" + names;
        } else if (isDriveRoot(root)) {
            value = "file:///" + toLowerAscii(root.charAt(0)) + ":/" + names;
        } else if (root.startsWith("\\\\")) {
            value = canonicalUnc(root, names);
        } else {
            throw new IllegalArgumentException("unsupported path root: " + root);
        }
        return new ResourceId(value, "file".length());
    }

    /**
     * Creates a canonical identity from a URI.
     *
     * <p>The scheme is lower-cased using locale-independent rules. File URIs must be hierarchical and carry no query or
     * fragment; their authority is lower-cased and {@code localhost} is removed. Valid UTF-8 percent escapes in the
     * path are decoded. If any escape run is invalid UTF-8, the complete raw path is retained instead. A drive-shaped
     * first component is lower-cased only when the default file-system provider uses Windows path separators; on other
     * providers it is a case-sensitive directory name.
     *
     * @param uri the URI to canonicalize
     * @return a new canonical resource id
     * @throws NullPointerException if {@code uri} is {@code null}
     * @throws IllegalArgumentException if the URI has no scheme or a file URI is opaque, queried or fragmented
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ResourceId of(@NotNull final URI uri) {
        Objects.requireNonNull(uri, "uri");
        final String uriScheme = uri.getScheme();
        if (uriScheme == null) {
            throw new IllegalArgumentException("URI has no scheme: " + uri);
        }
        final String scheme = uriScheme.toLowerCase(Locale.ROOT);
        if (!"file".equals(scheme)) {
            final String uriText = uri.toString();
            final String value = scheme + ":" + uriText.substring(uriText.indexOf(':') + 1);
            return new ResourceId(value, scheme.length());
        }

        if (uri.isOpaque()) {
            throw new IllegalArgumentException("file URI is not hierarchical: " + uri);
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("file URI must not have a query or fragment: " + uri);
        }

        final String rawAuthority = uri.getRawAuthority();
        String authority = rawAuthority == null ? "" : rawAuthority.toLowerCase(Locale.ROOT);
        if ("localhost".equals(authority)) {
            authority = "";
        }
        final String rawPath = uri.getRawPath();
        String path = decodePathStrict(rawPath == null ? "" : rawPath);
        if (path.isEmpty()) {
            path = "/";
        }
        if (hasWindowsDrivePrefix(path)) {
            path = "/" + toLowerAscii(path.charAt(1)) + path.substring(2);
        }
        return new ResourceId("file://" + authority + path, "file".length());
    }

    /**
     * Creates an opaque identity for source text with no external resource.
     *
     * @param name the arbitrary virtual name; an empty name is allowed
     * @return a new id with canonical form {@code virtual:name}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ResourceId virtual(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return new ResourceId("virtual:" + name, "virtual".length());
    }

    /**
     * Returns the complete canonical identity.
     *
     * @return the exact canonical string used for equality and ordering
     */
    @NotNull
    @Contract(pure = true)
    public String canonical() {
        return this.canonical;
    }

    /**
     * Returns the lower-case scheme.
     *
     * @return the characters preceding the first colon
     */
    @NotNull
    @Contract(pure = true)
    public String scheme() {
        return this.canonical.substring(0, this.schemeLength);
    }

    /**
     * Reports whether the rest begins with a slash and therefore has path semantics.
     *
     * @return {@code true} when {@link #parent()} and {@link #resolve(String)} can operate on the id
     */
    @Contract(pure = true)
    public boolean isHierarchical() {
        final int rest = this.schemeLength + 1;
        return rest < this.canonical.length() && this.canonical.charAt(rest) == '/';
    }

    /**
     * Returns a concise name suitable for user-facing locations.
     *
     * <p>For a hierarchical id, the last non-empty path component is returned. For an opaque id, the complete rest is
     * returned. If neither form has a non-empty name, the canonical identity itself is returned.
     *
     * @return the last path component, opaque rest or complete canonical identity
     */
    @NotNull
    @Contract(pure = true)
    public String displayName() {
        if (!this.isHierarchical()) {
            final String rest = this.canonical.substring(this.schemeLength + 1);
            return rest.isEmpty() ? this.canonical : rest;
        }
        final String path = this.path();
        int end = path.length();
        while (end > 0 && path.charAt(end - 1) == '/') {
            end--;
        }
        final String trimmed = path.substring(0, end);
        final int slash = trimmed.lastIndexOf('/');
        final String last = trimmed.substring(slash + 1);
        return last.isEmpty() ? this.canonical : last;
    }

    /**
     * Converts the identity to a URI when it has a representable URI form.
     *
     * @return a URI, or {@code null} for virtual ids, malformed syntax or an unpaired file-path surrogate
     */
    @Nullable
    @Contract(pure = true)
    public URI toUri() {
        if ("virtual".equals(this.scheme())) {
            return null;
        }
        if ("file".equals(this.scheme()) && this.isHierarchical()) {
            final String encodedPath = encodeFilePath(this.path());
            if (encodedPath == null) {
                return null;
            }
            final String value = this.hasAuthority()
                    ? "file://" + this.authority() + encodedPath
                    : "file:" + encodedPath;
            try {
                return URI.create(value);
            } catch (final IllegalArgumentException ignored) {
                return null;
            }
        }
        try {
            return new URI(this.canonical);
        } catch (final URISyntaxException ignored) {
            return null;
        }
    }

    /**
     * Converts a file identity to a path supported by the running JVM.
     *
     * <p>The conversion performs no I/O. In particular, an authority that the default provider cannot represent causes
     * a {@code null} result rather than an exception.
     *
     * @return the decoded file path, or {@code null} when conversion is unsupported or invalid
     */
    @Nullable
    @Contract(pure = true)
    public Path toPath() {
        if (!"file".equals(this.scheme())) {
            return null;
        }
        final URI uri = this.toUri();
        if (uri == null) {
            return null;
        }
        try {
            return Path.of(uri);
        } catch (final IllegalArgumentException | FileSystemNotFoundException ignored) {
            return null;
        }
    }

    /**
     * Returns the containing hierarchical resource.
     *
     * <p>A returned directory identity always ends with {@code /}. A root, an authority without a path and an opaque id
     * have no parent.
     *
     * @return the parent id, or {@code null} when no parent exists
     */
    @Nullable
    @Contract(pure = true)
    public ResourceId parent() {
        if (!this.isHierarchical()) {
            return null;
        }
        final String path = this.path();
        if (path.isEmpty() || "/".equals(path)) {
            return null;
        }
        final String trimmed = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        final int slash = trimmed.lastIndexOf('/');
        if (slash < 0) {
            return null;
        }
        final String parentPath = trimmed.substring(0, slash + 1);
        return this.withPath(parentPath);
    }

    /**
     * Resolves a decoded path reference against a hierarchical identity.
     *
     * <p>An empty reference returns the same object. The reference is never interpreted as a URI: colons, percent
     * signs, query markers, fragments and backslashes are ordinary path characters. Resolution removes dot segments
     * before adding any necessary structural guard and does not perform I/O.
     *
     * @param relative the decoded path reference
     * @return the resolved id, or {@code null} when this id is opaque
     * @throws NullPointerException if {@code relative} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public ResourceId resolve(@NotNull final String relative) {
        Objects.requireNonNull(relative, "relative");
        if (!this.isHierarchical()) {
            return null;
        }
        if (relative.isEmpty()) {
            return this;
        }

        final String newPath;
        if (relative.charAt(0) == '/') {
            newPath = removeDotSegments(relative);
        } else {
            final String basePath = this.path();
            final String merged;
            if (this.hasAuthority() && basePath.isEmpty()) {
                merged = "/" + relative;
            } else {
                final int slash = basePath.lastIndexOf('/');
                merged = basePath.substring(0, slash + 1) + relative;
            }
            newPath = removeDotSegments(merged);
        }
        return this.withPath(newPath);
    }

    /**
     * Compares canonical strings in UTF-16 code-unit order.
     *
     * @param other the resource id to compare
     * @return the result of comparing the canonical strings
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public int compareTo(@NotNull final ResourceId other) {
        Objects.requireNonNull(other, "other");
        return this.canonical.compareTo(other.canonical);
    }

    /**
     * Compares resource identities by their complete canonical strings.
     *
     * @param other the value to compare
     * @return {@code true} if {@code other} is a resource id with the same canonical string
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other
                || (other instanceof final ResourceId that && this.canonical.equals(that.canonical));
    }

    /**
     * Returns the hash of the canonical string.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.canonical.hashCode();
    }

    /**
     * Returns the canonical identity without decoration.
     *
     * @return the same string as {@link #canonical()}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return this.canonical;
    }

    /**
     * Reports whether a delimiter index ends a valid lower-case ASCII scheme.
     *
     * @param value the candidate canonical string
     * @param delimiter the first colon index
     * @return {@code true} if the prefix matches the scheme grammar
     */
    private static boolean hasValidScheme(@NotNull final String value, final int delimiter) {
        if (delimiter <= 0 || !isLowerAscii(value.charAt(0))) {
            return false;
        }
        for (int index = 1; index < delimiter; index++) {
            final char character = value.charAt(index);
            if (!isLowerAscii(character) && !isAsciiDigit(character)
                    && character != '+' && character != '.' && character != '-') {
                return false;
            }
        }
        return true;
    }

    /**
     * Quotes a bounded prefix for validation errors.
     *
     * @param value the invalid value
     * @return at most one hundred UTF-16 units surrounded by quotes and followed by an ellipsis when truncated
     */
    @NotNull
    private static String quote(@NotNull final String value) {
        final int end = Math.min(100, value.length());
        return "\"" + value.substring(0, end) + (value.length() > end ? "..." : "") + "\"";
    }

    /**
     * Joins normalized path names with forward slashes without reading the file system.
     *
     * @param path the absolute normalized path
     * @return the path-name sequence without its root
     */
    @NotNull
    private static String joinNames(@NotNull final Path path) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < path.getNameCount(); index++) {
            if (index > 0) {
                result.append('/');
            }
            result.append(path.getName(index));
        }
        return result.toString();
    }

    /**
     * Reports whether a provider root has the documented drive-root shape.
     *
     * @param root the provider root text
     * @return {@code true} for an ASCII drive letter, colon and backslash
     */
    private static boolean isDriveRoot(@NotNull final String root) {
        return root.length() == 3 && isAsciiLetter(root.charAt(0)) && root.charAt(1) == ':'
                && root.charAt(2) == '\\';
    }

    /**
     * Formats a Windows UNC root as a lower-cased authority and case-preserving share path.
     *
     * @param root the provider root beginning with two backslashes
     * @param names the path names below the root
     * @return a canonical file identity
     * @throws IllegalArgumentException if the provider returned an unsupported UNC root
     */
    @NotNull
    private static String canonicalUnc(@NotNull final String root, @NotNull final String names) {
        final String withoutPrefix = root.substring(2);
        final int serverEnd = withoutPrefix.indexOf('\\');
        final int shareEnd = serverEnd < 0 ? -1 : withoutPrefix.indexOf('\\', serverEnd + 1);
        if (serverEnd <= 0) {
            throw new IllegalArgumentException("unsupported path root: " + root);
        }
        final String server = withoutPrefix.substring(0, serverEnd).toLowerCase(Locale.ROOT);
        final String share = shareEnd < 0
                ? withoutPrefix.substring(serverEnd + 1)
                : withoutPrefix.substring(serverEnd + 1, shareEnd);
        if (share.isEmpty()) {
            throw new IllegalArgumentException("unsupported path root: " + root);
        }
        return "file://" + server + "/" + share + "/" + names;
    }

    /**
     * Decodes maximal percent-escaped byte runs with a strict UTF-8 decoder.
     *
     * @param rawPath the URI raw path
     * @return the decoded path, or the complete raw path when any escaped run is invalid UTF-8
     */
    @NotNull
    private static String decodePathStrict(@NotNull final String rawPath) {
        final StringBuilder result = new StringBuilder(rawPath.length());
        int cursor = 0;
        while (cursor < rawPath.length()) {
            if (rawPath.charAt(cursor) != '%') {
                result.append(rawPath.charAt(cursor));
                cursor++;
                continue;
            }
            final int runStart = cursor;
            int count = 0;
            while (cursor + 2 < rawPath.length() && rawPath.charAt(cursor) == '%') {
                cursor += 3;
                count++;
            }
            final byte[] bytes = new byte[count];
            for (int index = 0; index < count; index++) {
                final int escape = runStart + index * 3;
                bytes[index] = (byte) ((hexValue(rawPath.charAt(escape + 1)) << 4)
                        | hexValue(rawPath.charAt(escape + 2)));
            }
            try {
                result.append(StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes)));
            } catch (final CharacterCodingException ignored) {
                return rawPath;
            }
        }
        return result.toString();
    }

    /**
     * Converts one hexadecimal digit accepted by URI parsing.
     *
     * @param character the hexadecimal digit
     * @return its value from zero through fifteen
     */
    private static int hexValue(final char character) {
        if (character >= '0' && character <= '9') {
            return character - '0';
        }
        if (character >= 'A' && character <= 'F') {
            return character - 'A' + 10;
        }
        return character - 'a' + 10;
    }

    /**
     * Reports whether a decoded path starts with an absolute drive component.
     *
     * @param path the decoded path
     * @return {@code true} for {@code /x:} followed by the end or a slash
     */
    private static boolean hasDrivePrefix(@NotNull final String path) {
        return path.length() >= 3 && path.charAt(0) == '/' && isAsciiLetter(path.charAt(1))
                && path.charAt(2) == ':' && (path.length() == 3 || path.charAt(3) == '/');
    }

    /**
     * Reports whether a decoded path names a drive on the default Windows file-system provider.
     *
     * <p>On other providers, a component such as {@code C:} is an ordinary case-sensitive directory name and must not
     * be normalized as a drive.
     *
     * @param path the decoded path
     * @return {@code true} when the path has a drive prefix and the default provider uses backslash separators
     */
    private static boolean hasWindowsDrivePrefix(@NotNull final String path) {
        return hasDrivePrefix(path) && "\\".equals(FileSystems.getDefault().getSeparator());
    }

    /**
     * Encodes a decoded file path to ASCII URI-path bytes.
     *
     * @param path the decoded canonical path
     * @return the percent-encoded path, or {@code null} when the input has an unpaired surrogate
     */
    @Nullable
    private static String encodeFilePath(@NotNull final String path) {
        final ByteBuffer encoded;
        try {
            encoded = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(path));
        } catch (final CharacterCodingException ignored) {
            return null;
        }

        final boolean driveColon = hasDrivePrefix(path);
        final StringBuilder result = new StringBuilder(encoded.remaining());
        int index = 0;
        while (encoded.hasRemaining()) {
            final int value = encoded.get() & 0xFF;
            if (isUnreservedByte(value) || value == '/' || (driveColon && index == 2 && value == ':')) {
                result.append((char) value);
            } else {
                result.append('%');
                result.append(HEX[value >>> 4]);
                result.append(HEX[value & 0x0F]);
            }
            index++;
        }
        return result.toString();
    }

    /**
     * Reports whether an ASCII byte is unreserved by URI syntax.
     *
     * @param value the unsigned byte value
     * @return {@code true} for letters, digits, hyphen, period, underscore or tilde
     */
    private static boolean isUnreservedByte(final int value) {
        return (value >= 'A' && value <= 'Z') || (value >= 'a' && value <= 'z')
                || (value >= '0' && value <= '9') || value == '-' || value == '.' || value == '_' || value == '~';
    }

    /**
     * Reports whether the canonical rest starts with an authority marker.
     *
     * @return {@code true} when the hierarchical form starts with two slashes
     */
    private boolean hasAuthority() {
        final int rest = this.schemeLength + 1;
        return rest + 1 < this.canonical.length()
                && this.canonical.charAt(rest) == '/' && this.canonical.charAt(rest + 1) == '/';
    }

    /**
     * Returns the authority between the double slash and the path.
     *
     * @return the authority, possibly empty
     */
    @NotNull
    private String authority() {
        final int start = this.schemeLength + 3;
        final int slash = this.canonical.indexOf('/', start);
        return slash < 0 ? this.canonical.substring(start) : this.canonical.substring(start, slash);
    }

    /**
     * Returns the decoded hierarchical path after any authority.
     *
     * @return the path, possibly empty
     */
    @NotNull
    private String path() {
        final int rest = this.schemeLength + 1;
        if (!this.hasAuthority()) {
            return this.canonical.substring(rest);
        }
        final int start = rest + 2;
        final int slash = this.canonical.indexOf('/', start);
        return slash < 0 ? "" : this.canonical.substring(slash);
    }

    /**
     * Replaces the path while preserving this scheme and authority form.
     *
     * <p>A no-authority path that begins with two slashes gains a {@code /.} guard so that the canonical structure does
     * not reinterpret its first component as an authority.
     *
     * @param path the replacement decoded path
     * @return a new identity with the replacement path
     */
    @NotNull
    private ResourceId withPath(@NotNull final String path) {
        final boolean authority = this.hasAuthority();
        final String prefix = authority ? this.scheme() + "://" + this.authority() : this.scheme() + ":";
        final String escapedPath = !authority && path.startsWith("//") ? "/." + path : path;
        return new ResourceId(prefix + escapedPath, this.schemeLength);
    }

    /**
     * Removes dot segments with the iterative RFC path-buffer algorithm.
     *
     * @param input the decoded path to normalize
     * @return the path with complete {@code .} and {@code ..} segments removed
     */
    @NotNull
    private static String removeDotSegments(@NotNull final String input) {
        final StringBuilder output = new StringBuilder(input.length());
        int[] previousLengths = new int[Math.min(16, input.length())];
        int segmentCount = 0;
        int cursor = 0;
        while (cursor < input.length()) {
            if (input.startsWith("../", cursor)) {
                cursor += 3;
            } else if (input.startsWith("./", cursor)) {
                cursor += 2;
            } else if (input.startsWith("/./", cursor)) {
                cursor += 2;
            } else if (input.startsWith("/.", cursor) && cursor + 2 == input.length()) {
                output.append('/');
                cursor += 2;
            } else if (input.startsWith("/../", cursor)) {
                if (segmentCount > 0) {
                    output.setLength(previousLengths[--segmentCount]);
                }
                cursor += 3;
            } else if (input.startsWith("/..", cursor) && cursor + 3 == input.length()) {
                if (segmentCount > 0) {
                    output.setLength(previousLengths[--segmentCount]);
                }
                output.append('/');
                cursor += 3;
            } else if (input.startsWith("..", cursor) && cursor + 2 == input.length()) {
                cursor += 2;
            } else if (input.charAt(cursor) == '.' && cursor + 1 == input.length()) {
                cursor++;
            } else {
                if (segmentCount == previousLengths.length) {
                    previousLengths = Arrays.copyOf(previousLengths, Math.max(1, segmentCount * 2));
                }
                previousLengths[segmentCount++] = output.length();
                final int searchFrom = input.charAt(cursor) == '/' ? cursor + 1 : cursor;
                final int slash = input.indexOf('/', searchFrom);
                final int end = slash < 0 ? input.length() : slash;
                output.append(input, cursor, end);
                cursor = end;
            }
        }
        return output.toString();
    }

    /**
     * Reports whether a character is a lower-case ASCII letter.
     *
     * @param character the character to inspect
     * @return {@code true} for {@code a} through {@code z}
     */
    private static boolean isLowerAscii(final char character) {
        return character >= 'a' && character <= 'z';
    }

    /**
     * Reports whether a character is an ASCII letter in either case.
     *
     * @param character the character to inspect
     * @return {@code true} for an ASCII letter
     */
    private static boolean isAsciiLetter(final char character) {
        return (character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z');
    }

    /**
     * Reports whether a character is an ASCII decimal digit.
     *
     * @param character the character to inspect
     * @return {@code true} for {@code 0} through {@code 9}
     */
    private static boolean isAsciiDigit(final char character) {
        return character >= '0' && character <= '9';
    }

    /**
     * Lower-cases one ASCII drive letter without locale rules.
     *
     * @param character the ASCII letter
     * @return the lower-case ASCII letter
     */
    private static char toLowerAscii(final char character) {
        return character >= 'A' && character <= 'Z' ? (char) (character + ('a' - 'A')) : character;
    }
}
