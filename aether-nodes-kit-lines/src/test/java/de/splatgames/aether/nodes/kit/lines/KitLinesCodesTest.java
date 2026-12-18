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

package de.splatgames.aether.nodes.kit.lines;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies logical-line diagnostic declarations and their allocation lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KitLinesCodesTest {

    @Test
    @DisplayName("the code space and lock file contain every declaration")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                KitLinesCodes.class,
                Path.of("src/test/resources/aether-codes/AN/KitLinesCodes.codes"),
                new CodeRange(1000, 1019, "kit-lines"));
    }

    @Test
    @DisplayName("ids summaries severities and wire strings are stable")
    void exposesStableCodeMetadata() {
        assertAll(
                () -> assertThat(List.of(KitLinesCodes.values()).stream().map(KitLinesCodes::id))
                        .containsExactly(
                                "AN1000", "AN1001", "AN1002", "AN1003",
                                "AN1005", "AN1006", "AN1007", "AN1008", "AN1009",
                                "AN1010", "AN1011", "AN1012", "AN1013"),
                () -> assertThat(List.of(KitLinesCodes.values()).stream().map(KitLinesCodes::summary))
                        .containsExactly(
                                "line continuation at end of input",
                                "whitespace after line continuation marker",
                                "logical line too long",
                                "logical line joins too many physical lines",
                                "unterminated section header",
                                "unexpected text after section name",
                                "empty section name",
                                "missing key",
                                "key without delimiter",
                                "continued key without a value",
                                "unterminated quoted value",
                                "invalid escape in quoted value",
                                "unrecognized line"),
                () -> assertThat(List.of(KitLinesCodes.values()).stream()
                        .map(KitLinesCodes::defaultSeverity))
                        .containsExactly(
                                Severity.WARNING, Severity.WARNING,
                                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.ERROR));
        for (final KitLinesCodes code : KitLinesCodes.values()) {
            assertAll(
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.lint()).isNull(),
                    () -> assertThat(code.toString()).isEqualTo(code.id()));
        }
    }

    @Test
    @DisplayName("templates bind the typed arguments declared by their producers")
    void bindsTemplateArguments() {
        assertAll(
                () -> assertThat(KitLinesCodes.LOGICAL_LINE_TOO_LONG.template()
                        .bind(Arg.number("limit", 5)).toPlainString())
                        .isEqualTo("logical line is longer than 5 characters"),
                () -> assertThat(KitLinesCodes.TOO_MANY_PIECES.template()
                        .bind(Arg.number("limit", 5)).toPlainString())
                        .isEqualTo("logical line joins more than 5 physical lines"),
                () -> assertThat(KitLinesCodes.EMPTY_KEY.template()
                        .bind(Arg.code("delimiter", "=")).toPlainString())
                        .isEqualTo("missing key before `=`"),
                () -> assertThat(KitLinesCodes.BARE_KEY.template()
                        .bind(Arg.symbol("key", "name"), Arg.code("delimiter", "=")).toPlainString())
                        .isEqualTo("`name` has no `=`"),
                () -> assertThat(KitLinesCodes.INVALID_ESCAPE.template()
                        .bind(Arg.code("escape", "\\q")).toPlainString())
                        .isEqualTo("invalid escape sequence `\\q`"));
    }
}
