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
 * Verifies method syntax list ownership, sentinels, ranges, and structural value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MethodSyntaxTest {

    @Test
    @DisplayName("all method lists are copied and unmodifiable")
    void copiesLists() {
        final List<FeatureUse> features = new ArrayList<>(List.of(
                new FeatureUse(SignatureFeature.METHOD_NAME, 5, 8)));
        final List<String> modifiers = new ArrayList<>(List.of("public"));
        final List<TypeParamSyntax> typeParameters = new ArrayList<>(List.of(
                new TypeParamSyntax("T", 0, 1, List.of())));
        final List<ParamSyntax> parameters = new ArrayList<>(List.of(parameter()));
        final List<TypeSyntax> exceptions = new ArrayList<>(List.of(type()));
        final MethodSyntax method = new MethodSyntax(
                features, modifiers, typeParameters, type(), "run", 5, 8, parameters, 1, exceptions, 0, 20);
        features.clear();
        modifiers.clear();
        typeParameters.clear();
        parameters.clear();
        exceptions.clear();
        assertThat(method.features()).hasSize(1);
        assertThat(method.modifiers()).containsExactly("public");
        assertThat(method.typeParameters()).hasSize(1);
        assertThat(method.parameters()).hasSize(1);
        assertThat(method.exceptions()).hasSize(1);
        assertThatThrownBy(() -> method.features().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> method.modifiers().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> method.typeParameters().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> method.parameters().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> method.exceptions().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("optional names use null with offsets minus one")
    void validatesOptionalName() {
        final MethodSyntax unnamed = new MethodSyntax(
                List.of(), List.of(), List.of(), type(), null, -1, -1, List.of(), 0, List.of(), 0, 3);
        assertThat(unnamed.name()).isNull();
        assertThatIllegalArgumentException().isThrownBy(() -> new MethodSyntax(
                List.of(), List.of(), List.of(), type(), null, 0, 0, List.of(), 0, List.of(), 0, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> new MethodSyntax(
                List.of(), List.of(), List.of(), type(), "x", -1, -1, List.of(), 0, List.of(), 0, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> new MethodSyntax(
                List.of(), List.of(), List.of(), type(), "x", 2, 1, List.of(), 0, List.of(), 0, 3));
    }

    @Test
    @DisplayName("null required components list elements ranks and ranges are rejected")
    void rejectsInvalidValues() {
        assertThatNullPointerException().isThrownBy(() -> new MethodSyntax(
                null, List.of(), List.of(), type(), null, -1, -1, List.of(), 0, List.of(), 0, 3));
        assertThatNullPointerException().isThrownBy(() -> new MethodSyntax(
                List.of(), null, List.of(), type(), null, -1, -1, List.of(), 0, List.of(), 0, 3));
        assertThatNullPointerException().isThrownBy(() -> new MethodSyntax(
                List.of(), List.of(), null, type(), null, -1, -1, List.of(), 0, List.of(), 0, 3));
        assertThatNullPointerException().isThrownBy(() -> new MethodSyntax(
                List.of(), List.of(), List.of(), null, null, -1, -1, List.of(), 0, List.of(), 0, 3));
        assertThatNullPointerException().isThrownBy(() -> new MethodSyntax(
                List.of(), List.of(), List.of(), type(), null, -1, -1, null, 0, List.of(), 0, 3));
        assertThatNullPointerException().isThrownBy(() -> new MethodSyntax(
                List.of(), List.of(), List.of(), type(), null, -1, -1, List.of(), 0, null, 0, 3));
        final List<String> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatNullPointerException().isThrownBy(() -> new MethodSyntax(
                List.of(), withNull, List.of(), type(), null, -1, -1, List.of(), 0, List.of(), 0, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> new MethodSyntax(
                List.of(), List.of(), List.of(), type(), null, -1, -1, List.of(), -1, List.of(), 0, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> new MethodSyntax(
                List.of(), List.of(), List.of(), type(), null, -1, -1, List.of(), 256, List.of(), 0, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> new MethodSyntax(
                List.of(), List.of(), List.of(), type(), null, -1, -1, List.of(), 0, List.of(), -1, 3));
        assertThatIllegalArgumentException().isThrownBy(() -> new MethodSyntax(
                List.of(), List.of(), List.of(), type(), null, -1, -1, List.of(), 0, List.of(), 4, 3));
    }

    @Test
    @DisplayName("methods compare structurally and render bounded summaries")
    void hasBoundedStructuralValueSemantics() {
        final MethodSyntax first = new MethodSyntax(
                List.of(), List.of(), List.of(), type(), "run", 4, 7, List.of(parameter()), 0, List.of(), 0, 10);
        final MethodSyntax same = new MethodSyntax(
                List.of(), List.of(), List.of(), type(), "run", 4, 7, List.of(parameter()), 0, List.of(), 0, 10);
        final MethodSyntax longName = new MethodSyntax(
                List.of(), List.of(), List.of(), type(), "x".repeat(1_000), 4, 1_004,
                List.of(), 0, List.of(), 0, 1_006);
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(first.toString()).isEqualTo("MethodSyntax[run,params=1@0..10]");
        assertThat(longName.toString()).hasSizeLessThan(100);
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
     * Creates one named parameter fixture.
     *
     * @return a new parameter syntax value
     */
    @NotNull
    private static ParamSyntax parameter() {
        return new ParamSyntax(type(), false, "x", 4, 5, 0, false, 0, 5);
    }
}
