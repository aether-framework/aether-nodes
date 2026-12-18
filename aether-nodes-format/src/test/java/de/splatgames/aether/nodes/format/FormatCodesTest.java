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

package de.splatgames.aether.nodes.format;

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
 * Verifies the format diagnostic declaration and committed allocation lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatCodesTest {

    @Test
    @DisplayName("the format code space and lock contain every formatter diagnostic")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                FormatCodes.class,
                Path.of("src/test/resources/aether-codes/AN/FormatCodes.codes"),
                new CodeRange(900, 919, "format"));

        assertAll(
                () -> assertThat(FormatCodes.COMMENT_DROPPED.id()).isEqualTo("AN0901"),
                () -> assertThat(FormatCodes.COMMENT_DROPPED.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(FormatCodes.COMMENT_DROPPED.defaultSeverity()).isSameAs(Severity.BUG),
                () -> assertThat(FormatCodes.COMMENT_DROPPED.summary())
                        .isEqualTo("formatter dropped a comment"),
                () -> assertThat(FormatCodes.COMMENT_DROPPED.template().pattern())
                        .isEqualTo("formatter dropped comment {excerpt}"),
                () -> assertThat(FormatCodes.COMMENT_DUPLICATED.id()).isEqualTo("AN0902"),
                () -> assertThat(FormatCodes.COMMENT_DUPLICATED.defaultSeverity()).isSameAs(Severity.BUG),
                () -> assertThat(FormatCodes.COMMENT_DUPLICATED.summary())
                        .isEqualTo("formatter emitted a comment more than once"),
                () -> assertThat(FormatCodes.COMMENT_DUPLICATED.template().pattern())
                        .isEqualTo("formatter emitted comment {excerpt} {count} times"),
                () -> assertThat(FormatCodes.VERBATIM_ERRORS.id()).isEqualTo("AN0903"),
                () -> assertThat(FormatCodes.VERBATIM_ERRORS.defaultSeverity()).isSameAs(Severity.INFO),
                () -> assertThat(FormatCodes.VERBATIM_ERRORS.summary())
                        .isEqualTo("formatting kept regions with syntax errors unchanged"),
                () -> assertThat(FormatCodes.VERBATIM_ERRORS.template().pattern())
                        .isEqualTo("formatting kept {regions} with syntax errors unchanged"),
                () -> assertThat(FormatCodes.NOT_IDEMPOTENT.id()).isEqualTo("AN0904"),
                () -> assertThat(FormatCodes.NOT_IDEMPOTENT.defaultSeverity()).isSameAs(Severity.BUG),
                () -> assertThat(FormatCodes.NOT_IDEMPOTENT.summary())
                        .isEqualTo("formatter output is not stable"),
                () -> assertThat(FormatCodes.NOT_IDEMPOTENT.template().pattern())
                        .isEqualTo("formatter output is not stable: formatting it again changes line {line}"),
                () -> assertThat(FormatCodes.TOKENS_CHANGED.id()).isEqualTo("AN0905"),
                () -> assertThat(FormatCodes.TOKENS_CHANGED.defaultSeverity()).isSameAs(Severity.BUG),
                () -> assertThat(FormatCodes.TOKENS_CHANGED.summary())
                        .isEqualTo("formatter changed the token sequence"),
                () -> assertThat(FormatCodes.TOKENS_CHANGED.template().pattern())
                        .isEqualTo("formatter changed the tokens at offset {offset}: expected {expected},"
                                + " found {found}"),
                () -> assertThat(FormatCodes.SKIPPED_ERRORS.id()).isEqualTo("AN0906"),
                () -> assertThat(FormatCodes.SKIPPED_ERRORS.defaultSeverity()).isSameAs(Severity.WARNING),
                () -> assertThat(FormatCodes.SKIPPED_ERRORS.summary())
                        .isEqualTo("file was not formatted because of syntax errors"),
                () -> assertThat(FormatCodes.SKIPPED_ERRORS.template().pattern())
                        .isEqualTo("file was not formatted because it contains syntax errors"),
                () -> assertThat(FormatCodes.SKIPPED_ERRORS.toString()).isEqualTo("AN0906"));
    }

    @Test
    @DisplayName("AN0903 has a well-formed classpath explanation")
    void verbatimErrorsHasExplanation() {
        final String explanation = CodeSpace.FRAMEWORK.explanation(FormatCodes.VERBATIM_ERRORS);

        assertThat(explanation)
                .isNotNull()
                .startsWith("# AN0903\n\n")
                .contains("configuration language treats `=` without a key as a syntax error")
                .contains("default `SyntaxErrorPolicy.VERBATIM` policy")
                .contains("AN0906")
                .contains("AN0903@0..1 formatting kept 1 region with syntax errors unchanged")
                .endsWith("\n");
    }
}
