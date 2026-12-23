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
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.EnvironmentValue;
import de.splatgames.aether.nodes.source.resource.ListingResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies tracked provider context values, lifetime and VFS resolution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class FeatureContextTest {

    /**
     * Trivial nested query used to exercise context lifetime checks.
     */
    private static final QueryDef<String, String> ECHO = QueryDef.of("feature-context-echo",
            (context, key) -> key);

    @Test
    @DisplayName("shares the syntax root identity and invalidates every context method after return")
    @SuppressWarnings("ReferenceEquality")
    void sharesIdentityAndEnforcesLifetime() {
        final AtomicReference<SourceUnit> syntaxUnit = new AtomicReference<>();
        final AtomicReference<FeatureContext> captured = new AtomicReference<>();
        final AtomicReference<ResourceResolver> resolver = new AtomicReference<>();
        final AtomicBoolean exactValues = new AtomicBoolean();
        final SyntaxProvider syntax = (text, sources, unit, diagnostics, cancellation) -> {
            syntaxUnit.set(unit);
            return HostTestLanguage.SYNTAX.parse(text, sources, unit, diagnostics, cancellation);
        };
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(syntax)
                .diagnostics((context, diagnostics) -> {
                    captured.set(context);
                    resolver.set(context.resolver());
                    assertThatNullPointerException().isThrownBy(() -> context.locate(null)).withMessage("span");
                    exactValues.set(context.unit() == syntaxUnit.get()
                            && context.syntax().tree().unit().equals(context.unit().id())
                            && context.text() == context.syntax().text()
                            && context.path().equals(VfsPath.of("mem:///context.tiny"))
                            && context.file().equals(context.analysis().fileId(context.path()))
                            && context.analysis().revision() == 2
                            && context.settings().equals(IdeSettings.empty())
                            && context.query(ECHO, "value").equals("value")
                            && context.unit().name().equals("mem:///context.tiny")
                            && context.unit().resource().equals(context.path().resource())
                            && Objects.equals(context.locate(context.unit().span(0, 1)),
                            new FileRange(context.file(), TextRange.of(0, 1)))
                            && context.locate(Span.of(SourceId.of(1_000_000), 0, 0)) == null
                            && context.locate(Span.of(context.unit().id(), 0, 2)) == null);
                })
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final VfsPath path = VfsPath.of("mem:///context.tiny");
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(path));

            assertThat(host.snapshot().diagnostics(file, Cancellation.NONE)).isEmpty();
            assertThat(exactValues).isTrue();

            final FeatureContext context = Objects.requireNonNull(captured.get());
            final ResourceResolver closedResolver = Objects.requireNonNull(resolver.get());
            assertInactive(context, closedResolver, path);
        }
    }

    @Test
    @DisplayName("resolves and loads tracked overlays with denied ambient access")
    void resolvesWorkspaceResources() {
        final AtomicReference<List<Object>> observed = new AtomicReference<>();
        final VfsPath mainPath = VfsPath.of("mem:///dir/main.tiny");
        final VfsPath relativePath = VfsPath.of("mem:///dir/found.tiny");
        final VfsPath absolutePath = VfsPath.of("mem:///other.tiny");
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    final ResourceResolver vfs = context.resolver();
                    final ResourceLookup relative = vfs.resolve("found.tiny", context.path().resource());
                    final ResourceLookup absolute = vfs.resolve("/other.tiny", context.path().resource());
                    final ResourceLookup direct = vfs.resolve(relativePath.value(), null);
                    final ResourceLookup missing = vfs.resolve("missing.tiny", context.path().resource());
                    final LoadResult loaded = vfs.load(relativePath.resource(), context.cancellation());
                    final LoadResult missingLoad = vfs.load(
                            ResourceId.parse("mem:///dir/missing.tiny"), context.cancellation());
                    observed.set(List.of(
                            vfs.resolve("", context.path().resource()),
                            vfs.resolve("bad\0name", context.path().resource()),
                            vfs.resolve("relative.tiny", null),
                            vfs.resolve("relative.tiny", ResourceId.parse("untitled:main")),
                            relative, absolute, direct, missing, loaded, missingLoad,
                            vfs.list(ResourceId.parse("mem:///dir/"), context.cancellation()),
                            vfs.environment("HOME")));
                })
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            host.apply(WorkspaceChange.builder()
                    .setOverlay(mainPath, "main", List.of())
                    .setOverlay(relativePath, "relative", List.of())
                    .setOverlay(absolutePath, "absolute", List.of())
                    .build());
            final FileId mainFile = Objects.requireNonNull(host.snapshot().fileId(mainPath));

            assertThat(host.snapshot().diagnostics(mainFile, Cancellation.NONE)).isEmpty();

            final List<Object> values = Objects.requireNonNull(observed.get());
            assertThat(values.get(0)).isEqualTo(new ResourceLookup.Invalid("empty request"));
            assertThat(values.get(1)).isEqualTo(new ResourceLookup.Invalid("request contains a NUL character"));
            assertThat(values.get(2)).isEqualTo(
                    new ResourceLookup.Invalid("relative request without an including resource"));
            assertThat(values.get(3)).isEqualTo(new ResourceLookup.Invalid(
                    "including resource is not hierarchical: untitled:main"));
            assertThat(values.get(4)).isEqualTo(new ResourceLookup.Found(relativePath.resource()));
            assertThat(values.get(5)).isEqualTo(new ResourceLookup.Found(absolutePath.resource()));
            assertThat(values.get(6)).isEqualTo(new ResourceLookup.Found(relativePath.resource()));
            assertThat(values.get(7)).isEqualTo(
                    new ResourceLookup.NotFound(List.of("mem:///dir/missing.tiny")));
            assertThat(values.get(8)).isEqualTo(new LoadResult.Loaded(
                    SourceText.of(relativePath.value(), "relative"), StandardCharsets.UTF_8, false));
            assertThat(values.get(9)).isEqualTo(new LoadResult.Failed(
                    new LoadProblem("mem:///dir/missing.tiny", LoadProblem.Kind.IO, -1, "no such file"), null));
            assertThat(values.get(10)).isEqualTo(
                    new ListingResult.Denied("directory listing is not supported"));
            assertThat(values.get(11)).isEqualTo(
                    new EnvironmentValue.Denied("environment access is not granted"));
        }
    }

    @Test
    @DisplayName("settings invalidate only providers that tracked them")
    void tracksSettingsDependencies() {
        final AtomicBoolean readSettings = new AtomicBoolean(true);
        final AtomicInteger calls = new AtomicInteger();
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    calls.incrementAndGet();
                    if (readSettings.get()) {
                        context.settings();
                    }
                })
                .build();
        final VfsPath path = VfsPath.of("mem:///settings.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(path));
            host.snapshot().diagnostics(file, Cancellation.NONE);
            assertThat(calls).hasValue(1);

            host.apply(WorkspaceChange.builder()
                    .settings(IdeSettings.of(Map.of("mode", "one")))
                    .build());
            host.snapshot().diagnostics(file, Cancellation.NONE);
            assertThat(calls).hasValue(2);

            readSettings.set(false);
            host.apply(WorkspaceChange.builder().setOverlay(path, "b", List.of()).build());
            host.snapshot().diagnostics(file, Cancellation.NONE);
            assertThat(calls).hasValue(3);

            host.apply(WorkspaceChange.builder()
                    .settings(IdeSettings.of(Map.of("mode", "two")))
                    .build());
            host.snapshot().diagnostics(file, Cancellation.NONE);
            assertThat(calls).hasValue(3);
        }
    }

    @Test
    @DisplayName("diagnostics that read the folders are computed again when the folders change, and only then")
    void tracksFolders() {
        final List<List<VfsPath>> seen = new CopyOnWriteArrayList<>();
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> seen.add(context.folders()))
                .build();
        final VfsPath path = VfsPath.of("mem:///folders.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(path));
            host.snapshot().diagnostics(file, Cancellation.NONE);
            host.apply(WorkspaceChange.builder().folders(List.of(VfsPath.of("mem:///ws"))).build());
            host.snapshot().diagnostics(file, Cancellation.NONE);
            host.apply(WorkspaceChange.builder().settings(IdeSettings.of(Map.of("mode", "one"))).build());
            host.snapshot().diagnostics(file, Cancellation.NONE);

            assertThat(seen).containsExactly(List.of(), List.of(VfsPath.of("mem:///ws/")));
        }
    }

    @Test
    @DisplayName("a request reads the folders of its revision, and a kept context refuses")
    void readsFoldersInRequest() {
        final AtomicReference<FeatureContext> kept = new AtomicReference<>();
        final VfsPath path = VfsPath.of("mem:///folders.tiny");
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features()).build()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of())
                    .folders(List.of(VfsPath.of("mem:///ws"))).build());
            final Analysis analysis = host.snapshot();
            final List<VfsPath> folders = analysis.inFile(analysis.fileId(path), Cancellation.NONE, context -> {
                kept.set(context);
                return context.folders();
            });

            assertThat(folders).containsExactly(VfsPath.of("mem:///ws/"));
            assertThatIllegalStateException().isThrownBy(() -> kept.get().folders());
        }
    }

    @Test
    @DisplayName("a provider reads text and tree of another file, open or closed, and gets nothing where none is")
    void readsOtherFiles() {
        final VfsPath main = VfsPath.of("mem:///main.tiny");
        final VfsPath open = VfsPath.of("mem:///open.tiny");
        final VfsPath closed = VfsPath.of("mem:///closed.tiny");
        final VfsPath gone = VfsPath.of("mem:///gone.tiny");
        final VfsPath huge = VfsPath.of("mem:///huge.tiny");
        final AtomicReference<FeatureContext> kept = new AtomicReference<>();
        try (AnalysisHost host = AnalysisHost.builder(HostTestLanguage.features())
                .limits(IdeLimits.defaults().withMaxDocumentLength(8))
                .fileLoader((path, cancellation) -> path.equals(gone) ? null
                        : new LoadedFile(SourceText.of(path.value(), path.equals(huge) ? "a".repeat(9) : "b"),
                                List.of()))
                .build()) {
            host.apply(WorkspaceChange.builder().setOverlay(main, "m", List.of()).setOverlay(open, "a", List.of())
                    .diskChanged(closed).diskChanged(gone).diskChanged(huge).build());
            final Analysis analysis = host.snapshot();
            final FileId mainFile = analysis.fileId(main);
            final List<String> texts = analysis.inFile(mainFile, Cancellation.NONE, context -> {
                kept.set(context);
                assertThat(context.syntax(context.file())).isSameAs(context.syntax());
                assertThatNullPointerException().isThrownBy(() -> context.syntax(null)).withMessage("file");
                assertThatIllegalArgumentException().isThrownBy(() -> context.syntax(new FileId(99)));
                return Stream.of(open, closed, gone, huge).map(path -> {
                    final ParsedFile parsed = context.syntax(analysis.fileId(path));
                    return parsed == null ? "none" : parsed.text().asString();
                }).toList();
            });

            assertThat(texts).containsExactly("a", "b", "none", "none");
            assertThatIllegalStateException().isThrownBy(() -> kept.get().syntax(mainFile));
        }
    }

    @Test
    @DisplayName("diagnostics that read another file are computed again when it changes, and only then")
    void tracksOtherFiles() {
        final VfsPath main = VfsPath.of("mem:///main.tiny");
        final VfsPath other = VfsPath.of("mem:///other.tiny");
        final VfsPath third = VfsPath.of("mem:///third.tiny");
        final List<String> seen = new CopyOnWriteArrayList<>();
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    final ParsedFile parsed = context.syntax(context.analysis().fileId(other));
                    seen.add(parsed == null ? "none" : parsed.text().asString());
                })
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            host.apply(WorkspaceChange.builder().setOverlay(main, "m", List.of()).setOverlay(other, "a", List.of())
                    .setOverlay(third, "t", List.of()).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(main));
            host.snapshot().diagnostics(file, Cancellation.NONE);
            host.apply(WorkspaceChange.builder().setOverlay(third, "u", List.of()).build());
            host.snapshot().diagnostics(file, Cancellation.NONE);
            host.apply(WorkspaceChange.builder().setOverlay(other, "b", List.of()).build());
            host.snapshot().diagnostics(file, Cancellation.NONE);
            host.apply(WorkspaceChange.builder().removeOverlay(other).build());
            host.snapshot().diagnostics(file, Cancellation.NONE);

            assertThat(seen).containsExactly("a", "b", "none");
        }
    }

    @Test
    @DisplayName("analysis handle accessors do not declare provider dependencies")
    void doesNotTrackSettingsAccessedThroughAnalysis() {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<String> observedMode = new AtomicReference<>();
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    calls.incrementAndGet();
                    final String mode = context.analysis().settings().find("mode");
                    observedMode.set(mode == null ? "absent" : mode);
                })
                .build();
        final VfsPath path = VfsPath.of("mem:///analysis-settings.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(path));
            host.snapshot().diagnostics(file, Cancellation.NONE);
            assertThat(calls).hasValue(1);
            assertThat(observedMode).hasValue("absent");

            final IdeSettings strictSettings = IdeSettings.of(Map.of("mode", "strict"));
            host.apply(WorkspaceChange.builder().settings(strictSettings).build());
            assertThat(host.snapshot().settings()).isEqualTo(strictSettings);
            host.snapshot().diagnostics(file, Cancellation.NONE);

            assertThat(calls).hasValue(1);
            assertThat(observedMode).hasValue("absent");
        }
    }

    @Test
    @DisplayName("request contexts read queries, settings and overlays through one snapshot")
    void readsRequestSnapshot() {
        final AtomicReference<FeatureContext> captured = new AtomicReference<>();
        final AtomicReference<ResourceResolver> capturedResolver = new AtomicReference<>();
        final AtomicReference<List<Object>> observed = new AtomicReference<>();
        final AtomicInteger calls = new AtomicInteger();
        final VfsPath mainPath = VfsPath.of("mem:///request/main.tiny");
        final VfsPath otherPath = VfsPath.of("mem:///request/other.tiny");
        final IdeSettings settings = IdeSettings.of(Map.of("mode", "snapshot"));
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .semanticHighlighting((context, range, sink) -> {
                    calls.incrementAndGet();
                    captured.set(context);
                    final ResourceResolver resolver = context.resolver();
                    capturedResolver.set(resolver);
                    observed.set(List.of(
                            context.query(ECHO, "snapshot"),
                            context.settings(),
                            resolver.load(otherPath.resource(), context.cancellation())));
                })
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            host.apply(WorkspaceChange.builder()
                    .setOverlay(mainPath, "a", List.of())
                    .setOverlay(otherPath, "other", List.of())
                    .settings(settings)
                    .build());
            final FileId file = Objects.requireNonNull(host.snapshot().fileId(mainPath));
            final Analysis analysis = host.snapshot();

            assertThat(analysis.highlights(file, null, Cancellation.NONE)).isEmpty();
            assertThat(analysis.highlights(file, null, Cancellation.NONE)).isEmpty();
            assertThat(calls).hasValue(2);
            assertThat(Objects.requireNonNull(observed.get())).containsExactly(
                    "snapshot",
                    settings,
                    new LoadResult.Loaded(
                            SourceText.of(otherPath.value(), "other"), StandardCharsets.UTF_8, false));
            assertInactive(
                    Objects.requireNonNull(captured.get()),
                    Objects.requireNonNull(capturedResolver.get()), mainPath);
        }
    }

    @Test
    @DisplayName("diagnostics and request providers read the limits configured for the host")
    void exposesHostLimits() {
        final IdeLimits limits = IdeLimits.defaults().withMaxDocumentLength(1_234);
        final AtomicReference<IdeLimits> inDiagnostics = new AtomicReference<>();
        final AtomicReference<IdeLimits> inRequest = new AtomicReference<>();
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> inDiagnostics.set(context.limits()))
                .hover((context, offset) -> {
                    inRequest.set(context.limits());
                    return null;
                })
                .build();
        final VfsPath path = VfsPath.of("mem:///limits.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features).limits(limits).build()) {
            host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
            final Analysis analysis = host.snapshot();
            final FileId file = Objects.requireNonNull(analysis.fileId(path));

            assertThat(analysis.diagnostics(file, Cancellation.NONE)).isEmpty();
            assertThat(analysis.hover(new FilePosition(file, 0), Cancellation.NONE)).isNull();

            assertThat(analysis.limits()).isSameAs(limits);
            assertThat(inDiagnostics.get()).isSameAs(limits);
            assertThat(inRequest.get()).isSameAs(limits);
        }
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            assertThat(host.snapshot().limits()).isEqualTo(IdeLimits.defaults());
        }
    }

    /**
     * Requires every context and resolver method to reject use after provider return.
     *
     * @param context the inactive feature context
     * @param resolver the inactive context resolver
     * @param path the captured path
     */
    private static void assertInactive(@NotNull final FeatureContext context,
                                       @NotNull final ResourceResolver resolver,
                                       @NotNull final VfsPath path) {
        assertThatIllegalStateException().isThrownBy(context::analysis)
                .withMessage("the feature context is no longer active");
        assertThatIllegalStateException().isThrownBy(context::limits);
        assertThatIllegalStateException().isThrownBy(context::file);
        assertThatIllegalStateException().isThrownBy(context::path);
        assertThatIllegalStateException().isThrownBy(context::text);
        assertThatIllegalStateException().isThrownBy(context::syntax);
        assertThatIllegalStateException().isThrownBy(context::unit);
        assertThatIllegalStateException().isThrownBy(() -> context.locate(Span.of(SourceId.of(0), 0, 0)));
        assertThatIllegalStateException().isThrownBy(context::cancellation);
        assertThatIllegalStateException().isThrownBy(context::resolver);
        assertThatIllegalStateException().isThrownBy(context::settings);
        assertThatIllegalStateException().isThrownBy(() -> context.query(ECHO, "key"));
        assertThatIllegalStateException().isThrownBy(() -> resolver.resolve(path.value(), null));
        assertThatIllegalStateException().isThrownBy(() -> resolver.load(path.resource(), Cancellation.NONE));
        assertThatIllegalStateException().isThrownBy(() -> resolver.list(path.resource(), Cancellation.NONE));
        assertThatIllegalStateException().isThrownBy(() -> resolver.environment("HOME"));
    }
}
