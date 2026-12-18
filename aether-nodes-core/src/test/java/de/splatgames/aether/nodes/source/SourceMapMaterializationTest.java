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

import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative lazy materialization and stable text publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapMaterializationTest {

    @Test
    @DisplayName("virtual text combines copied one-to-one and pooled synthesized segments")
    void materializesCopiedAndPooledSegments() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "abcdef"));
        final SourceUnit unit = map.beginExpansion(root.span(), "MIXED", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendCopied(root.span(1, 3), SegmentRole.ARGUMENT)
                .appendSynthesized("+")
                .appendCopied(root.span(4, 6), SegmentRole.DEFINITION)
                .finish();

        assertAll(
                () -> assertThat(unit.isMaterialized()).isFalse(),
                () -> assertThat(unit.length()).isEqualTo(5),
                () -> assertThat(unit.toString()).isEqualTo("#1 expanded <MIXED expansion> (5 chars)"),
                () -> assertThat(unit.isMaterialized()).isFalse());

        final SourceText first = unit.text();
        final SourceText second = unit.text();
        assertAll(
                () -> assertThat(first.asString()).isEqualTo("bc+ef"),
                () -> assertThat(second).isSameAs(first),
                () -> assertThat(unit.isMaterialized()).isTrue());
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("256 virtual levels materialize on a 256 KiB stack without recursion")
    void materializesDeepChainIteratively() throws InterruptedException {
        final SourceMap map = SourceMap.create();
        SourceUnit current = map.addRoot(SourceText.of("root", "origin"));
        for (int depth = 0; depth < 256; depth++) {
            current = map.beginExpansion(current.span(), "L" + depth, ExpansionKind.OTHER)
                    .layout(ExpansionLayout.VIRTUAL)
                    .appendCopied(current.span(), SegmentRole.ARGUMENT)
                    .finish();
        }
        final SourceUnit deepest = current;
        final AtomicReference<String> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                result.set(deepest.text().asString());
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "deep-materialize", 256L * 1024L);

        thread.start();
        thread.join();

        assertAll(
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(result.get()).isEqualTo("origin"));
    }

    @Test
    @DisplayName("a removed origin makes later materialization fail without changing the known length")
    void rejectsMaterializationAfterOriginRemoval() {
        final SourceMap map = SourceMap.create();
        final ResourceId resource = ResourceId.virtual("root");
        final SourceUnit root = map.addRoot(SourceText.of("root", "old"), resource);
        final SourceUnit unit = map.beginExpansion(root.span(), "COPY", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        map.addRoot(SourceText.of("root", "new"), resource);

        final int removed = map.sweep((final SourceUnit ignored) -> true);

        assertAll(
                () -> assertThat(removed).isEqualTo(2),
                () -> assertThat(unit.length()).isEqualTo(3),
                () -> assertThat(unit.isMaterialized()).isFalse(),
                () -> assertThatIllegalStateException().isThrownBy(unit::text)
                        .withMessageContaining("origin #0 has been removed"));
    }

    @Test
    @DisplayName("sweeping retained virtual units never materializes them")
    void sweepDoesNotMaterializeRetainedUnits() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "text"));
        final SourceUnit unit = map.beginExpansion(root.span(), "COPY", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();

        final int removed = map.sweep((final SourceUnit ignored) -> true);

        assertAll(
                () -> assertThat(removed).isZero(),
                () -> assertThat(unit.isMaterialized()).isFalse());
    }

    @Test
    @DisplayName("UTF-16 offsets preserve split surrogate pairs exactly")
    void preservesSurrogatePairHalves() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "A😀B"));
        final SourceUnit unit = map.beginExpansion(root.span(), "SURROGATE", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendCopied(root.span(0, 2), SegmentRole.ARGUMENT)
                .appendCopied(root.span(2, 4), SegmentRole.DEFINITION)
                .finish();

        assertAll(
                () -> assertThat(unit.length()).isEqualTo(4),
                () -> assertThat(unit.text().asString()).isEqualTo("A😀B"));
    }

    @Test
    @DisplayName("CRLF copied across a segment boundary remains one line terminator")
    void preservesCrLfAcrossSegments() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "a\r\nb"));
        final SourceUnit unit = map.beginExpansion(root.span(), "LINES", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendCopied(root.span(0, 2), SegmentRole.DEFINITION)
                .appendCopied(root.span(2, 4), SegmentRole.ARGUMENT)
                .finish();

        assertAll(
                () -> assertThat(unit.text().asString()).isEqualTo("a\r\nb"),
                () -> assertThat(unit.text().lines().lineCount()).isEqualTo(2),
                () -> assertThat(unit.text().lines().terminatorLength(0)).isEqualTo(2));
    }
}
