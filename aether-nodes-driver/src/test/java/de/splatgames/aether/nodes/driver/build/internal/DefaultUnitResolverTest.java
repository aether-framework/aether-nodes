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

import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.driver.input.UnitId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies relative dependency resolution order, normalization, and invalid-reference rejection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DefaultUnitResolverTest {

    @Test
    @DisplayName("prefers the source directory, then its root, then other roots in declaration order")
    void resolvesInDocumentedOrder() {
        final UnitId from = new UnitId("r0", "dir/main.calc");
        final UnitId local = new UnitId("r0", "dir/lib.calc");
        final UnitId atRoot = new UnitId("r0", "shared.calc");
        final UnitId otherFirst = new UnitId("r1", "foreign.calc");
        final UnitId otherSecond = new UnitId("r2", "foreign.calc");
        final DefaultUnitResolver resolver = new DefaultUnitResolver(
                Set.of(from, local, atRoot, otherFirst, otherSecond),
                List.of(root("r0"), root("r1"), root("r2")));

        assertAll(
                () -> assertThat(resolver.resolve(from, "./lib.calc")).isEqualTo(local),
                () -> assertThat(resolver.resolve(from, "shared.calc")).isEqualTo(atRoot),
                () -> assertThat(resolver.resolve(from, "foreign.calc")).isEqualTo(otherFirst),
                () -> assertThat(resolver.resolve(from, "../shared.calc")).isEqualTo(atRoot));
    }

    @Test
    @DisplayName("rejects unsafe syntax and unknown origins")
    void rejectsInvalidReferences() {
        final UnitId from = new UnitId("r0", "main.calc");
        final DefaultUnitResolver resolver = new DefaultUnitResolver(
                Set.of(from), List.of(root("r0")));

        assertAll(
                () -> assertThat(resolver.resolve(from, "")).isNull(),
                () -> assertThat(resolver.resolve(from, "/main.calc")).isNull(),
                () -> assertThat(resolver.resolve(from, "..\\main.calc")).isNull(),
                () -> assertThat(resolver.resolve(from, "../main.calc")).isNull(),
                () -> assertThat(resolver.resolve(from, "bad\uD800.calc")).isNull(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> resolver.resolve(new UnitId("r0", "other.calc"), "main.calc"))
                        .withMessageContaining("unknown source unit"));
    }

    /**
     * Creates one root declaration without filters.
     *
     * @param id root id
     * @return source root
     */
    @NotNull
    private static SourceRoot root(@NotNull final String id) {
        return new SourceRoot(id, Path.of(id), List.of(), List.of());
    }
}
