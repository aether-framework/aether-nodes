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

import de.splatgames.aether.nodes.kit.jvmsig.SignatureFeature;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies field syntax list ownership, optional-name sentinels, ranks, and value behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FieldSyntaxTest {

    @Test
    @DisplayName("features and modifiers are copied and unmodifiable")
    void copiesLists() {
        final List<FeatureUse> features = new ArrayList<>(List.of(
                new FeatureUse(SignatureFeature.MODIFIERS, 0, 6)));
        final List<String> modifiers = new ArrayList<>(List.of("public"));
        final FieldSyntax field = new FieldSyntax(features, modifiers, type(), "value", 7, 12, 1, 0, 14);
        features.clear();
        modifiers.clear();
        assertThat(field.features()).hasSize(1);
        assertThat(field.modifiers()).containsExactly("public");
        assertThatThrownBy(() -> field.features().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> field.modifiers().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("field names use the optional-name sentinel")
    void validatesOptionalName() {
        final FieldSyntax unnamed = new FieldSyntax(
                List.of(), List.of(), type(), null, -1, -1, 0, 0, 3);
        assertThat(unnamed.name()).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new FieldSyntax(
                List.of(), List.of(), type(), null, 0, 0, 0, 0, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> new FieldSyntax(
                List.of(), List.of(), type(), "x", -1, -1, 0, 0, 3));
    }

    @Test
    @DisplayName("null components invalid ranks and ranges are rejected")
    void rejectsInvalidValues() {
        assertThatNullPointerException().isThrownBy(() -> new FieldSyntax(
                null, List.of(), type(), null, -1, -1, 0, 0, 3));
        assertThatNullPointerException().isThrownBy(() -> new FieldSyntax(
                List.of(), null, type(), null, -1, -1, 0, 0, 3));
        assertThatNullPointerException().isThrownBy(() -> new FieldSyntax(
                List.of(), List.of(), null, null, -1, -1, 0, 0, 3));
        final List<String> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatNullPointerException().isThrownBy(() -> new FieldSyntax(
                List.of(), withNull, type(), null, -1, -1, 0, 0, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> new FieldSyntax(
                List.of(), List.of(), type(), null, -1, -1, -1, 0, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> new FieldSyntax(
                List.of(), List.of(), type(), null, -1, -1, 256, 0, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> new FieldSyntax(
                List.of(), List.of(), type(), null, -1, -1, 0, -1, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> new FieldSyntax(
                List.of(), List.of(), type(), null, -1, -1, 0, 4, 3));
    }

    @Test
    @DisplayName("fields compare structurally and render bounded summaries")
    void hasBoundedStructuralValueSemantics() {
        final FieldSyntax first = new FieldSyntax(
                List.of(), List.of(), type(), "value", 4, 9, 1, 0, 11);
        final FieldSyntax same = new FieldSyntax(
                List.of(), List.of(), type(), "value", 4, 9, 1, 0, 11);
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(first.toString()).isEqualTo("FieldSyntax[value,dims=1@0..11]");
    }

    /**
     * Creates a primitive fixture type.
     *
     * @return a new {@code int} type
     */
    private static TypeSyntax.@NotNull Primitive type() {
        return new TypeSyntax.Primitive(PrimitiveType.INT, 0, 3, 0);
    }
}
