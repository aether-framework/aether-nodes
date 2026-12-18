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

import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.kit.lines.shape.EntrySyntax;
import de.splatgames.aether.nodes.kit.lines.shape.LineClassifier;
import de.splatgames.aether.nodes.kit.lines.shape.LineProblemSink;
import de.splatgames.aether.nodes.kit.lines.shape.LineShape;
import de.splatgames.aether.nodes.kit.lines.shape.SectionSyntax;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Provides compiled snippets for classifying structural line shapes and section qualifiers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LineShapeSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private LineShapeSnippets() {
    }

    /**
     * Classifies a comment, section and entry and selects their component ranges.
     *
     * @return the selected comment body, section name, entry key and entry value
     */
    @NotNull
    public static @Unmodifiable List<String> lineClassifierShapes() {
        // @formatter:off
        // @start region="lineClassifierShapes"
        final LineClassifier classifier = LineClassifier.of(
                CommentSyntax.lineComments("#"),
                SectionSyntax.brackets(),
                EntrySyntax.delimiters("="));
        final String commentText = "# generated";
        final String sectionText = "[server]";
        final String entryText = "host = example.org";
        final LineShape.Comment comment = (LineShape.Comment) classifier.classify(
                commentText, 0, commentText.length(), LineProblemSink.ignoring());
        final LineShape.Section section = (LineShape.Section) classifier.classify(
                sectionText, 0, sectionText.length(), LineProblemSink.ignoring());
        final LineShape.Entry entry = (LineShape.Entry) classifier.classify(
                entryText, 0, entryText.length(), LineProblemSink.ignoring());
        final String body = commentText.substring(comment.body().start(), comment.body().end());
        final String name = sectionText.substring(section.name().start(), section.name().end());
        final String key = entryText.substring(entry.key().start(), entry.key().end());
        final TextRange valueRange = Objects.requireNonNull(entry.value());
        final String value = entryText.substring(valueRange.start(), valueRange.end());
        // body  -> "generated"
        // name  -> "server"
        // key   -> "host"
        // value -> "example.org"
        // @end
        // @formatter:on
        return List.of(body, name, key, value);
    }

    /**
     * Configures and extracts a raw quoted section qualifier.
     *
     * @return the section name and qualifier text
     */
    @NotNull
    public static @Unmodifiable List<String> sectionQualifier() {
        // @formatter:off
        // @start region="sectionQualifier"
        final SectionSyntax sections = SectionSyntax.builder()
                .quotedQualifier('"', '\\')
                .build();
        final LineClassifier classifier = LineClassifier.of(null, sections, null);
        final String text = "[remote \"origin\"]";
        final LineShape.Section section = (LineShape.Section) classifier.classify(
                text, 0, text.length(), LineProblemSink.ignoring());
        final String name = text.substring(section.name().start(), section.name().end());
        final TextRange qualifierRange = Objects.requireNonNull(section.qualifier());
        final String qualifier = text.substring(qualifierRange.start(), qualifierRange.end());
        // name      -> "remote"
        // qualifier -> "origin"
        // @end
        // @formatter:on
        return List.of(name, qualifier);
    }
}
