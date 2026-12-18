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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies deterministic source maps and diagnostics shared by report-format tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReportFixtures {

    /**
     * Prevents construction of the fixture namespace.
     */
    private ReportFixtures() {
    }

    /**
     * Creates the basic one-unit fixture used by JSON Lines and SARIF tests.
     *
     * @return source map containing {@code main.calc}
     */
    @NotNull
    static SourceMap basicSources() {
        final SourceMap sources = SourceMap.create();
        sources.addRoot(SourceText.of("main.calc", "1 +\n"));
        return sources;
    }

    /**
     * Creates the basic anchored error over the fixture's plus-adjacent position.
     *
     * @param sources map returned by {@link #basicSources()}
     * @return error with one unlabeled primary span
     */
    @NotNull
    static Diagnostic basicDiagnostic(@NotNull final SourceMap sources) {
        final SourceUnit unit = sources.unit(0);
        return Diagnostic.error(unit.span(2, 3), "expected an operand");
    }

    /**
     * Creates a locationless diagnostic whose formatted message exercises every argument kind.
     *
     * @return formatted informational diagnostic
     */
    @NotNull
    static Diagnostic formattedDiagnostic() {
        final MessageTemplate template = MessageTemplate.of(
                "text {text}; code {code}; symbol {symbol}; type {type}; keyword {keyword}; "
                        + "path {path}; number {number}");
        final Message message = template.bind(
                Arg.text("text", "plain"),
                Arg.code("code", "x + y"),
                Arg.symbol("symbol", "item"),
                Arg.type("type", "Int"),
                Arg.keyword("keyword", "return"),
                Arg.path("path", "src/main.calc"),
                Arg.number("number", 42));
        return Diagnostic.builder(de.splatgames.aether.nodes.diagnostic.Severity.INFO, message).build();
    }
}
