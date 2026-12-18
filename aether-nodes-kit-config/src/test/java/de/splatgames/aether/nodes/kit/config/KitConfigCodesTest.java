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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies layered-configuration diagnostic declarations and their allocation lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KitConfigCodesTest {

    @Test
    @DisplayName("the code space and lock file contain every declaration")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                KitConfigCodes.class,
                Path.of("src/test/resources/aether-codes/AN/KitConfigCodes.codes"),
                new CodeRange(1020, 1059, "kit-config"));
    }

    @Test
    @DisplayName("ids summaries severities and wire strings are stable")
    void exposesStableCodeMetadata() {
        assertAll(
                () -> assertThat(List.of(KitConfigCodes.values()).stream().map(KitConfigCodes::id)).containsExactly(
                        "AN1020", "AN1021", "AN1022", "AN1023", "AN1024", "AN1025", "AN1026", "AN1027",
                        "AN1028", "AN1029", "AN1040", "AN1041", "AN1042", "AN1043", "AN1044", "AN1045",
                        "AN1046", "AN1047"),
                () -> assertThat(List.of(KitConfigCodes.values()).stream()
                        .map(KitConfigCodes::summary)).containsExactly(
                        "conflicting values",
                        "path used as a value and as a table",
                        "value cannot be appended",
                        "cycle between deferred values",
                        "deferred evaluation nested too deeply",
                        "too many configuration definitions",
                        "configuration nested too deeply",
                        "too many list elements",
                        "operation not supported by the merge strategy",
                        "definition repeats the current value",
                        "unknown configuration key",
                        "missing required configuration key",
                        "value has the wrong type",
                        "integer outside the allowed range",
                        "value is not an allowed choice",
                        "unknown value not validated",
                        "deprecated configuration key",
                        "list has the wrong number of elements"),
                () -> assertThat(List.of(KitConfigCodes.values()).stream()
                        .map(KitConfigCodes::defaultSeverity)).containsExactly(
                                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING,
                                Severity.WARNING, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
                                Severity.INFO, Severity.WARNING, Severity.ERROR));
        for (final KitConfigCodes code : KitConfigCodes.values()) {
            assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK);
            assertThat(code.toString()).isEqualTo(code.id());
        }
    }

    @Test
    @DisplayName("schema warnings declare their stable lint names and default levels")
    void declaresSchemaLints() {
        assertAll(
                () -> assertThat(KitConfigCodes.UNKNOWN_KEY.lint())
                        .isEqualTo(new LintInfo("unknown-config-key", LintLevel.DENY, null)),
                () -> assertThat(KitConfigCodes.DEPRECATED_KEY.lint())
                        .isEqualTo(new LintInfo("deprecated-config-key", LintLevel.WARN, null)),
                () -> assertThat(KitConfigCodes.REDUNDANT_DEFINITION.lint())
                        .isEqualTo(new LintInfo("redundant-definition", LintLevel.ALLOW, null)));
    }

    @Test
    @DisplayName("AN1045 has a well-formed classpath explanation")
    void unknownValueHasExplanation() {
        final String explanation = CodeSpace.FRAMEWORK.explanation(KitConfigCodes.UNKNOWN_VALUE_NOT_VALIDATED);

        assertThat(explanation)
                .isNotNull()
                .startsWith("# AN1045\n\n")
                .contains("A poisoned `UnknownValue`, which records an earlier\nerror, is not reported by AN1045.")
                .contains("LayeredConfig.builder()")
                .contains(".configOrThrow()")
                .contains("info[AN1045]: x has an unknown value that was not validated")
                .endsWith("\n");
    }
}
