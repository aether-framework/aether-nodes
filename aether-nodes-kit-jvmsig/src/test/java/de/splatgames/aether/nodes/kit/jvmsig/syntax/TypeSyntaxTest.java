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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies primitive, named, and missing type syntax invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeSyntaxTest {

    @Test
    @DisplayName("primitive types retain their keyword range and dimensions")
    void retainsPrimitive() {
        final TypeSyntax.Primitive type = new TypeSyntax.Primitive(PrimitiveType.INT, 1, 8, 2);
        assertAll(
                () -> assertThat(type.type()).isSameAs(PrimitiveType.INT),
                () -> assertThat(type.start()).isEqualTo(1),
                () -> assertThat(type.end()).isEqualTo(8),
                () -> assertThat(type.dimensions()).isEqualTo(2),
                () -> assertThat(type.toString()).isEqualTo("Primitive[int@1..8,dims=2]"));
    }

    @Test
    @DisplayName("named types defensively copy their non-empty segment list")
    void copiesNamedSegments() {
        final List<SegmentSyntax> input = new ArrayList<>();
        input.add(new SegmentSyntax("java", 0, 4, null, false));
        final TypeSyntax.Named type = new TypeSyntax.Named(input, 0, 4, 0);
        input.clear();
        assertThat(type.segments()).containsExactly(new SegmentSyntax("java", 0, 4, null, false));
        assertThatThrownBy(() -> type.segments().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("missing types are zero-width and dimensionless")
    void validatesMissingSentinel() {
        final TypeSyntax.Missing missing = new TypeSyntax.Missing(7, 7, 0);
        assertThat(missing.toString()).isEqualTo("Missing[@7]");
        assertThatIllegalArgumentException().isThrownBy(() -> new TypeSyntax.Missing(-1, -1, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new TypeSyntax.Missing(1, 2, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new TypeSyntax.Missing(1, 1, 1));
    }

    @Test
    @DisplayName("primitive and named constructors reject null invalid ranges and ranks")
    void rejectsInvalidTypes() {
        assertThatNullPointerException().isThrownBy(() -> new TypeSyntax.Primitive(null, 0, 0, 0));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new TypeSyntax.Primitive(PrimitiveType.INT, -1, 0, 0));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new TypeSyntax.Primitive(PrimitiveType.INT, 2, 1, 0));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new TypeSyntax.Primitive(PrimitiveType.INT, 0, 1, -1));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new TypeSyntax.Primitive(PrimitiveType.INT, 0, 1, 256));
        assertThatNullPointerException().isThrownBy(() -> new TypeSyntax.Named(null, 0, 0, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new TypeSyntax.Named(List.of(), 0, 0, 0));
        final List<SegmentSyntax> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatNullPointerException().isThrownBy(() -> new TypeSyntax.Named(withNull, 0, 0, 0));
    }

    @Test
    @DisplayName("structurally equal types compare and hash equally")
    void hasStructuralValueSemantics() {
        final TypeSyntax.Named first = named("Value", 2);
        final TypeSyntax.Named same = named("Value", 2);
        final TypeSyntax.Named different = named("Other", 2);
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(different);
    }

    @Test
    @DisplayName("named type hashes spread when names and offsets differ")
    void spreadsNamedHashes() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            final SegmentSyntax segment = new SegmentSyntax("S" + index, index, index + 1, null, false);
            hashes.add(new TypeSyntax.Named(List.of(segment), index, index + 1, 0).hashCode());
        }
        assertThat(hashes).hasSizeGreaterThanOrEqualTo(900);
    }

    /**
     * Creates one single-segment named fixture.
     *
     * @param name the segment spelling
     * @param start the type start
     * @return a new named type
     */
    private static TypeSyntax.@NotNull Named named(@NotNull final String name, final int start) {
        final SegmentSyntax segment = new SegmentSyntax(name, start, start + name.length(), null, false);
        return new TypeSyntax.Named(List.of(segment), start, start + name.length(), 0);
    }
}
