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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the public class-oracle SPI and factory facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassOracleTest {

    @Test
    @DisplayName("a lambda implements the single abstract lookup operation")
    void lambdaImplementsSpi() {
        final ClassOracle oracle = internalName -> ClassInfo.unknown(internalName);

        assertThat(oracle.lookup("sample/Maybe")).isEqualTo(ClassInfo.unknown("sample/Maybe"));
    }

    @Test
    @DisplayName("every factory rejects a null reference parameter by name")
    void factoriesRejectNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassOracle.classLoader(null))
                        .withMessage("loader"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassOracle.of(null))
                        .withMessage("classes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassOracle.fromClassBytes(null))
                        .withMessage("source"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassOracle.caching(null, 1))
                        .withMessage("oracle"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassOracle.none().orElse(null))
                        .withMessage("next"));
    }

    @Test
    @DisplayName("shared factories preserve singleton identity")
    void sharedFactoriesReturnSingletons() {
        assertAll(
                () -> assertThat(ClassOracle.none()).isSameAs(ClassOracle.none()),
                () -> assertThat(ClassOracle.platform()).isSameAs(ClassOracle.platform()));
    }

    @Test
    @DisplayName("the documented fixed and platform composition produces all three shown answers")
    void documentedCompositionProducesShownAnswers() {
        final ClassInfo inner = ClassInfo.present("com/example/Outer$Inner", ClassKind.CLASS)
                .nestKind(NestKind.INNER_MEMBER)
                .outerInternalName("com/example/Outer")
                .build();
        final ClassOracle oracle = ClassOracle.caching(
                ClassOracle.of(List.of(inner)).orElse(ClassOracle.platform()), 4_096);

        assertAll(
                () -> assertThat(oracle.lookup("com/example/Outer$Inner").nestKind())
                        .isEqualTo(NestKind.INNER_MEMBER),
                () -> assertThat(oracle.lookup("java/util/Map$Entry").kind())
                        .isEqualTo(ClassKind.INTERFACE),
                () -> assertThat(oracle.lookup("com/example/Missing").status())
                        .isEqualTo(LookupStatus.ABSENT));
    }
}
