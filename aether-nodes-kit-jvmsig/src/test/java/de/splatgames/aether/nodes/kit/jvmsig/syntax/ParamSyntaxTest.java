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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parameter optional-name sentinels, receiver state, ranks, and value behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParamSyntaxTest {

    @Test
    @DisplayName("ordinary variable-arity parameters retain all syntax properties")
    void retainsParameterShape() {
        final TypeSyntax.Primitive type = new TypeSyntax.Primitive(PrimitiveType.INT, 0, 5, 1);
        final ParamSyntax parameter = new ParamSyntax(type, true, "values", 9, 15, 2, false, 0, 19);
        assertAll(
                () -> assertThat(parameter.type()).isSameAs(type),
                () -> assertThat(parameter.varargs()).isTrue(),
                () -> assertThat(parameter.name()).isEqualTo("values"),
                () -> assertThat(parameter.trailingDimensions()).isEqualTo(2),
                () -> assertThat(parameter.receiver()).isFalse(),
                () -> assertThat(parameter.toString()).isEqualTo(
                        "ParamSyntax[values,varargs,dims=2@0..19]"));
    }

    @Test
    @DisplayName("unnamed and receiver parameters retain the optional-name sentinel")
    void retainsUnnamedReceiver() {
        final ParamSyntax receiver = new ParamSyntax(
                new TypeSyntax.Primitive(PrimitiveType.INT, 0, 3, 0), false,
                null, -1, -1, 0, true, 0, 8);
        assertThat(receiver.name()).isNull();
        assertThat(receiver.nameStart()).isEqualTo(-1);
        assertThat(receiver.nameEnd()).isEqualTo(-1);
        assertThat(receiver.toString()).contains("<unnamed>,receiver");
    }

    @Test
    @DisplayName("null types invalid sentinels ranks and ranges are rejected")
    void rejectsInvalidValues() {
        final TypeSyntax.Primitive type = new TypeSyntax.Primitive(PrimitiveType.INT, 0, 3, 0);
        assertThatNullPointerException().isThrownBy(
                () -> new ParamSyntax(null, false, null, -1, -1, 0, false, 0, 0));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new ParamSyntax(type, false, null, 0, 0, 0, false, 0, 3));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new ParamSyntax(type, false, "x", -1, -1, 0, false, 0, 3));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new ParamSyntax(type, false, "x", 2, 1, 0, false, 0, 3));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new ParamSyntax(type, false, "x", 2, 3, -1, false, 0, 3));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new ParamSyntax(type, false, "x", 2, 3, 256, false, 0, 3));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new ParamSyntax(type, false, null, -1, -1, 0, false, -1, 3));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new ParamSyntax(type, false, null, -1, -1, 0, false, 4, 3));
    }

    @Test
    @DisplayName("parameters compare and hash structurally and bound long names in toString")
    void hasBoundedStructuralValueSemantics() {
        final TypeSyntax.Primitive type = new TypeSyntax.Primitive(PrimitiveType.INT, 0, 3, 0);
        final ParamSyntax first = new ParamSyntax(type, false, "x", 4, 5, 0, false, 0, 5);
        final ParamSyntax same = new ParamSyntax(type, false, "x", 4, 5, 0, false, 0, 5);
        final ParamSyntax longName = new ParamSyntax(type, false, "x".repeat(1_000), 4, 1_004, 0, false, 0, 1_004);
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(longName.toString()).hasSizeLessThan(100);
    }
}
