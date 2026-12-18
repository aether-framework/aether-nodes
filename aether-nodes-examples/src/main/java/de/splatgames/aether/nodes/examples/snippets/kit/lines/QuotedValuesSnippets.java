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

package de.splatgames.aether.nodes.examples.snippets.kit.lines;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.LineFormat;
import de.splatgames.aether.nodes.kit.lines.shape.ClassifiedLine;
import de.splatgames.aether.nodes.kit.lines.shape.EntrySyntax;
import de.splatgames.aether.nodes.kit.lines.shape.LineShape;
import de.splatgames.aether.nodes.kit.lines.shape.QuotedValues;
import de.splatgames.aether.nodes.lex.literal.EscapeSyntax;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Provides a compiled snippet for unquoting and decoding a classified entry value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class QuotedValuesSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private QuotedValuesSnippets() {
    }

    /**
     * Removes matching value quotes and decodes a tab escape.
     *
     * @return the visibly rendered value and number of escape diagnostics
     */
    @NotNull
    public static @Unmodifiable List<Object> quotedValuesUnquote() {
        // @formatter:off
        // @start region="quotedValuesUnquote"
        final LineFormat format = LineFormat.builder()
                .entries(EntrySyntax.builder().delimiter("=").quotes("\"").build())
                .build();
        final SourceUnit unit = SourceUnit.standalone(
                SourceText.of("user.conf", "name = \"Ada\\tLovelace\"\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final ClassifiedLine line = format.readAll(unit, diagnostics).getFirst();
        final LineShape.Entry entry = (LineShape.Entry) line.shape();
        final TextRange valueRange = Objects.requireNonNull(entry.value());
        final String value = QuotedValues.unquote(
                line, valueRange, "\"", EscapeSyntax.javaLike(), diagnostics);
        final String visible = value.replace("\t", "<TAB>");
        final int errors = diagnostics.finish().all().size();
        // visible -> "Ada<TAB>Lovelace"
        // errors  -> 0
        // @end
        // @formatter:on
        return List.of(visible, errors);
    }
}
