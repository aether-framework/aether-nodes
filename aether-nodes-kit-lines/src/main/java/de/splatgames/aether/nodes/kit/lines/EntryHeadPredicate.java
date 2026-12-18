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

package de.splatgames.aether.nodes.kit.lines;

import de.splatgames.aether.nodes.kit.lines.shape.LineClassifier;
import de.splatgames.aether.nodes.kit.lines.shape.LineProblemSink;
import de.splatgames.aether.nodes.kit.lines.shape.LineShape;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Recognizes physical lines that classify as value-bearing entry heads.
 *
 * <p>A named predicate keeps automatic indentation wiring deterministic and prevents a lambda implementation class name
 * from entering diagnostics or summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EntryHeadPredicate implements LinePredicate {

    /**
     * Classifier shared with the enclosing line format.
     */
    @NotNull
    private final LineClassifier classifier;

    /**
     * Creates a predicate backed by one immutable classifier.
     *
     * @param classifier the line-format classifier
     * @throws NullPointerException if {@code classifier} is {@code null}
     */
    EntryHeadPredicate(@NotNull final LineClassifier classifier) {
        this.classifier = Objects.requireNonNull(classifier, "classifier");
    }

    /**
     * Accepts only entry shapes that have a delimiter and value.
     *
     * @param text the complete source-unit text
     * @param start the inclusive physical-line start
     * @param contentEnd the exclusive line-content end
     * @return {@code true} for a delimited entry
     */
    @Contract(pure = true)
    @Override
    public boolean test(@NotNull final String text, final int start, final int contentEnd) {
        final LineShape shape = this.classifier.classify(
                text, start, contentEnd, LineProblemSink.ignoring());
        return shape instanceof LineShape.Entry entry && entry.delimiter() != null;
    }

    /**
     * Returns a stable human-readable role instead of an implementation-class name.
     *
     * @return {@code "entry head predicate"}
     */
    @NotNull
    @Override
    public String toString() {
        return "entry head predicate";
    }
}
