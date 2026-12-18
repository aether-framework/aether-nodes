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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.PreprocessReport;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Holds textual preprocessing output, run metadata, and the final root macro environment.
 *
 * <p>Normal output is a text-layout {@code PREPROCESSED_OUTPUT} source unit whose call site is the complete root. If
 * source limits prevent registration of the assembly itself, the output is an empty standalone unit and the report
 * carries the source-limit error. Equality intentionally remains identity-based because a result owns source-unit
 * identity.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=textPreprocessResult :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit root = sources.addRoot(SourceText.of(
 *         "ports.cfg", "@define PORT 8080\nport=${PORT}\n"));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final TextPreprocessor processor = TextPreprocessor.builder()
 *         .directives(TextDirectiveSyntax.columnZero("@"))
 *         .directive("define", TextDirectives.define())
 *         .substitution(SubstitutionSyntax.delimited("${", "}"))
 *         .build();
 * final TextPreprocessResult result = processor.run(
 *         PreprocessRequest.of(root, diagnostics));
 * return result.text().asString()
 *         + "steps=" + result.report().steps()
 *         + ", macros=" + result.macros().names();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when the referenced source map is used according to its contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextPreprocessor
 */
public final class TextPreprocessResult {

    /**
     * Stores the assembled or fallback output source unit.
     */
    @NotNull
    private final SourceUnit output;

    /**
     * Stores immutable run metadata.
     */
    @NotNull
    private final PreprocessReport report;

    /**
     * Stores the final root environment.
     */
    @NotNull
    private final TextMacroTable macros;

    /**
     * Creates one immutable result holder.
     *
     * @param output the assembled or fallback output unit
     * @param report the immutable run report
     * @param macros the final root macro environment
     */
    private TextPreprocessResult(@NotNull final SourceUnit output,
            @NotNull final PreprocessReport report,
            @NotNull final TextMacroTable macros) {
        this.output = output;
        this.report = report;
        this.macros = macros;
    }

    /**
     * Creates a result from completed engine values.
     *
     * @param output the assembled or fallback output unit
     * @param report the immutable run report
     * @param macros the final root macro environment
     * @return a new result holder
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static TextPreprocessResult of(@NotNull final SourceUnit output,
            @NotNull final PreprocessReport report,
            @NotNull final TextMacroTable macros) {
        return new TextPreprocessResult(
                Objects.requireNonNull(output, "output"),
                Objects.requireNonNull(report, "report"),
                Objects.requireNonNull(macros, "macros"));
    }

    /**
     * Returns the assembled or fallback source unit.
     *
     * @return the exact output unit
     */
    @NotNull
    @Contract(pure = true)
    public SourceUnit output() {
        return this.output;
    }

    /**
     * Returns output source text.
     *
     * @return {@code output().text()}
     */
    @NotNull
    @Contract(pure = true)
    public SourceText text() {
        return this.output.text();
    }

    /**
     * Returns immutable metadata and resource counts from the run.
     *
     * @return the exact report
     */
    @NotNull
    @Contract(pure = true)
    public PreprocessReport report() {
        return this.report;
    }

    /**
     * Returns the final root macro environment.
     *
     * @return the immutable sorted table
     */
    @NotNull
    @Contract(pure = true)
    public TextMacroTable macros() {
        return this.macros;
    }

    /**
     * Returns proof that the run reported an effective error.
     *
     * @return {@code report().errorProof()}, possibly {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public ErrorReported errorProof() {
        return this.report.errorProof();
    }

    /**
     * Returns a bounded summary without output text.
     *
     * @return the output id, UTF-16 length, and report summary
     */
    @NotNull
    @Override
    public String toString() {
        return "TextPreprocessResult[output=" + this.output.id() + ", " + this.output.length()
                + " chars, report=" + this.report + ']';
    }
}
