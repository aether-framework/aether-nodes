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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.Objects;

/**
 * Implements the reporting behavior of a diagnostic-code explanation command.
 *
 * <p>Known explanations are copied verbatim and receive one final LF only when they do not already end with one. An
 * unknown code emits AN0891 and writes nothing. A known code without an explanation emits AN0892 and writes a one-line
 * summary fallback.
 * Resource-format failures from a code space propagate as {@link IllegalStateException} because they indicate a broken
 * application package rather than invalid command input.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=runExplainCommand :
 * final CodeRegistry registry = CodeRegistry.builder()
 *         .addAll(List.of(ParseCodes.values()))
 *         .build();
 * final Diagnostics diagnostics = Diagnostics.builder().build();
 * final StringBuilder out = new StringBuilder();
 * final int exit = ExplainCommand.run("an0203", registry, out, diagnostics);
 * final DiagnosticList reported = diagnostics.finish();
 * if (exit != 0 || !reported.isEmpty()) {
 *     return "explanation unavailable";
 * }
 * return out.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and ownership</h2>
 * The command is stateless. Each call uses only caller-owned collaborators and never closes the output. The supplied
 * {@link Diagnostics} collector must be open whenever a diagnostic needs to be reported.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExplainCommand {

    /**
     * Prevents construction of the stateless command namespace.
     */
    private ExplainCommand() {
        throw new AssertionError("no instances");
    }

    /**
     * Writes one registered diagnostic-code explanation.
     *
     * @param id requested code id; numeric ids are resolved ASCII case-insensitively by the registry
     * @param registry code registry
     * @param out caller-owned text destination
     * @param diagnostics open collector for AN0891 or AN0892
     * @return {@code 0} for an explanation, {@code 1} for the summary fallback, or {@code 2} for an unknown code
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if writing fails
     * @throws IllegalStateException if a needed diagnostic collector is not open or an explanation resource is
     *         malformed
     */
    @Blocking
    public static int run(@NotNull final String id,
            @NotNull final CodeRegistry registry,
            @NotNull final Appendable out,
            @NotNull final Diagnostics diagnostics) throws IOException {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final DiagnosticCode code = registry.find(id);
        if (code == null) {
            diagnostics.report(ReportCodes.UNKNOWN_CODE, null, Arg.code("code", id));
            return 2;
        }
        final String explanation = code.space().explanation(code);
        if (explanation == null) {
            diagnostics.report(ReportCodes.MISSING_EXPLANATION, null, Arg.code("code", code.id()));
            out.append(code.id()).append(": ").append(code.summary()).append('\n');
            return 1;
        }
        out.append(explanation);
        if (!explanation.endsWith("\n")) {
            out.append('\n');
        }
        return 0;
    }
}
