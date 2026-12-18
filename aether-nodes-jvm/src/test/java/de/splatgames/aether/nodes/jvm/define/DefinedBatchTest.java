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

package de.splatgames.aether.nodes.jvm.define;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable batch ordering, indexing, loader retention and summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DefinedBatchTest {

    @Test
    @DisplayName("classes are ordered, indexed by descriptor and unmodifiable")
    void exposesOrderedDefinitions() {
        final ClassDesc alphaName = ClassDesc.of("generated.batch.Alpha");
        final ClassDesc betaName = ClassDesc.of("generated.batch.Beta");
        final EmittedClass alpha = DefineFixtures.integerConstant(alphaName, "value", 1);
        final EmittedClass beta = DefineFixtures.integerConstant(betaName, "value", 2);
        final DefinedBatch batch = ClassDefiner.isolatedLoader(DefinedBatchTest.class.getClassLoader())
                .defineAll(List.of(beta, alpha));

        assertAll(
                () -> assertThat(batch.classes()).extracting(value -> value.emitted().name())
                        .containsExactly(alphaName, betaName),
                () -> assertThat(batch.get(alphaName)).isSameAs(batch.classes().getFirst()),
                () -> assertThat(batch.get(betaName)).isSameAs(batch.classes().getLast()),
                () -> assertThat(batch.loader()).isSameAs(batch.classes().getFirst().type().getClassLoader()),
                () -> assertThatThrownBy(() -> batch.classes().clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(batch.toString()).isEqualTo(
                        "DefinedBatch[" + batch.loader().getName() + ", 2 classes]"));
    }

    @Test
    @DisplayName("get rejects null and names outside the batch")
    void rejectsUnknownNames() {
        final DefinedBatch batch = ClassDefiner.isolatedLoader(DefinedBatchTest.class.getClassLoader())
                .defineAll(List.of());

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> batch.get(null))
                        .withMessage("name"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> batch.get(ClassDesc.of("generated.batch.Absent")))
                        .withMessage("class generated.batch.Absent is not in this batch"));
    }

    @Test
    @DisplayName("the package-owned constructor rejects null loader and list state")
    void rejectsNullConstructorState() {
        final ClassLoader loader = DefinedBatchTest.class.getClassLoader();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new DefinedBatch(null, List.of()))
                        .withMessage("loader"),
                () -> assertThatNullPointerException().isThrownBy(() -> new DefinedBatch(loader, null))
                        .withMessage("classesInNameOrder"));
    }
}
