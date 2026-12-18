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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies shared source-lineage span mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SpanLocatorTest {

    @Test
    @DisplayName("maps root spans and assigns their host file id")
    void mapsRootSpan() {
        final FileRegistry registry = new FileRegistry();
        final VfsPath path = VfsPath.of("mem:///root.tiny");
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of(path.value(), "abc"), path.resource());
        final HostEnvironment environment = InternalTestEnvironment.create(registry, sources, 0);

        final FileRange located = SpanLocator.locate(root.span(1, 3), environment);

        assertThat(located).isEqualTo(new FileRange(new FileId(0), TextRange.of(1, 3)));
        assertThat(registry.path(new FileId(0))).isEqualTo(path);
    }

    @Test
    @DisplayName("maps included spans to the included resource")
    void mapsIncludedSpan() {
        final FileRegistry registry = new FileRegistry();
        final VfsPath rootPath = VfsPath.of("mem:///root.tiny");
        final VfsPath includedPath = VfsPath.of("mem:///included.tiny");
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of(rootPath.value(), "i"), rootPath.resource());
        final SourceUnit included = sources.addIncluded(
                root.span(0, 1), SourceText.of(includedPath.value(), "abcd"), includedPath.resource());
        final HostEnvironment environment = InternalTestEnvironment.create(registry, sources, 0);

        final FileRange located = SpanLocator.locate(included.span(1, 3), environment);

        assertThat(located.range()).isEqualTo(TextRange.of(1, 3));
        assertThat(registry.path(located.file())).isEqualTo(includedPath);
    }

    @Test
    @DisplayName("returns null for swept units and spans outside source text")
    void rejectsUnavailableSpans() {
        final FileRegistry registry = new FileRegistry();
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("mem:///root.tiny", "x"));
        final HostEnvironment environment = InternalTestEnvironment.create(registry, sources, 0);

        assertThat(SpanLocator.locate(
                de.splatgames.aether.nodes.source.Span.of(root.id(), 0, 2), environment)).isNull();
        sources.sweep(unit -> false);
        assertThat(SpanLocator.locate(root.span(0, 1), environment)).isNull();
    }

    @Test
    @DisplayName("rejects null arguments")
    void rejectsNulls() {
        final HostEnvironment environment = InternalTestEnvironment.create(
                new FileRegistry(), SourceMap.create(), 0);

        assertThatNullPointerException().isThrownBy(() -> SpanLocator.locate(null, environment))
                .withMessage("span");
        assertThatNullPointerException().isThrownBy(() -> SpanLocator.locate(
                de.splatgames.aether.nodes.source.Span.of(
                        de.splatgames.aether.nodes.source.SourceId.of(0), 0, 0), null))
                .withMessage("environment");
    }
}
