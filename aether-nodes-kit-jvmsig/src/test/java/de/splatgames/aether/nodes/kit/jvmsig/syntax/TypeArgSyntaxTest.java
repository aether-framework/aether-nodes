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
import de.splatgames.aether.nodes.kit.jvmsig.model.WildcardKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies exact and wildcard type-argument ranges and bound invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeArgSyntaxTest {

    @Test
    @DisplayName("exact arguments delegate their range to the retained type")
    void delegatesExactRange() {
        final TypeSyntax.Primitive type = new TypeSyntax.Primitive(PrimitiveType.INT, 3, 6, 1);
        final TypeArgSyntax.Type argument = new TypeArgSyntax.Type(type);
        assertThat(argument.start()).isEqualTo(3);
        assertThat(argument.end()).isEqualTo(6);
        assertThat(argument.toString()).isEqualTo("TypeArgType[@3..6]");
        assertThatNullPointerException().isThrownBy(() -> new TypeArgSyntax.Type(null));
    }

    @Test
    @DisplayName("unbounded wildcards have no bound and bounded wildcards require one")
    void validatesWildcardBound() {
        final TypeArgSyntax.Wildcard unbounded =
                new TypeArgSyntax.Wildcard(WildcardKind.UNBOUNDED, null, 1, 2);
        final TypeSyntax.Primitive array = new TypeSyntax.Primitive(PrimitiveType.INT, 10, 15, 1);
        final TypeArgSyntax.Wildcard bounded =
                new TypeArgSyntax.Wildcard(WildcardKind.EXTENDS, array, 3, 15);
        assertThat(unbounded.bound()).isNull();
        assertThat(bounded.bound()).isSameAs(array);
        assertThat(bounded.toString()).isEqualTo("Wildcard[EXTENDS@3..15]");
        assertThatIllegalArgumentException().isThrownBy(
                () -> new TypeArgSyntax.Wildcard(WildcardKind.UNBOUNDED, array, 0, 1));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new TypeArgSyntax.Wildcard(WildcardKind.SUPER, null, 0, 1));
    }

    @Test
    @DisplayName("wildcards reject null kinds and invalid ranges")
    void rejectsInvalidWildcardValues() {
        assertThatNullPointerException().isThrownBy(() -> new TypeArgSyntax.Wildcard(null, null, 0, 1));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new TypeArgSyntax.Wildcard(WildcardKind.UNBOUNDED, null, -1, 0));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new TypeArgSyntax.Wildcard(WildcardKind.UNBOUNDED, null, 2, 1));
    }

    @Test
    @DisplayName("type arguments retain structural equality and hashing")
    void hasStructuralValueSemantics() {
        final TypeArgSyntax.Type first = new TypeArgSyntax.Type(
                new TypeSyntax.Primitive(PrimitiveType.INT, 0, 3, 1));
        final TypeArgSyntax.Type same = new TypeArgSyntax.Type(
                new TypeSyntax.Primitive(PrimitiveType.INT, 0, 3, 1));
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same);
    }
}
