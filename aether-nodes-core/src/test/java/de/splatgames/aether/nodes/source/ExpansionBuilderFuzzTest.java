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

package de.splatgames.aether.nodes.source;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes expansion append sequences and validates completed segment invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpansionBuilderFuzzTest {

    @FuzzTest
    @DisplayName("random valid append sequences remain contiguous bounded and materializable")
    void expansionInvariants(@NotNull final FuzzedDataProvider data) {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "abcdef"));
        final ScratchBuffer scratch = map.openScratch("scratch", null);
        final Span scratchText = scratch.append("uvwxyz");
        final ExpansionBuilder builder = map.beginExpansion(root.span(), "FUZZ", ExpansionKind.OTHER)
                .layout(data.consumeBoolean() ? ExpansionLayout.TEXT : ExpansionLayout.VIRTUAL);
        final int operations = data.consumeInt(0, 64);
        for (int operation = 0; operation < operations; operation++) {
            final int choice = data.consumeInt(0, 6);
            if (choice == 0 || choice == 1) {
                final int first = data.consumeInt(0, root.length());
                final int second = data.consumeInt(0, root.length());
                final int start = Math.min(first, second);
                final int end = Math.max(first, second);
                final SegmentRole role = choice == 0 ? SegmentRole.DEFINITION : SegmentRole.ARGUMENT;
                if (data.consumeBoolean()) {
                    builder.appendCopied(root.span(start, end), role, root.span(0, 0));
                } else {
                    builder.appendCopied(root.span(start, end), role);
                }
            } else if (choice == 2) {
                builder.appendSynthesized(data.consumeString(8));
            } else if (choice == 3) {
                final int first = data.consumeInt(0, scratchText.length());
                final int second = data.consumeInt(0, scratchText.length());
                builder.appendSpelled(Span.of(
                        scratch.unit(), Math.min(first, second), Math.max(first, second)));
            } else {
                tryConfigure(builder, choice, data);
            }
        }

        final SourceUnit unit = builder.finish();
        final SegmentMap segments = unit.segments();
        int expectedStart = 0;
        for (int index = 0; index < segments.size(); index++) {
            if (segments.start(index) != expectedStart || segments.segmentLength(index) < 1) {
                throw new AssertionError("segments are not positive and contiguous");
            }
            expectedStart += segments.segmentLength(index);
            if (segments.role(index) != SegmentRole.SYNTHESIZED) {
                final Span origin = segments.origin(index);
                if (origin == null || origin.length() != segments.segmentLength(index)) {
                    throw new AssertionError("copied segment lost its one-to-one origin");
                }
                if (map.findUnit(origin.unit()) == null || origin.end() > map.originLength(origin.unit().index())) {
                    throw new AssertionError("copied segment origin left the source map");
                }
            }
        }
        if (expectedStart != unit.length() || segments.length() != unit.length()) {
            throw new AssertionError("segment coverage differs from unit length");
        }
        if (unit.text().length() != segments.length()) {
            throw new AssertionError("materialized text length differs from segment coverage");
        }
    }

    /**
     * Applies a configuration call and accepts only its documented content-lock failure.
     *
     * @param builder the fuzzed expansion builder
     * @param choice the selected configuration operation
     * @param data the remaining fuzz input
     */
    private static void tryConfigure(@NotNull final ExpansionBuilder builder, final int choice,
                                     @NotNull final FuzzedDataProvider data) {
        try {
            if (choice == 4) {
                builder.hygiene(data.consumeBoolean() ? HygieneMode.NONE : HygieneMode.CALL_SITE);
            } else if (choice == 5) {
                builder.detail(data.consumeBoolean() ? ProvenanceDetail.FULL : ProvenanceDetail.FLATTENED);
            } else {
                builder.unitName(data.consumeString(16));
            }
        } catch (final IllegalStateException exception) {
            if (!"expansion content has already been appended".equals(exception.getMessage())) {
                throw exception;
            }
        }
    }
}
