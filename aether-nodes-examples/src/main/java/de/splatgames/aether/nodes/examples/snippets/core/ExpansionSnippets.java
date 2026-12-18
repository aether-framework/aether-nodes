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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.LineRemap;
import de.splatgames.aether.nodes.source.PresumedPosition;
import de.splatgames.aether.nodes.source.ScratchBuffer;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies complete source-expansion examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExpansionSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private ExpansionSnippets() {
    }

    /**
     * Records copied and synthesized text for one materialized expansion.
     *
     * @return {@code [name]}
     */
    @NotNull
    public static String recordExpansion() {
        // @formatter:off
        // @start region="recordExpansion"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("macro.cfg", "name"));
        final SourceUnit expanded = sources.beginExpansion(root.span(), "WRAP", ExpansionKind.OBJECT_MACRO)
                .appendSynthesized("[")
                .appendCopied(root.span(), SegmentRole.DEFINITION)
                .appendSynthesized("]")
                .finish();
        return expanded.text().asString();
        // @end
        // @formatter:on
    }

    /**
     * Uses a reserved scratch id as a one-to-one synthesized spelling.
     *
     * @return {@code joined}
     */
    @NotNull
    public static String scratchSpelling() {
        // @formatter:off
        // @start region="scratchSpelling"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("input", "value"));
        final Span spelling;
        final SourceUnit expanded;
        try (ScratchBuffer scratch = sources.openScratch("pasted tokens", root.span(0, 5))) {
            spelling = scratch.append("joined");
            expanded = sources.beginExpansion(root.span(), "PASTE", ExpansionKind.FUNCTION_MACRO)
                    .appendSpelled(spelling)
                    .finish();
        }
        return expanded.text().asString();
        // @end
        // @formatter:on
    }

    /**
     * Contrasts argument and definition-body locations in one expansion.
     *
     * @return a compact string containing the mapped spans and definition-body flag
     */
    @NotNull
    public static String locateThroughExpansion() {
        // @formatter:off
        // @start region="locateThroughExpansion"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("input", "F(a) body"));
        final SourceUnit expanded = sources.beginExpansion(root.span(0, 4), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(2, 3), SegmentRole.ARGUMENT)
                .appendCopied(root.span(5, 9), SegmentRole.DEFINITION)
                .finish();
        final Span argument = expanded.span(0, 1);
        final Span body = expanded.span(1, 5);
        return sources.fileLocation(argument) + " " + sources.immediateCaller(body) + " "
                + sources.isInDefinitionBody(body);
        // @end
        // @formatter:on
    }

    /**
     * Contrasts expansion locations within documentation-page width.
     *
     * <p>Shows the same location queries as {@link #locateThroughExpansion()} with the expansion kind on its own line.
     *
     * @return a compact string containing the mapped spans and definition-body flag
     */
    @NotNull
    public static String locateExpandedName() {
        // @formatter:off
        // @start region="locateExpandedName"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("input", "F(a) body"));
        final SourceUnit expanded = sources.beginExpansion(root.span(0, 4), "F",
                        ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(2, 3), SegmentRole.ARGUMENT)
                .appendCopied(root.span(5, 9), SegmentRole.DEFINITION)
                .finish();
        final Span argument = expanded.span(0, 1);
        final Span body = expanded.span(1, 5);
        return sources.fileLocation(argument) + " " + sources.immediateCaller(body) + " "
                + sources.isInDefinitionBody(body);
        // @end
        // @formatter:on
    }

    /**
     * Applies a line remap and renders the resulting one-based presumed position.
     *
     * @return {@code virtual.cfg:102:1}
     */
    @NotNull
    public static String presumedPosition() {
        // @formatter:off
        // @start region="presumedPosition"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of(
                "physical.cfg", "a\nb\n#line 100 \"virtual.cfg\"\nc\nd\ne\n"));
        sources.setLineRemaps(unit.id(), List.of(new LineRemap(4, 100, "virtual.cfg")));
        final int offset = unit.text().asString().indexOf("e\n");
        final PresumedPosition position = sources.presumedPosition(unit.id(), offset, ColumnUnit.UTF16);
        return position.name() + ":" + position.line() + ":" + position.column();
        // @end
        // @formatter:on
    }
}
