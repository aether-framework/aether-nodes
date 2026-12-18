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

package de.splatgames.aether.nodes.emit;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the emit diagnostic declaration and committed allocation lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EmitCodesTest {

    @Test
    @DisplayName("the emit code space and lock contain AN0700 through AN0702")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                EmitCodes.class,
                Path.of("src/test/resources/aether-codes/AN/EmitCodes.codes"),
                new CodeRange(700, 719, "emit"));

        assertAll(
                () -> assertThat(EmitCodes.UNREPRESENTABLE_LITERAL.id()).isEqualTo("AN0700"),
                () -> assertThat(EmitCodes.UNREPRESENTABLE_LITERAL.defaultSeverity()).isSameAs(Severity.ERROR),
                () -> assertThat(EmitCodes.UNREPRESENTABLE_LITERAL.summary())
                        .isEqualTo("generated text cannot represent a value"),
                () -> assertThat(EmitCodes.STRING_CONSTANT_TOO_LARGE.id()).isEqualTo("AN0701"),
                () -> assertThat(EmitCodes.STRING_CONSTANT_TOO_LARGE.defaultSeverity()).isSameAs(Severity.ERROR),
                () -> assertThat(EmitCodes.STRING_CONSTANT_TOO_LARGE.summary())
                        .isEqualTo("string constant exceeds the class-file limit"),
                () -> assertThat(EmitCodes.MAPPINGS_OMITTED.id()).isEqualTo("AN0702"),
                () -> assertThat(EmitCodes.MAPPINGS_OMITTED.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(EmitCodes.MAPPINGS_OMITTED.defaultSeverity()).isSameAs(Severity.WARNING),
                () -> assertThat(EmitCodes.MAPPINGS_OMITTED.summary())
                        .isEqualTo("mappings without a source location were omitted"),
                () -> assertThat(EmitCodes.MAPPINGS_OMITTED.toString()).isEqualTo("AN0702"));
    }
}
