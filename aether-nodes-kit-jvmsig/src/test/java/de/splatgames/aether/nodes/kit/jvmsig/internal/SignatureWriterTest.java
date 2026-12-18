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

package de.splatgames.aether.nodes.kit.jvmsig.internal;

import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative signature emission, allocation-free hashes, and early bounded output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureWriterTest {

    @Test
    @DisplayName("hash mode exactly matches String hash for mixed nested signatures")
    void hashModeMatchesStringHash() {
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final ClassType mixed = ClassType.parameterized(
                ConstantDescs.CD_Map,
                TypeArgument.extendsBound(t),
                TypeArgument.superBound(ClassType.parameterized(
                        ConstantDescs.CD_List,
                        TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)))));
        final TypeParameter parameter = new TypeParameter(
                "T",
                ClassType.of(ConstantDescs.CD_Object),
                List.of(ClassType.parameterized(
                        ClassDesc.of("java.lang.Comparable"), TypeArgument.exact(t))));

        assertAll(
                () -> assertThat(SignatureWriter.hash(mixed)).isEqualTo(mixed.signatureString().hashCode()),
                () -> assertThat(SignatureWriter.hash(TypeArgument.superBound(mixed)))
                        .isEqualTo(TypeArgument.superBound(mixed).signatureString().hashCode()),
                () -> assertThat(SignatureWriter.hash(parameter))
                        .isEqualTo(parameter.signatureString().hashCode()));
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("bounded mode stops after the truncation prefix of a hundred-thousand-level model")
    void boundedModeStopsEarly() {
        JvmType current = ClassType.of(ConstantDescs.CD_String);
        for (int index = 0; index < 100_000; index++) {
            current = ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(current));
        }

        assertThat(SignatureWriter.bounded(current)).hasSize(259).endsWith("...");
    }

    @Test
    @DisplayName("writer rejects unsupported hash and bounded roots")
    void unsupportedRootsAreRejected() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SignatureWriter.hash("not a model"))
                        .withMessage("unsupported signature root: java.lang.String"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SignatureWriter.bounded("not a model"))
                        .withMessage("unsupported signature root: java.lang.String"));
    }
}
