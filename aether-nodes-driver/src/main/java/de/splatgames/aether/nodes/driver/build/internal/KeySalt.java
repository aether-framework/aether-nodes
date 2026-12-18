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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.driver.cache.ActionKey;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds build-wide compiler identity and user-contributed action-key material.
 *
 * <p>Values are immutable and thread-safe. Material descriptions are explanatory only; the material digest enters every
 * compile action key.
 *
 * @param framework framework build identity
 * @param language compiler language identity
 * @param version compiler version identity
 * @param implementation compiler implementation content digest
 * @param material digest of contributed key material
 * @param materialDescription canonical key-writer lines for explanation output
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record KeySalt(@NotNull String framework,
        @NotNull String language,
        @NotNull String version,
        @NotNull Digest implementation,
        @NotNull Digest material,
        @NotNull @Unmodifiable List<String> materialDescription) {

    /**
     * Validates identity text and snapshots explanatory lines.
     *
     * @throws NullPointerException if a component or description line is {@code null}
     * @throws IllegalArgumentException if an identity string is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeySalt {
        requireText(framework, "framework");
        requireText(language, "language");
        requireText(version, "version");
        Objects.requireNonNull(implementation, "implementation");
        Objects.requireNonNull(material, "material");
        materialDescription = List.copyOf(
                Objects.requireNonNull(materialDescription, "materialDescription"));
    }

    /**
     * Creates identity salt with empty contributed key material.
     *
     * @param framework non-empty framework identity
     * @param language non-empty language identity
     * @param version non-empty compiler version
     * @param implementation compiler implementation digest
     * @return immutable salt using the empty version-one material domain
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a textual argument is empty
     */
    @NotNull
    public static KeySalt of(@NotNull final String framework,
            @NotNull final String language,
            @NotNull final String version,
            @NotNull final Digest implementation) {
        final KeyWriter writer = KeyWriter.start("aether-nodes/key-material/v1");
        final ActionKey key = writer.finish();
        return new KeySalt(framework, language, version, implementation, key.digest(), writer.describe());
    }

    /**
     * Rejects absent and empty identity text.
     *
     * @param value candidate text
     * @param name component name
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is empty
     */
    private static void requireText(@NotNull final String value, @NotNull final String name) {
        Objects.requireNonNull(value, name);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
    }
}
