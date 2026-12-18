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

package de.splatgames.aether.nodes.emit.sourcemap;

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies export-time source span resolution and coordinate conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SpanResolverTest {

    @Test
    @DisplayName("original resolution uses the span unit and UTF-16 start coordinate")
    void resolvesOriginalCoordinate() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.pk", "a\r\n😀x"));
        final SpanResolver.Origin origin = new SpanResolver(sources, SpanResolution.ORIGINAL)
                .resolve(unit.span(5, 6));

        assertAll(
                () -> assertThat(origin).isNotNull(),
                () -> assertThat(origin.unit()).isSameAs(unit),
                () -> assertThat(origin.line()).isEqualTo(1),
                () -> assertThat(origin.column()).isEqualTo(2));
    }

    @Test
    @DisplayName("display resolution omits unanchored synthetic spans while original resolution keeps them")
    void distinguishesResolutionModes() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit synthetic = sources.addSynthetic(
                SourceText.of("generated", "x"), "generated", null);

        final SpanResolver.Origin display = new SpanResolver(sources, SpanResolution.DISPLAY)
                .resolve(synthetic.span());
        final SpanResolver.Origin original = new SpanResolver(sources, SpanResolution.ORIGINAL)
                .resolve(synthetic.span());

        assertAll(
                () -> assertThat(display).isNull(),
                () -> assertThat(original).isNotNull(),
                () -> assertThat(original.unit()).isSameAs(synthetic));
    }

    @Test
    @DisplayName("unknown removed and out-of-range source locations are absent")
    void omitsUnavailableLocations() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit removed = sources.addRoot(SourceText.of("a.pk", "abc"));
        final Span removedSpan = removed.span(0, 1);
        sources.sweep(_ -> false);
        final SpanResolver resolver = new SpanResolver(sources, SpanResolution.ORIGINAL);

        assertAll(
                () -> assertThat(resolver.resolve(removedSpan)).isNull(),
                () -> assertThat(resolver.resolve(new Span(SourceId.of(99), 0, 0))).isNull());

        final SourceMap live = SourceMap.create();
        final SourceUnit unit = live.addRoot(SourceText.of("b.pk", "x"));
        assertThat(new SpanResolver(live, SpanResolution.ORIGINAL)
                .resolve(new Span(unit.id(), 2, 2))).isNull();
    }

    @Test
    @DisplayName("resolver constructor and operation reject null references")
    void rejectsNulls() {
        final SourceMap sources = SourceMap.create();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SpanResolver(null, SpanResolution.ORIGINAL))
                        .withMessage("sources"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SpanResolver(sources, null))
                        .withMessage("resolution"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SpanResolver(sources, SpanResolution.ORIGINAL).resolve(null))
                        .withMessage("span"));
    }
}
