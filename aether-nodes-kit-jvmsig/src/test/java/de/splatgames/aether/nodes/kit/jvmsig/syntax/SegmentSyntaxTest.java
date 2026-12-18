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

/**
 * Verifies segment raw, parameterized, diamond, copying, and hashing contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SegmentSyntaxTest {

    @Test
    @DisplayName("raw and diamond segments preserve distinct states")
    void distinguishesRawAndDiamond() {
        final SegmentSyntax raw = new SegmentSyntax("List", 0, 4, null, false);
        final SegmentSyntax diamond = new SegmentSyntax("List", 0, 6, List.of(), true);
        assertThat(raw.arguments()).isNull();
        assertThat(raw.diamond()).isFalse();
        assertThat(diamond.arguments()).isEmpty();
        assertThat(diamond.diamond()).isTrue();
        assertThat(raw).isNotEqualTo(diamond);
    }

    @Test
    @DisplayName("argument lists are copied and unmodifiable")
    void copiesArguments() {
        final List<TypeArgSyntax> input = new ArrayList<>();
        input.add(new TypeArgSyntax.Type(new TypeSyntax.Primitive(PrimitiveType.INT, 5, 8, 1)));
        final SegmentSyntax segment = new SegmentSyntax("List", 0, 9, input, false);
        input.clear();
        assertThat(segment.arguments()).hasSize(1);
        assertThatThrownBy(() -> segment.arguments().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("invalid names ranges arguments and diamond states are rejected")
    void rejectsInvalidValues() {
        assertThatNullPointerException().isThrownBy(() -> new SegmentSyntax(null, 0, 0, null, false));
        assertThatIllegalArgumentException().isThrownBy(() -> new SegmentSyntax("X", -1, 0, null, false));
        assertThatIllegalArgumentException().isThrownBy(() -> new SegmentSyntax("X", 2, 1, null, false));
        assertThatIllegalArgumentException().isThrownBy(() -> new SegmentSyntax("X", 0, 1, null, true));
        assertThatIllegalArgumentException().isThrownBy(() -> new SegmentSyntax(
                "X", 0, 1, List.of(new TypeArgSyntax.Type(
                        new TypeSyntax.Named(List.of(new SegmentSyntax("Y", 0, 1, null, false)), 0, 1, 0))), true));
        final List<TypeArgSyntax> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatNullPointerException().isThrownBy(() -> new SegmentSyntax("X", 0, 1, withNull, false));
    }

    @Test
    @DisplayName("hashes spread when raw segments differ only by name and offsets")
    void spreadsHashes() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(new SegmentSyntax("S" + index, index, index + 1, null, false).hashCode());
        }
        assertThat(hashes).hasSizeGreaterThanOrEqualTo(900);
    }

    @Test
    @DisplayName("toString bounds long segment names")
    void boundsToString() {
        final SegmentSyntax segment = new SegmentSyntax("x".repeat(1_000), 0, 1_000, null, false);
        assertThat(segment.toString()).hasSizeLessThan(100).contains("raw@0..1000");
    }
}
