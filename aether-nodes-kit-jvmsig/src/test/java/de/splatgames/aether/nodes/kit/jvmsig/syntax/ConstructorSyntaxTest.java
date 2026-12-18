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
 * Verifies constructor syntax list ownership, optional-name sentinels, and value behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConstructorSyntaxTest {

    @Test
    @DisplayName("constructor lists are copied and unmodifiable")
    void copiesLists() {
        final List<FeatureUse> features = new ArrayList<>(List.of(
                new FeatureUse(SignatureFeature.MODIFIERS, 0, 6)));
        final List<String> modifiers = new ArrayList<>(List.of("public"));
        final List<TypeParamSyntax> typeParameters = new ArrayList<>(List.of(
                new TypeParamSyntax("T", 7, 8, List.of())));
        final List<ParamSyntax> parameters = new ArrayList<>(List.of(parameter()));
        final List<TypeSyntax> exceptions = new ArrayList<>(List.of(type()));
        final ConstructorSyntax constructor = new ConstructorSyntax(
                features, modifiers, typeParameters, "Box", 9, 12, parameters, exceptions, 0, 20);
        features.clear();
        modifiers.clear();
        typeParameters.clear();
        parameters.clear();
        exceptions.clear();
        assertThat(constructor.features()).hasSize(1);
        assertThat(constructor.modifiers()).containsExactly("public");
        assertThat(constructor.typeParameters()).hasSize(1);
        assertThat(constructor.parameters()).hasSize(1);
        assertThat(constructor.exceptions()).hasSize(1);
        assertThatThrownBy(() -> constructor.features().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> constructor.modifiers().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> constructor.parameters().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("constructor names use the optional-name sentinel")
    void validatesOptionalName() {
        final ConstructorSyntax unnamed = new ConstructorSyntax(
                List.of(), List.of(), List.of(), null, -1, -1, List.of(), List.of(), 0, 2);
        assertThat(unnamed.name()).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new ConstructorSyntax(
                List.of(), List.of(), List.of(), null, 0, 0, List.of(), List.of(), 0, 2));
        assertThatIllegalArgumentException().isThrownBy(() -> new ConstructorSyntax(
                List.of(), List.of(), List.of(), "Box", -1, -1, List.of(), List.of(), 0, 2));
    }

    @Test
    @DisplayName("null lists elements and invalid ranges are rejected")
    void rejectsInvalidValues() {
        assertThatNullPointerException().isThrownBy(() -> new ConstructorSyntax(
                null, List.of(), List.of(), null, -1, -1, List.of(), List.of(), 0, 2));
        assertThatNullPointerException().isThrownBy(() -> new ConstructorSyntax(
                List.of(), null, List.of(), null, -1, -1, List.of(), List.of(), 0, 2));
        assertThatNullPointerException().isThrownBy(() -> new ConstructorSyntax(
                List.of(), List.of(), null, null, -1, -1, List.of(), List.of(), 0, 2));
        assertThatNullPointerException().isThrownBy(() -> new ConstructorSyntax(
                List.of(), List.of(), List.of(), null, -1, -1, null, List.of(), 0, 2));
        assertThatNullPointerException().isThrownBy(() -> new ConstructorSyntax(
                List.of(), List.of(), List.of(), null, -1, -1, List.of(), null, 0, 2));
        final List<TypeSyntax> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatNullPointerException().isThrownBy(() -> new ConstructorSyntax(
                List.of(), List.of(), List.of(), null, -1, -1, List.of(), withNull, 0, 2));
        assertThatIllegalArgumentException().isThrownBy(() -> new ConstructorSyntax(
                List.of(), List.of(), List.of(), null, -1, -1, List.of(), List.of(), -1, 2));
        assertThatIllegalArgumentException().isThrownBy(() -> new ConstructorSyntax(
                List.of(), List.of(), List.of(), null, -1, -1, List.of(), List.of(), 3, 2));
    }

    @Test
    @DisplayName("constructors compare structurally and render bounded summaries")
    void hasBoundedStructuralValueSemantics() {
        final ConstructorSyntax first = new ConstructorSyntax(
                List.of(), List.of(), List.of(), "Box", 0, 3, List.of(parameter()), List.of(), 0, 6);
        final ConstructorSyntax same = new ConstructorSyntax(
                List.of(), List.of(), List.of(), "Box", 0, 3, List.of(parameter()), List.of(), 0, 6);
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(first.toString()).isEqualTo("ConstructorSyntax[Box,params=1@0..6]");
    }

    /**
     * Creates a primitive fixture type.
     *
     * @return a new {@code int} type
     */
    private static TypeSyntax.@NotNull Primitive type() {
        return new TypeSyntax.Primitive(PrimitiveType.INT, 0, 3, 0);
    }

    /**
     * Creates one parameter fixture.
     *
     * @return a new parameter syntax value
     */
    @NotNull
    private static ParamSyntax parameter() {
        return new ParamSyntax(type(), false, "x", 4, 5, 0, false, 0, 5);
    }
}
