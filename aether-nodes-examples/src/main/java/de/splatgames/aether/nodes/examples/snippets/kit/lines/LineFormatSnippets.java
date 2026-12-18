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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.LineFormat;
import de.splatgames.aether.nodes.kit.lines.LineReadResult;
import de.splatgames.aether.nodes.kit.lines.shape.ClassifiedLine;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.kit.lines.shape.EntrySyntax;
import de.splatgames.aether.nodes.kit.lines.shape.LineShape;
import de.splatgames.aether.nodes.kit.lines.shape.SectionSyntax;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Provides compiled snippets for configuring and eagerly reading complete line formats.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LineFormatSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private LineFormatSnippets() {
    }

    /**
     * Reads comments, sections and entries through one line-format facade.
     *
     * @return the section and entry values selected by the shape switch
     */
    @NotNull
    public static @Unmodifiable List<String> lineFormatReadAll() {
        // @formatter:off
        // @start region="lineFormatReadAll"
        final CommentSyntax comments = CommentSyntax.builder()
                .lineComment("#")
                .lineComment(";")
                .inlineComment(";", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .build();
        final LineFormat format = LineFormat.builder()
                .continuation(Continuation.backslash())
                .comments(comments)
                .sections(SectionSyntax.brackets())
                .entries(EntrySyntax.builder().delimiter("=").inlineComments(comments).build())
                .build();
        final SourceUnit unit = SourceUnit.standalone(
                SourceText.of("app.conf", "[server]\nhost = example.org\nport = 8080 ; default\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final List<String> seen = new ArrayList<>();
        for (final ClassifiedLine line : format.readAll(unit, diagnostics)) {
            switch (line.shape()) {
                case LineShape.Section section -> seen.add("section " + line.text(section.name()));
                case LineShape.Entry entry when entry.value() != null ->
                        seen.add(line.text(entry.key()) + " -> " + line.text(entry.value()));
                default -> { }
            }
        }
        // seen -> ["section server", "host -> example.org", "port -> 8080"]
        // @end
        // @formatter:on
        return List.copyOf(seen);
    }

    /**
     * Represents a cooperative cancellation request as an incomplete eager result.
     *
     * @return whether cancellation was requested, the completed-line count and completion flag
     */
    @NotNull
    public static @Unmodifiable List<Object> lineFormatCancellable() {
        // @formatter:off
        // @start region="lineFormatCancellable"
        final LineFormat format = LineFormat.plain();
        final SourceUnit unit = SourceUnit.standalone(
                SourceText.of("generated.conf", "value\n".repeat(1_024)));
        final Diagnostics diagnostics = Diagnostics.create();
        final boolean requested;
        final LineReadResult result;
        try (CancellationSource source = CancellationSource.create()) {
            requested = source.cancel();
            result = format.readAll(unit, diagnostics, source.token());
        }
        final int completed = result.lines().size();
        final boolean complete = result.isComplete();
        // requested -> true
        // completed -> 1023
        // complete  -> false
        // @end
        // @formatter:on
        return List.of(requested, completed, complete);
    }
}
