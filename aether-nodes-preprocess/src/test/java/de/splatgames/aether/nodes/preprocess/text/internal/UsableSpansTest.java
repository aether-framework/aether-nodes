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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.preprocess.text.TemplateTextMacro;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that optional macro provenance is accepted only in the current live lineage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UsableSpansTest {

    @Test
    @DisplayName("accepts live in-bounds definition and exact body spans")
    void acceptsUsableSpans() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("macros.cfg", "@define X value"));
        final Span definition = unit.span();
        final Span body = unit.span(10, 15);
        final TemplateTextMacro macro = new TemplateTextMacro("X", List.of(), "value", body, definition);

        assertAll(
                () -> assertThat(UsableSpans.definition(sources, macro)).isEqualTo(definition),
                () -> assertThat(UsableSpans.body(sources, macro)).isEqualTo(body),
                () -> assertThat(UsableSpans.isLiveAndInBounds(sources, body)).isTrue());
    }

    @Test
    @DisplayName("rejects a live index whose text differs from the authoritative body")
    void rejectsForeignLineageSpelling() {
        final SourceMap original = SourceMap.create();
        final SourceUnit originalUnit = original.addRoot(SourceText.of("old.cfg", "value"));
        final TemplateTextMacro macro = new TemplateTextMacro(
                "X", List.of(), "value", originalUnit.span(), originalUnit.span());
        final SourceMap current = SourceMap.create();
        current.addRoot(SourceText.of("new.cfg", "other"));

        assertAll(
                () -> assertThat(UsableSpans.body(current, macro)).isNull(),
                () -> assertThat(UsableSpans.definition(current, macro)).isEqualTo(originalUnit.span()));
    }

    @Test
    @DisplayName("rejects null or non-live optional spans")
    void rejectsMissingSpans() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.cfg", "x"));
        final SourceMap other = SourceMap.create();
        other.addRoot(SourceText.of("zero.cfg", "z"));
        final SourceUnit nonLive = other.addRoot(SourceText.of("one.cfg", "x"));
        final TemplateTextMacro macro = new TemplateTextMacro("X", List.of(), "x", nonLive.span(), null);

        assertAll(
                () -> assertThat(UsableSpans.definition(sources, macro)).isNull(),
                () -> assertThat(UsableSpans.body(sources, macro)).isNull(),
                () -> assertThat(UsableSpans.isLiveAndInBounds(sources, null)).isFalse(),
                () -> assertThat(UsableSpans.isLiveAndInBounds(sources, unit.span())).isTrue());
    }
}
