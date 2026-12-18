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

package de.splatgames.aether.nodes.examples.snippets.format;

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.examples.lines.LineConfigFormatter;
import de.splatgames.aether.nodes.format.cst.FormatOptions;
import de.splatgames.aether.nodes.format.cst.FormatResult;
import de.splatgames.aether.nodes.format.cst.Formatter;
import de.splatgames.aether.nodes.format.cst.SyntaxErrorPolicy;
import de.splatgames.aether.nodes.format.cst.TextDiff;
import de.splatgames.aether.nodes.source.SourceId;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Supplies complete concrete-syntax formatter, option, result and text-diff examples.
 *
 * <h2>Thread safety</h2>
 * Operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FormatterSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private FormatterSnippets() {
    }

    /**
     * Formats a line-configuration source with canonical spacing and capped blank lines.
     *
     * @return complete formatted text
     */
    @NotNull
    public static String formatterFormat() {
        // @formatter:off
        // @start region="formatterFormat"
        final String input = "# server\n[server]\nport   =   80\n\n\n\nhost = x\n";
        final FormatResult result = LineConfigFormatter.formatter()
                .format(LineConfigFormatter.reparse(input));
        return result.text();
        // @end
        // @formatter:on
    }

    /**
     * Selects skip-file syntax-error handling and output verification.
     *
     * @return warning code and unchanged state
     */
    @NotNull
    public static String formatterOptions() {
        // @formatter:off
        // @start region="formatterOptions"
        final FormatOptions options = FormatOptions.builder(LineConfigFormatter.commentKinds())
                .maxBlankLines(0)
                .errorPolicy(SyntaxErrorPolicy.SKIP_FILE)
                .verifyWith(LineConfigFormatter::reparse)
                .build();
        final FormatResult result = Formatter.create(new LineConfigFormatter(), options)
                .format(LineConfigFormatter.reparse("= x\n"));
        return result.problems().getFirst().code().id() + " changed=" + result.changed();
        // @end
        // @formatter:on
    }

    /**
     * Formats source and lists line-aligned edits over the input unit.
     *
     * @return one escaped edit per line
     */
    @NotNull
    public static String formatterEdits() {
        // @formatter:off
        // @start region="formatterEdits"
        final FormatResult result = LineConfigFormatter.formatter()
                .format(LineConfigFormatter.reparse("a   =   1\nb = 2\n"));
        return result.edits().stream()
                .map(edit -> edit.span().start() + ".." + edit.span().end()
                        + " -> \"" + edit.replacement().replace("\n", "\\n") + "\"")
                .collect(Collectors.joining("\n"));
        // @end
        // @formatter:on
    }

    /**
     * Calculates two separated line edits directly.
     *
     * @return one escaped edit per line
     */
    @NotNull
    public static String textDiffMinimalEdits() {
        // @formatter:off
        // @start region="textDiffMinimalEdits"
        final SourceId unit = SourceId.of(0);
        final List<TextEdit> edits = TextDiff.minimalEdits(
                unit, "a\nb\nc\n", "a\nB\nc\nd\n");
        return edits.stream()
                .map(edit -> edit.span().start() + ".." + edit.span().end()
                        + " -> \"" + edit.replacement().replace("\n", "\\n") + "\"")
                .collect(Collectors.joining("\n"));
        // @end
        // @formatter:on
    }
}
