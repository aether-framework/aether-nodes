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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies formal type-parameter ranges, ordered bounds, and defensive copying.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeParamSyntaxTest {

    @Test
    @DisplayName("bounds retain source order and are copied")
    void copiesBounds() {
        final List<TypeSyntax> input = new ArrayList<>();
        input.add(new TypeSyntax.Primitive(PrimitiveType.INT, 10, 13, 1));
        final TypeParamSyntax parameter = new TypeParamSyntax("T", 1, 13, input);
        input.clear();
        assertThat(parameter.bounds()).hasSize(1);
        assertThatThrownBy(() -> parameter.bounds().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(parameter.toString()).isEqualTo("TypeParamSyntax[T,bounds=1@1..13]");
    }

    @Test
    @DisplayName("unbounded parameters retain an empty unmodifiable list")
    void retainsUnboundedParameter() {
        final TypeParamSyntax parameter = new TypeParamSyntax("T", 1, 2, List.of());
        assertThat(parameter.bounds()).isEmpty();
        assertThat(parameter).isEqualTo(new TypeParamSyntax("T", 1, 2, List.of()));
    }

    @Test
    @DisplayName("null components elements and invalid ranges are rejected")
    void rejectsInvalidValues() {
        assertThatNullPointerException().isThrownBy(() -> new TypeParamSyntax(null, 0, 0, List.of()));
        assertThatNullPointerException().isThrownBy(() -> new TypeParamSyntax("T", 0, 0, null));
        final List<TypeSyntax> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatNullPointerException().isThrownBy(() -> new TypeParamSyntax("T", 0, 1, withNull));
        assertThatIllegalArgumentException().isThrownBy(() -> new TypeParamSyntax("T", -1, 0, List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new TypeParamSyntax("T", 2, 1, List.of()));
    }
}
