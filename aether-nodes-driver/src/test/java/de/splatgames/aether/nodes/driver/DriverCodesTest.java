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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies driver diagnostic declarations, explanations, and lock allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DriverCodesTest {

    @Test
    @DisplayName("the driver code range and lock contain every active declaration")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                DriverCodes.class,
                Path.of("src/test/resources/aether-codes/AN/DriverCodes.codes"),
                new CodeRange(800, 889, "driver"));

        final String[] ids = {
            "AN0800", "AN0801", "AN0802", "AN0803", "AN0804", "AN0805", "AN0806",
            "AN0807", "AN0808", "AN0809", "AN0810", "AN0811", "AN0812", "AN0820",
            "AN0821", "AN0822", "AN0823", "AN0824", "AN0825", "AN0826", "AN0827",
            "AN0828", "AN0829", "AN0835", "AN0836", "AN0837", "AN0838", "AN0839",
            "AN0850", "AN0851", "AN0852", "AN0853", "AN0854", "AN0855", "AN0857", "AN0858",
            "AN0859", "AN0860", "AN0861", "AN0862", "AN0870", "AN0871", "AN0875", "AN0876", "AN0877",
            "AN0878"
        };
        final String[] summaries = {
            "an option is not recognised",
            "an option is missing its value",
            "an option value is invalid",
            "an option is given more than once",
            "an option does not take a value",
            "an argument file cannot be read",
            "a quoted argument spans lines",
            "an argument file names another argument file",
            "an argument file ends inside a quote",
            "a required option is missing",
            "two options cannot be combined",
            "no input files were given",
            "an options environment variable ends inside a quote",
            "an input does not exist",
            "an input is neither a file nor a directory",
            "a glob pattern is invalid",
            "one file is found in two source roots",
            "an input lies outside its source root",
            "a symbolic link to a directory was skipped",
            "an input cannot be read",
            "two outputs conflict by letter case",
            "a file name cannot identify a unit",
            "the input unit limit was exceeded",
            "an output cannot be written",
            "two jobs produce the same output",
            "an output path is invalid for its target",
            "a stale output cannot be removed",
            "the output manifest is unreadable",
            "a compiler failed unexpectedly",
            "an internal error followed reported errors",
            "the compiler driver failed unexpectedly",
            "the build cache is unusable",
            "a cached result was corrupt",
            "a cached result differs from a fresh compilation",
            "an interface codec wrote an unordered collection",
            "a job names an unknown executor",
            "a build job failed",
            "compilation was cancelled",
            "the compiler ran out of memory",
            "the compiler exhausted its stack",
            "file watching is unavailable",
            "file events were lost",
            "no compiler provider was found",
            "several compiler providers match",
            "no compiler provider has the requested language",
            "a forked compilation failed"
        };
        final Severity[] severities = {
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING, Severity.ERROR,
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.BUG,
            Severity.BUG, Severity.WARNING, Severity.WARNING, Severity.BUG, Severity.BUG,
            Severity.BUG, Severity.WARNING, Severity.WARNING, Severity.ERROR, Severity.BUG,
            Severity.BUG, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
            Severity.WARNING, Severity.INFO, Severity.ERROR, Severity.ERROR, Severity.ERROR,
            Severity.ERROR
        };
        final List<List<String>> parameters = List.of(
                List.of("option"),
                List.of("option"),
                List.of("value", "option", "reason"),
                List.of("option"),
                List.of("option"),
                List.of("path", "reason"),
                List.of("path", "line"),
                List.of("path", "line", "name"),
                List.of("path"),
                List.of("option"),
                List.of("first", "second"),
                List.of(),
                List.of("variable"),
                List.of("path"),
                List.of("path"),
                List.of("glob", "reason"),
                List.of("path", "first", "second"),
                List.of("path", "root"),
                List.of("path"),
                List.of("path", "reason"),
                List.of("first", "second"),
                List.of("path", "reason"),
                List.of("limit"),
                List.of("path", "reason"),
                List.of("first", "second", "path"),
                List.of("path", "reason"),
                List.of("path", "reason"),
                List.of("path"),
                List.of("unit", "type", "message"),
                List.of("count"),
                List.of("phase", "type", "message"),
                List.of("path", "reason"),
                List.of("unit", "detail"),
                List.of("unit", "detail"),
                List.of("unit", "field"),
                List.of("job", "executor"),
                List.of("job", "detail"),
                List.of(),
                List.of("unit"),
                List.of("unit"),
                List.of("reason", "interval"),
                List.of(),
                List.of(),
                List.of("compilers"),
                List.of("language", "languages"),
                List.of("detail"));
        final DriverCodes[] codes = DriverCodes.values();
        assertThat(codes).hasSize(46);
        for (int index = 0; index < codes.length; index++) {
            final DriverCodes code = codes[index];
            final int current = index;
            assertAll(
                    () -> assertThat(code.id()).isEqualTo(ids[current]),
                    () -> assertThat(code.toString()).isEqualTo(ids[current]),
                    () -> assertThat(code.summary()).isEqualTo(summaries[current]),
                    () -> assertThat(code.defaultSeverity()).isEqualTo(severities[current]),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.template().parameterNames())
                            .containsExactlyElementsOf(parameters.get(current)));
        }
    }

    @Test
    @DisplayName("AN0871 has a well-formed classpath explanation")
    void watchOverflowHasExplanation() {
        final String explanation = CodeSpace.FRAMEWORK.explanation(DriverCodes.WATCH_OVERFLOW);

        assertThat(explanation)
                .isNotNull()
                .startsWith("# AN0871\n\n")
                .contains("reported only when that rescan finds a changed input")
                .contains("info[AN0871]: too many file events; rescanning all inputs")
                .endsWith("\n");
    }
}
