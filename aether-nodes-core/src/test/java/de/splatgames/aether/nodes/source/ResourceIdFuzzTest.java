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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Objects;

/**
 * Fuzzes resource-id parsing, resolution and URI round-trip invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResourceIdFuzzTest {

    @FuzzTest
    @DisplayName("resource identities preserve canonical text and total conversion operations")
    void resourceIdInvariants(@NotNull final FuzzedDataProvider data) {
        final String canonical = data.consumeString(4_096);
        final String relative = data.consumeRemainingAsString();
        final ResourceId parsed = tryParse(canonical);
        if (parsed != null) {
            if (!ResourceId.parse(parsed.canonical()).equals(parsed)) {
                throw new AssertionError("canonical parse did not round trip");
            }
            parsed.displayName();
            parsed.toUri();
            parsed.toPath();
            parsed.parent();
            final ResourceId resolved = parsed.resolve(relative);
            if (parsed.isHierarchical()) {
                if (resolved == null || !ResourceId.parse(resolved.canonical()).equals(resolved)) {
                    throw new AssertionError("hierarchical resolution did not produce a canonical id");
                }
            } else if (resolved != null) {
                throw new AssertionError("opaque id resolved a child");
            }
        }

        final ResourceId virtual = ResourceId.virtual(canonical);
        if (!virtual.canonical().equals("virtual:" + canonical)) {
            throw new AssertionError("virtual identity changed its name");
        }

        final URI uri = tryUri(relative);
        if (uri != null) {
            final ResourceId fromUri = tryFromUri(uri);
            if (fromUri != null && "file".equals(fromUri.scheme())) {
                final URI encoded = fromUri.toUri();
                if (encoded != null && !ResourceId.of(encoded).equals(fromUri)) {
                    throw new AssertionError("canonical file URI did not round trip");
                }
            }
        }
    }

    /**
     * Parses a canonical string while treating documented misuse as rejected fuzz input.
     *
     * @param value the arbitrary canonical candidate
     * @return the parsed id, or {@code null} when the scheme is invalid
     */
    @Nullable
    private static ResourceId tryParse(@NotNull final String value) {
        try {
            return ResourceId.parse(value);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Parses arbitrary URI syntax without hiding any exception other than its checked syntax failure.
     *
     * @param value the arbitrary URI candidate
     * @return the parsed URI, or {@code null} for invalid syntax
     */
    @Nullable
    private static URI tryUri(@NotNull final String value) {
        try {
            return new URI(value);
        } catch (final URISyntaxException ignored) {
            return null;
        }
    }

    /**
     * Canonicalizes a URI while treating documented misuse as rejected fuzz input.
     *
     * @param uri the syntactically valid URI
     * @return the canonical id, or {@code null} for a missing scheme or invalid file shape
     */
    @Nullable
    private static ResourceId tryFromUri(@NotNull final URI uri) {
        Objects.requireNonNull(uri, "uri");
        try {
            return ResourceId.of(uri);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }
}
