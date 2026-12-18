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

package de.splatgames.aether.nodes.ide.structure;

import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Objects;

/**
 * Describes a source range that navigates to one workspace or external target.
 *
 * <p>Exactly one target form is present. A workspace target uses a canonical {@link VfsPath}; an external target is an
 * absolute URI string. Relative external references are rejected because link resolution is not part of the feature.
 * Instances are immutable and thread-safe.
 *
 * @param range the clickable half-open UTF-16 range
 * @param target the workspace target, or {@code null} for an external target
 * @param externalUri the absolute external URI, or {@code null} for a workspace target
 * @param tooltip optional presentation text
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentLinkProvider
 */
public record DocumentLink(@NotNull TextRange range,
                           @Nullable VfsPath target,
                           @Nullable String externalUri,
                           @Nullable String tooltip) {

    /**
     * Validates the required range and exclusive target choice.
     *
     * @throws NullPointerException if {@code range} is {@code null}
     * @throws IllegalArgumentException if both or neither target forms are present, or the external URI is invalid or
     *                                  relative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentLink {
        Objects.requireNonNull(range, "range");
        if ((target == null) == (externalUri == null)) {
            throw new IllegalArgumentException("a document link needs exactly one of target and externalUri");
        }
        if (externalUri != null) {
            final URI parsed = parseExternalUri(externalUri);
            if (!parsed.isAbsolute()) {
                throw new IllegalArgumentException("external URI must be absolute: " + bounded(externalUri));
            }
        }
    }

    /**
     * Parses an external URI and converts checked syntax failure to the value contract.
     *
     * @param value the external URI spelling
     * @return the parsed URI
     * @throws IllegalArgumentException if the spelling is not an RFC 2396 URI
     */
    @NotNull
    private static URI parseExternalUri(@NotNull final String value) {
        try {
            return new URI(value);
        } catch (final URISyntaxException exception) {
            throw new IllegalArgumentException("invalid external URI: " + bounded(value), exception);
        }
    }

    /**
     * Bounds an invalid URI for an exception message without splitting a surrogate pair.
     *
     * @param value the rejected URI spelling
     * @return at most 64 UTF-16 units, including a truncation marker
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        int end = 61;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
