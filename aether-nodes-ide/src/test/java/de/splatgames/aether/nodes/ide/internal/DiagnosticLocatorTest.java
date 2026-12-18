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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.IdeCodes;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies source-lineage diagnostics mapped to host-local ranges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiagnosticLocatorTest {

    @Test
    @DisplayName("maps roots and secondary labels then sorts by path and accumulation order")
    void mapsAndSortsDiagnostics() {
        final FileRegistry registry = new FileRegistry();
        final VfsPath bPath = VfsPath.of("mem:///b.tiny");
        final VfsPath aPath = VfsPath.of("mem:///a.tiny");
        final FileId bFile = registry.assign(bPath);
        final FileId aFile = registry.assign(aPath);
        final SourceMap sources = SourceMap.create();
        final SourceUnit bUnit = sources.addRoot(SourceText.of(bPath.value(), "bbb"), bPath.resource());
        final SourceUnit aUnit = sources.addRoot(SourceText.of(aPath.value(), "aaa"), aPath.resource());
        final Diagnostic b = Diagnostic.builder(Severity.WARNING, Message.text("b"))
                .label(Label.primary(bUnit.span(1, 2)))
                .label(Label.secondary(aUnit.span(0, 1), "related a"))
                .build();
        final Diagnostic aFirst = Diagnostic.warning(aUnit.span(2, 3), "a first");
        final Diagnostic aSecond = Diagnostic.warning(aUnit.span(2, 3), "a second");
        final HostEnvironment environment = InternalTestEnvironment.create(registry, sources, 0);

        final List<FileDiagnostic> mapped = DiagnosticLocator.map(
                List.of(b, aFirst, aSecond), bFile, environment, Cancellation.NONE);

        assertThat(mapped).extracting(FileDiagnostic::file).containsExactly(aFile, aFile, bFile);
        assertThat(mapped).extracting(item -> item.diagnostic().message().toPlainString())
                .containsExactly("a first", "a second", "b");
        assertThat(mapped.getLast().range()).isEqualTo(TextRange.of(1, 2));
        assertThat(mapped.getLast().related()).singleElement().satisfies(related -> {
            assertThat(related.location().file()).isEqualTo(aFile);
            assertThat(related.location().range()).isEqualTo(TextRange.of(0, 1));
            assertThat(related.message()).isEqualTo("related a");
        });
    }

    @Test
    @DisplayName("maps diagnostics in included resources to their own virtual files")
    void mapsIncludedFiles() {
        final FileRegistry registry = new FileRegistry();
        final VfsPath rootPath = VfsPath.of("mem:///root.tiny");
        final VfsPath includedPath = VfsPath.of("mem:///included.tiny");
        final FileId rootFile = registry.assign(rootPath);
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of(rootPath.value(), "i"), rootPath.resource());
        final SourceUnit included = sources.addIncluded(
                root.span(0, 1), SourceText.of(includedPath.value(), "abc"), includedPath.resource());
        final Diagnostic diagnostic = Diagnostic.warning(included.span(1, 3), "included");
        final HostEnvironment environment = InternalTestEnvironment.create(registry, sources, 0);

        final List<FileDiagnostic> mapped = DiagnosticLocator.map(
                List.of(diagnostic), rootFile, environment, Cancellation.NONE);

        assertThat(mapped).singleElement().satisfies(item -> {
            assertThat(registry.path(item.file())).isEqualTo(includedPath);
            assertThat(item.range()).isEqualTo(TextRange.of(1, 3));
            assertThat(item.diagnostic()).isSameAs(diagnostic);
        });
    }

    @Test
    @DisplayName("maps located notes and trace frames to related locations")
    void mapsLocatedNotesAndTraceFrames() {
        final FileRegistry registry = new FileRegistry();
        final VfsPath path = VfsPath.of("mem:///root.tiny");
        final FileId file = registry.assign(path);
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of(path.value(), "abcd"), path.resource());
        final Note note = Note.of(NoteKind.NOTE, Message.text("explanation"),
                List.of(Label.secondary(root.span(1, 2), "ignored label text")));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.WARNING, Message.text("warning"))
                .label(Label.primary(root.span(0, 1)))
                .child(note)
                .trace(new TraceFrame(Message.text("called from here"), root.span(2, 3)))
                .build();
        final HostEnvironment environment = InternalTestEnvironment.create(registry, sources, 0);

        final FileDiagnostic mapped = DiagnosticLocator.map(
                List.of(diagnostic), file, environment, Cancellation.NONE).getFirst();

        assertThat(mapped.related()).extracting(item -> item.location().range())
                .containsExactly(TextRange.of(1, 2), TextRange.of(2, 3));
        assertThat(mapped.related()).extracting(item -> item.message())
                .containsExactly("note: explanation", "called from here");
    }

    @Test
    @DisplayName("maps expansion sites and nested include directives")
    void mapsExpansionAndIncludeProvenance() {
        final FileRegistry registry = new FileRegistry();
        final VfsPath rootPath = VfsPath.of("mem:///root.tiny");
        final VfsPath bPath = VfsPath.of("mem:///b.tiny");
        final VfsPath cPath = VfsPath.of("mem:///c.tiny");
        final FileId rootFile = registry.assign(rootPath);
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of(rootPath.value(), "F"), rootPath.resource());
        final SourceUnit b = sources.addIncluded(
                root.span(0, 1), SourceText.of(bPath.value(), "b"), bPath.resource());
        final SourceUnit c = sources.addIncluded(
                b.span(0, 1), SourceText.of(cPath.value(), "c"), cPath.resource());
        final SourceUnit expanded = sources.beginExpansion(c.span(), "F", ExpansionKind.FUNCTION_MACRO)
                .definition(b.span())
                .appendCopied(c.span(), SegmentRole.ARGUMENT)
                .finish();
        final Diagnostic diagnostic = Diagnostic.warning(expanded.span(), "expanded");
        final HostEnvironment environment = InternalTestEnvironment.create(registry, sources, 0);

        final FileDiagnostic mapped = DiagnosticLocator.map(
                List.of(diagnostic), rootFile, environment, Cancellation.NONE).getFirst();

        assertThat(mapped.related()).extracting(item -> item.message())
                .containsExactly("in this expansion of `F`", "in the definition of `F`");
        assertThat(mapped.includedFrom()).extracting(range -> registry.path(range.file()))
                .containsExactly(bPath, rootPath);
        assertThat(mapped.includedFrom()).extracting(FileRange::range)
                .containsExactly(TextRange.of(0, 1), TextRange.of(0, 1));
    }

    @Test
    @DisplayName("maps generated include directives through their physical expansion anchors")
    void mapsGeneratedIncludeDirectives() {
        final FileRegistry registry = new FileRegistry();
        final VfsPath rootPath = VfsPath.of("mem:///root.tiny");
        final VfsPath bPath = VfsPath.of("mem:///b.tiny");
        final VfsPath cPath = VfsPath.of("mem:///c.tiny");
        final FileId rootFile = registry.assign(rootPath);
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of(rootPath.value(), "r"), rootPath.resource());
        final SourceUnit b = sources.addIncluded(
                root.span(), SourceText.of(bPath.value(), "b"), bPath.resource());
        final SourceUnit generatedDirective = sources.beginExpansion(b.span(), "F", ExpansionKind.OBJECT_MACRO)
                .appendSynthesized("i")
                .finish();
        final SourceUnit c = sources.addIncluded(
                generatedDirective.span(), SourceText.of(cPath.value(), "c"), cPath.resource());
        final Diagnostic diagnostic = Diagnostic.warning(c.span(), "included");
        final HostEnvironment environment = InternalTestEnvironment.create(registry, sources, 0);

        final FileDiagnostic mapped = DiagnosticLocator.map(
                List.of(diagnostic), rootFile, environment, Cancellation.NONE).getFirst();

        assertThat(mapped.includedFrom()).extracting(range -> registry.path(range.file()))
                .containsExactly(bPath, rootPath);
    }

    @Test
    @DisplayName("reanchors unmappable primaries and adds an immediate warning")
    void reanchorsUnmappableLocations() {
        final FileRegistry registry = new FileRegistry();
        final FileId requested = registry.assign(VfsPath.of("mem:///requested.tiny"));
        final SourceMap sources = SourceMap.create();
        final SourceUnit removed = sources.addRoot(SourceText.of("mem:///gone.tiny", "x"));
        final Diagnostic unmappable = Diagnostic.warning(removed.span(0, 1), "gone");
        sources.sweep(root -> false);
        final Diagnostic locationless = Diagnostic.builder(Severity.WARNING, Message.text("load")).build();
        final HostEnvironment environment = InternalTestEnvironment.create(registry, sources, 0);

        final List<FileDiagnostic> mapped = DiagnosticLocator.map(
                List.of(unmappable, locationless), requested, environment, Cancellation.NONE);

        assertThat(mapped).hasSize(3);
        assertThat(mapped.get(0).diagnostic()).isSameAs(unmappable);
        assertThat(mapped.get(0).range()).isEqualTo(TextRange.of(0, 0));
        assertThat(mapped.get(1).diagnostic().code()).isSameAs(IdeCodes.UNMAPPED_LOCATION);
        assertThat(mapped.get(1).diagnostic().message().toPlainString())
                .isEqualTo("diagnostic location in #0 does not belong to a workspace file");
        assertThat(mapped.get(2).diagnostic()).isSameAs(locationless);
    }

    @Test
    @DisplayName("validates inputs and observes cancellation before mapping")
    void validatesAndCancels() {
        final FileRegistry registry = new FileRegistry();
        final FileId requested = registry.assign(VfsPath.of("mem:///requested.tiny"));
        final HostEnvironment environment = InternalTestEnvironment.create(registry, SourceMap.create(), 0);
        final List<Diagnostic> withNull = new ArrayList<>();
        withNull.add(null);

        assertThatNullPointerException()
                .isThrownBy(() -> DiagnosticLocator.map(null, requested, environment, Cancellation.NONE))
                .withMessage("accumulated");
        assertThatNullPointerException()
                .isThrownBy(() -> DiagnosticLocator.map(withNull, requested, environment, Cancellation.NONE))
                .withMessage("accumulated[0]");
        assertThatIllegalArgumentException().isThrownBy(() -> DiagnosticLocator.map(
                        List.of(), new FileId(99), environment, Cancellation.NONE))
                .withMessage("unknown file FileId[index=99]");
        try (CancellationSource cancellation = CancellationSource.create()) {
            cancellation.cancel();
            assertThatThrownBy(() -> DiagnosticLocator.map(
                    List.of(Diagnostic.builder(Severity.WARNING, Message.text("cancelled")).build()),
                    requested, environment, cancellation.token())).isInstanceOf(CancelledException.class);
        }
    }
}
