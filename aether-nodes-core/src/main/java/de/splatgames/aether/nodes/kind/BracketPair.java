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

package de.splatgames.aether.nodes.kind;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Pairs distinct opening and closing token kinds from one registry.
 *
 * <p>The component list is the complete stable shape of the value. Component equality uses syntax-kind identity, so two
 * pairs compare equal only when they contain the same interned kind objects in the same roles. Instances are immutable
 * and thread-safe.
 *
 * @param open the opening token kind
 * @param close the closing token kind
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Vocabulary#brackets()
 * @see Vocabulary#closerOf(SyntaxKind)
 */
public record BracketPair(@NotNull SyntaxKind open, @NotNull SyntaxKind close) {

    /**
     * Validates and creates a bracket pair.
     *
     * @throws NullPointerException if {@code open} or {@code close} is {@code null}
     * @throws IllegalArgumentException if the kinds are identical, belong to different registries, or either is not a
     *         token kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BracketPair {
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(close, "close");
        if (open == close) {
            throw new IllegalArgumentException(
                    "bracket pair needs two distinct kinds: " + open.qualifiedName());
        }
        if (open.registry() != close.registry()) {
            throw new IllegalArgumentException(
                    "bracket kinds " + open.qualifiedName() + " and " + close.qualifiedName()
                            + " belong to different registries");
        }
        if (!open.isToken()) {
            throw new IllegalArgumentException(
                    "bracket kind " + open.qualifiedName() + " is not a token kind");
        }
        if (!close.isToken()) {
            throw new IllegalArgumentException(
                    "bracket kind " + close.qualifiedName() + " is not a token kind");
        }
    }
}
