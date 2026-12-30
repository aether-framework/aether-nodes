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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies analysis-host workspace state, overlays, loading and lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisHostTest {

    @Test
    @DisplayName("starts at revision one and exposes immutable empty state")
    void exposesInitialState() {
        final LanguageFeatures features = HostTestLanguage.features();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = host.snapshot();

            assertThat(host.revision()).isEqualTo(1);
            assertThat(host.features()).isSameAs(features);
            assertThat(host.generation()).isZero();
            assertThat(host.openSnapshots()).isZero();
            assertThat(host.toString()).isEqualTo("AnalysisHost[tiny, revision=1, openFiles=0, closed=false]");
            assertThat(analysis.revision()).isEqualTo(1);
            assertThat(analysis.features()).isSameAs(features);
            assertThat(analysis.openFiles()).isEmpty();
            assertThat(analysis.settings()).isEqualTo(IdeSettings.empty());
            assertThat(analysis.fileId(VfsPath.of("mem:///unseen.tiny"))).isNull();
            assertThatIllegalArgumentException().isThrownBy(() -> analysis.path(new FileId(999)))
                    .withMessage("unknown file FileId[index=999]");
            assertThat(analysis.toString()).isEqualTo("Analysis[revision=1]");
        }
    }

    @Test
    @DisplayName("bounds the language id in host summaries")
    void boundsHostSummary() {
        final String languageId = "x".repeat(60) + "😀tail";
        final LanguageFeatures features = LanguageFeatures.builder(languageId)
                .syntax(HostTestLanguage.SYNTAX)
                .build();

        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            assertThat(host.toString()).isEqualTo(
                    "AnalysisHost[" + "x".repeat(60)
                            + "..., revision=1, openFiles=0, closed=false]");
        }
    }

    @Test
    @DisplayName("applies overlays atomically in canonical path order")
    void appliesOverlays() {
        final VfsPath bPath = VfsPath.of("mem:///b.tiny");
        final VfsPath aPath = VfsPath.of("mem:///a.tiny");
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build()) {
            host.apply(WorkspaceChange.builder()
                    .setOverlay(bPath, "b", List.of())
                    .setOverlay(aPath, "a", List.of())
                    .build());
            final Analysis opened = host.snapshot();
            final FileId aFile = opened.fileId(aPath);
            final FileId bFile = opened.fileId(bPath);

            assertThat(host.revision()).isEqualTo(2);
            assertThat(opened.openFiles()).containsExactly(aFile, bFile);
            assertThat(opened.path(aFile)).isEqualTo(aPath);
            assertThat(opened.text(aFile)).extracting(SourceText::asString).isEqualTo("a");
            assertThat(opened.parse(aFile, Cancellation.NONE).text()).isSameAs(opened.text(aFile));

            host.apply(WorkspaceChange.builder().setOverlay(aPath, "a", List.of()).build());
            host.apply(WorkspaceChange.builder().build());
            assertThat(host.revision()).isEqualTo(2);

            host.apply(WorkspaceChange.builder().removeOverlay(aPath).build());
            final Analysis closedA = host.snapshot();
            assertThat(host.revision()).isEqualTo(3);
            assertThat(closedA.openFiles()).containsExactly(bFile);
            assertThat(closedA.text(aFile)).isNull();
        }
    }

    @Test
    @DisplayName("preserves exact operation order and ignores net no-op overlay changes")
    void preservesOperationOrder() {
        final VfsPath path = VfsPath.of("mem:///ordered.tiny");
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build()) {
            host.apply(WorkspaceChange.builder()
                    .setOverlay(path, "temporary", List.of())
                    .removeOverlay(path)
                    .build());
            assertThat(host.revision()).isEqualTo(1);
            assertThat(host.snapshot().openFiles()).isEmpty();

            host.apply(WorkspaceChange.builder()
                    .removeOverlay(path)
                    .setOverlay(path, "final", List.of())
                    .build());
            final Analysis analysis = host.snapshot();
            final FileId file = analysis.fileId(path);
            assertThat(host.revision()).isEqualTo(2);
            assertThat(analysis.text(file).asString()).isEqualTo("final");
        }
    }

    @Test
    @DisplayName("prefers overlays and lazily reloads memoized disk content")
    void loadsDiskAndPrefersOverlay() {
        final VfsPath path = VfsPath.of("file:///workspace/a.tiny");
        final AtomicInteger loads = new AtomicInteger();
        final AtomicReference<String> disk = new AtomicReference<>("disk one");
        final FileLoader loader = (requested, cancellation) -> {
            loads.incrementAndGet();
            return new LoadedFile(SourceText.of("other-name", disk.get(), 3), List.of());
        };
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).fileLoader(loader).build()) {
            host.apply(WorkspaceChange.builder().diskChanged(path).build());
            assertThat(host.revision()).isEqualTo(1);
            final FileId file = host.snapshot().fileId(path);

            final SourceText first = host.snapshot().text(file);
            assertThat(first.name()).isEqualTo(path.value());
            assertThat(first.asString()).isEqualTo("disk one");
            assertThat(first.bomLength()).isEqualTo(3);
            assertThat(host.snapshot().text(file)).isSameAs(first);
            assertThat(loads).hasValue(1);

            disk.set("disk two");
            host.apply(WorkspaceChange.builder().diskChanged(path).build());
            assertThat(host.snapshot().text(file).asString()).isEqualTo("disk two");
            assertThat(loads).hasValue(2);

            host.apply(WorkspaceChange.builder().setOverlay(path, "overlay", List.of()).build());
            assertThat(host.snapshot().text(file).asString()).isEqualTo("overlay");
            assertThat(loads).hasValue(2);
            host.apply(WorkspaceChange.builder().diskChanged(path).build());
            assertThat(host.snapshot().text(file).asString()).isEqualTo("overlay");
            assertThat(loads).hasValue(2);

            host.apply(WorkspaceChange.builder().removeOverlay(path).build());
            assertThat(host.snapshot().text(file).asString()).isEqualTo("disk two");
            assertThat(loads).hasValue(3);
        }
    }

    @Test
    @DisplayName("applies settings only when their structural value changes")
    void appliesSettings() {
        final IdeSettings settings = IdeSettings.of(Map.of("parser.strict", "true"));
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build()) {
            host.apply(WorkspaceChange.builder().settings(settings).build());
            final Analysis configured = host.snapshot();

            assertThat(host.revision()).isEqualTo(2);
            assertThat(configured.settings()).isEqualTo(settings);
            host.apply(WorkspaceChange.builder()
                    .settings(IdeSettings.of(Map.of("parser.strict", "true")))
                    .build());
            assertThat(host.revision()).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("folders are empty at first, the last list of a change wins, and an equal list changes nothing")
    void appliesFolders() {
        final VfsPath folder = VfsPath.of("file:///ws/");
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build()) {
            final Analysis before = host.snapshot();
            host.apply(WorkspaceChange.builder()
                    .folders(List.of(VfsPath.of("file:///other"))).folders(List.of(VfsPath.of("file:///ws"))).build());

            assertThat(host.revision()).isEqualTo(2);
            assertThat(before.folders()).isEmpty();
            assertThat(host.snapshot().folders()).containsExactly(folder);
            host.apply(WorkspaceChange.builder().folders(List.of(folder)).build());
            assertThat(host.revision()).isEqualTo(2);
            host.apply(WorkspaceChange.builder().folders(List.of()).build());
            assertThat(host.revision()).isEqualTo(3);
            assertThat(host.snapshot().folders()).isEmpty();
        }
    }

    @Test
    @DisplayName("close is idempotent and invalidates only computing operations")
    void closesIdempotently() {
        final VfsPath path = VfsPath.of("mem:///closed.tiny");
        final AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build();
        host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
        final Analysis analysis = host.snapshot();
        final FileId file = analysis.fileId(path);

        host.close();
        host.close();

        assertThat(host.revision()).isEqualTo(2);
        assertThat(host.features()).isSameAs(analysis.features());
        assertThat(host.toString()).isEqualTo("AnalysisHost[tiny, revision=2, openFiles=1, closed=true]");
        assertThat(analysis.revision()).isEqualTo(2);
        assertThat(analysis.fileId(path)).isEqualTo(file);
        assertThat(analysis.path(file)).isEqualTo(path);
        assertThat(analysis.openFiles()).containsExactly(file);
        assertThatIllegalStateException().isThrownBy(host::snapshot)
                .withMessage("the analysis host is closed");
        assertThatIllegalStateException().isThrownBy(() -> host.apply(WorkspaceChange.builder().build()))
                .withMessage("the analysis host is closed");
        assertThatThrownBy(() -> analysis.text(file))
                .isInstanceOfSatisfying(QueryCancelledException.class,
                        exception -> assertThat(exception.reason()).isSameAs(CancelReason.CLOSED));
    }
}
