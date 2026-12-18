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

package de.splatgames.aether.nodes.diagnostic.render;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes legal source lineages and bounded provenance and edit-mapping invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProvenanceFuzzTest {

    @FuzzTest
    @DisplayName("legal random lineages resolve deterministically within the frame bound")
    void resolveTerminates(@NotNull final FuzzedDataProvider data) {
        final SourceLimits limits = SourceLimits.defaults()
                .withMaxIncludeDepth(512)
                .withMaxExpansionDepth(512);
        final SourceMap sources = SourceMap.create(limits);
        SourceUnit current = sources.addRoot(SourceText.of("root", "x" + data.consumeString(32)));
        final int operations = data.consumeInt(0, 64);
        for (int operation = 0; operation < operations; operation++) {
            final int choice = data.consumeInt(0, 3);
            if (choice == 0) {
                current = sources.addIncluded(current.span(),
                        SourceText.of("include-" + operation, current.text().asString()),
                        ResourceId.virtual("include-" + operation));
            } else if (choice == 1 || choice == 2) {
                final ExpansionKind kind = choice == 1
                        ? ExpansionKind.FUNCTION_MACRO : ExpansionKind.PREPROCESSED_OUTPUT;
                current = sources.beginExpansion(current.span(), "expansion-" + operation, kind)
                        .appendCopied(current.span(), SegmentRole.ARGUMENT)
                        .finish();
            } else {
                current = sources.addSynthetic(
                        SourceText.of("synthetic-" + operation, "x"), "synthetic-" + operation,
                        data.consumeBoolean() ? current.span() : null);
            }
        }
        final int first = data.consumeInt(0, current.length());
        final int second = data.consumeInt(0, current.length());
        final Span span = current.span(Math.min(first, second), Math.max(first, second));

        final ResolvedSpan resolved = Provenance.resolve(span, sources);
        final ResolvedSpan repeated = Provenance.resolve(span, sources);
        if (resolved.frames().size() > 256 || !resolved.equals(repeated)) {
            throw new AssertionError("resolution exceeded its bound or changed between calls");
        }
        if (resolved.display() != null && !Provenance.isEditable(resolved.display().unit(), sources)) {
            throw new AssertionError("display span is not editable");
        }

        final Suggestion suggestion = Suggestion.of(
                Message.text("replace"), Applicability.MAYBE_INCORRECT,
                List.of(TextEdit.replace(span, "z")));
        final Suggestion mapped = Provenance.mapToEditable(suggestion, sources);
        if (mapped != null) {
            for (final TextEdit edit : mapped.edits()) {
                if (!Provenance.isEditable(edit.span().unit(), sources)) {
                    throw new AssertionError("mapped edit is not editable");
                }
            }
        }
    }
}
