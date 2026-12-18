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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.format.ColumnWidth;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.DocPrintListener;
import de.splatgames.aether.nodes.format.DocPrinter;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.GroupId;
import de.splatgames.aether.nodes.format.PrintOptions;
import de.splatgames.aether.nodes.format.PrintPosition;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies complete document, printer, width, options, and listener examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FormatSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private FormatSnippets() {
    }

    /**
     * Builds and prints one call at narrow and wide line widths.
     *
     * @return the narrow and wide forms separated by a vertical bar
     */
    @NotNull
    public static String printCall() {
        // @formatter:off
        // @start region="printCall"
        final Doc arguments = Docs.join(
                Docs.concat(Docs.text(","), Docs.line()),
                List.of(Docs.text("alpha"), Docs.text("beta"), Docs.text("gamma")));
        final Doc call = Docs.concat(Docs.text("print"), Docs.bracketed("(", arguments, ")"));
        final String narrow = DocPrinter.create(PrintOptions.defaults().withLineWidth(20)).print(call);
        final String wide = DocPrinter.defaults().print(call);
        return narrow + "|" + wide;
        // @end
        // @formatter:on
    }

    /**
     * Uses one group identity to add a comma only to a broken array.
     *
     * @return the broken array with a trailing comma
     */
    @NotNull
    public static String trailingComma() {
        // @formatter:off
        // @start region="trailingComma"
        final GroupId arrayGroup = GroupId.create("array");
        final Doc array = Docs.group(arrayGroup,
                Docs.text("["),
                Docs.indent(
                        Docs.softLine(),
                        Docs.join(Docs.concat(Docs.text(","), Docs.line()),
                                List.of(Docs.text("one"), Docs.text("two"), Docs.text("three"))),
                        Docs.ifBreak(Docs.text(","), Docs.empty(), arrayGroup)),
                Docs.softLine(),
                Docs.text("]"));
        return DocPrinter.create(PrintOptions.defaults().withLineWidth(10)).print(array);
        // @end
        // @formatter:on
    }

    /**
     * Packs words with fill layout rather than breaking one enclosing group at once.
     *
     * @return two filled lines
     */
    @NotNull
    public static String fillWords() {
        // @formatter:off
        // @start region="fillWords"
        final Doc words = Docs.fill(List.of(
                Docs.text("lorem"), Docs.line(), Docs.text("ipsum"), Docs.line(), Docs.text("dolor"),
                Docs.line(), Docs.text("sit"), Docs.line(), Docs.text("amet"), Docs.line(),
                Docs.text("consectetur")));
        return DocPrinter.create(PrintOptions.defaults().withLineWidth(20)).print(words);
        // @end
        // @formatter:on
    }

    /**
     * Records the output interval occupied by one annotation.
     *
     * @return the output followed by the annotation's half-open offset range
     */
    @NotNull
    public static String annotatedRegions() {
        // @formatter:off
        // @start region="annotatedRegions"
        final int[] range = {-1, -1};
        final DocPrintListener listener = new DocPrintListener() {
            @Override
            public void enter(@NotNull final Object annotation, @NotNull final PrintPosition position) {
                range[0] = position.offset();
            }

            @Override
            public void exit(@NotNull final Object annotation, @NotNull final PrintPosition position) {
                range[1] = position.offset();
            }
        };
        final Doc assignment = Docs.concat(
                Docs.text("x = "), Docs.annotated("value", Docs.text("42")), Docs.text(";"));
        final StringBuilder output = new StringBuilder();
        DocPrinter.defaults().print(assignment, output, 0, listener, Cancellation.NONE);
        return output + " value " + range[0] + ".." + range[1];
        // @end
        // @formatter:on
    }

    /**
     * Compares three width units for East Asian wide text.
     *
     * @return code points, UTF-16 units, and terminal columns
     */
    @NotNull
    public static String columnWidths() {
        // @formatter:off
        // @start region="columnWidths"
        final String text = "日本";
        final int codePoints = ColumnWidth.codePoints().width(text);
        final int utf16Units = ColumnWidth.utf16Units().width(text);
        final int terminalColumns = ColumnWidth.terminal(4).width(text);
        return codePoints + " " + utf16Units + " " + terminalColumns;
        // @end
        // @formatter:on
    }

    /**
     * Enables tab indentation while retaining all other defaults.
     *
     * @return a narrow call indented with tabs
     */
    @NotNull
    public static String printOptions() {
        // @formatter:off
        // @start region="printOptions"
        final PrintOptions options = PrintOptions.defaults()
                .withLineWidth(20)
                .withTabs(true);
        final Doc arguments = Docs.join(
                Docs.concat(Docs.text(","), Docs.line()),
                List.of(Docs.text("alpha"), Docs.text("beta"), Docs.text("gamma")));
        final Doc call = Docs.concat(Docs.text("print"), Docs.bracketed("(", arguments, ")"));
        return DocPrinter.create(options).print(call);
        // @end
        // @formatter:on
    }
}
