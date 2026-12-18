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
package de.splatgames.aether.nodes.lsp.convert;

import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.NotNull;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Objects;

/**
 * Canonicalizes protocol document URIs into virtual-file paths and renders paths as URIs.
 *
 * <p>Equal paths identify the same document even when clients use equivalent URI spellings. Canonicalization delegates
 * exclusively to {@link ResourceId#of(URI)} and never resolves file-system paths. Rendering should be avoided when a
 * client's original URI is available: a raw undecodable path such as {@code file:///a%C3/b} cannot round-trip and is
 * rendered as {@code file:///a%25C3/b}. Methods are pure, thread-safe and linear in URI length.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=documentUriCanonicalization :
 * final de.splatgames.aether.nodes.ide.VfsPath path =
 *         DocumentUris.toPath("file:///ws/c%C3%A4.tiny");
 * return path.value() + ":" + DocumentUris.toUri(path);
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DocumentUris {

    /**
     * Maximum untrusted URI length included in an exception.
     */
    private static final int MAX_URI_TEXT = 300;

    /**
     * Maximum parser-failure text included after the URI context.
     */
    private static final int MAX_FAILURE_TEXT = 100;

    /**
     * Prevents construction of a static utility class.
     */
    private DocumentUris() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses and canonicalizes a document URI.
     *
     * @param uri exact URI text received from a protocol peer
     * @return canonical virtual-file path
     * @throws NullPointerException if {@code uri} is {@code null}
     * @throws IllegalArgumentException if the text is not a supported absolute document URI
     */
    @NotNull
    public static VfsPath toPath(@NotNull final String uri) {
        Objects.requireNonNull(uri, "uri");
        try {
            return VfsPath.of(ResourceId.of(new URI(uri)));
        } catch (final URISyntaxException | IllegalArgumentException failure) {
            throw new IllegalArgumentException(bounded(uri, MAX_URI_TEXT) + " is not a valid document URI: "
                    + bounded(String.valueOf(failure.getMessage()), MAX_FAILURE_TEXT), failure);
        }
    }

    /**
     * Renders a virtual-file path as a URI.
     *
     * <p>The path's resource URI is used where representable. Virtual identifiers and values with unpaired surrogates
     * retain the exact path value. Prefer the client's original URI for paths named by that client.
     *
     * @param path canonical virtual-file path
     * @return URI spelling of the path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public static String toUri(@NotNull final VfsPath path) {
        Objects.requireNonNull(path, "path");
        final URI uri = path.resource().toUri();
        return uri == null ? path.value() : uri.toString();
    }

    /**
     * Bounds untrusted text without splitting a surrogate pair.
     *
     * <p>The same local form occurs at different limits in
     * {@code de.splatgames.aether.nodes.lsp.LaunchArguments} and
     * {@code de.splatgames.aether.nodes.lsp.internal.ClientChannel}.
     *
     * @param value text to bound
     * @param maximum maximum retained UTF-16 length
     * @return original text or a prefix followed by an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String value, final int maximum) {
        if (value.length() <= maximum) {
            return value;
        }
        int end = maximum;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
