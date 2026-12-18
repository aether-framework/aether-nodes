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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.InterfaceCodec;
import de.splatgames.aether.nodes.driver.build.InterfaceReader;
import de.splatgames.aether.nodes.driver.build.InterfaceWriter;
import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.build.UnitCompiler;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.driver.cache.ActionKey;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cache.CacheEntry;
import de.splatgames.aether.nodes.driver.cache.CachePolicy;
import de.splatgames.aether.nodes.driver.cache.CacheStats;
import de.splatgames.aether.nodes.driver.cache.CacheWrite;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.driver.report.JsonLinesDiagnosticWriter;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cold and warm builds, rebuild explanations, recorded inputs, corruption, and cache verification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class BuildSessionCacheTest {

    /**
     * Registered driver codes used by replayable diagnostic fixtures.
     */
    @NotNull
    private static final CodeRegistry CODES = CodeRegistry.builder()
            .addAll(List.of(DriverCodes.values()))
            .build();

    @Test
    @DisplayName("replays a cold result with identical output and no compiler call")
    void replaysWarmBuild(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final AtomicInteger calls = new AtomicInteger();
        final UnitCompiler<Void> compiler = context -> {
            calls.incrementAndGet();
            context.outputs().writeString(OutputPath.of("main.txt"), context.source().text().asString());
            return UnitResult.none();
        };
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "hello"));

        final TestBuildSupport.Run cold = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler).cache(cache).build(), scan);
        final TestBuildSupport.Run warm = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler).cache(cache).build(), scan);

        assertAll(
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(cold.execution().report().units()).singleElement().satisfies(report -> {
                    assertThat(report.status()).isEqualTo(UnitStatus.COMPILED);
                    assertThat(report.reasons()).containsExactly(new RebuildReason.NoEntry());
                }),
                () -> assertThat(warm.execution().report().units()).singleElement().satisfies(report -> {
                    assertThat(report.status()).isEqualTo(UnitStatus.CACHED);
                    assertThat(report.reasons()).isEmpty();
                }),
                () -> assertThat(warm.target().contents()).usingRecursiveComparison()
                        .isEqualTo(cold.target().contents()),
                () -> assertThat(warm.diagnostics()).isEqualTo(cold.diagnostics()),
                () -> assertThat(cold.execution().report().cache())
                        .isEqualTo(new CacheStats(0L, 2L, 2L, 0L)),
                () -> assertThat(warm.execution().report().cache())
                        .isEqualTo(new CacheStats(1L, 2L, 2L, 0L)),
                () -> assertThat(cache.stats()).isEqualTo(new CacheStats(1L, 2L, 2L, 0L)));
    }

    @Test
    @DisplayName("replays a result after reopening an on-disk cache")
    void replaysFromDiskCache(@NotNull @TempDir final Path directory) throws IOException {
        final Path sourceDirectory = Files.createDirectories(directory.resolve("sources"));
        final Path cacheDirectory = directory.resolve("cache");
        final AtomicInteger calls = new AtomicInteger();
        final UnitCompiler<Void> compiler = context -> {
            calls.incrementAndGet();
            context.outputs().writeString(OutputPath.of("main.txt"), "disk");
            return UnitResult.none();
        };
        final ScanResult scan = TestBuildSupport.scan(
                sourceDirectory, Map.of("main.calc", "main"));
        try (BuildCache cache = BuildCache.onDisk(cacheDirectory, CachePolicy.defaults())) {
            final TestBuildSupport.Run cold = TestBuildSupport.run(
                    TestBuildSupport.<Void>settings(sourceDirectory, compiler).cache(cache).build(), scan);
            assertThat(cold.execution().report().units()).singleElement()
                    .extracting(report -> report.status()).isEqualTo(UnitStatus.COMPILED);
        }

        final TestBuildSupport.Run warm;
        try (BuildCache cache = BuildCache.onDisk(cacheDirectory, CachePolicy.defaults())) {
            warm = TestBuildSupport.run(
                    TestBuildSupport.<Void>settings(sourceDirectory, compiler).cache(cache).build(), scan);
        }

        assertAll(
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(warm.execution().report().units()).singleElement()
                        .extracting(report -> report.status()).isEqualTo(UnitStatus.CACHED),
                () -> assertThat(warm.target().contents().get(OutputPath.of("main.txt")))
                        .asString(StandardCharsets.UTF_8).isEqualTo("disk"));
    }

    @Test
    @DisplayName("replays an included-source warning with identical diagnostic bytes")
    void replaysIncludedSourceDiagnostic(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final AtomicInteger calls = new AtomicInteger();
        Files.writeString(directory.resolve("included.calc"), "included");
        final UnitCompiler<Void> compiler = context -> {
            calls.incrementAndGet();
            final ResourceLookup lookup = context.resources().resolve(
                    "included.calc", context.source().resource());
            final ResourceId resource = ((ResourceLookup.Found) lookup).resource();
            final LoadResult.Loaded loaded = (LoadResult.Loaded) context.resources().load(
                    resource, context.cancellation());
            final SourceUnit included = context.sources().addIncluded(
                    context.source().span(0, 1), loaded.text(), resource);
            context.diagnostics().emit(codedWarning(included));
            context.outputs().writeString(OutputPath.of("main.txt"), "output");
            return UnitResult.none();
        };
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        final TestBuildSupport.Run cold = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler)
                        .cache(cache).codes(CODES).build(), scan);
        final TestBuildSupport.Run warm = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler)
                        .cache(cache).codes(CODES).build(), scan);

        assertAll(
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(cold.diagnostics()).containsExactlyElementsOf(warm.diagnostics()),
                () -> assertThat(jsonLines(cold.diagnostics(), cold.sources()))
                        .isEqualTo(jsonLines(warm.diagnostics(), warm.sources())),
                () -> assertThat(cold.sources().units()).hasSize(2),
                () -> assertThat(warm.sources().units()).hasSize(2),
                () -> assertThat(warm.execution().report().units()).singleElement()
                        .extracting(report -> report.status()).isEqualTo(UnitStatus.CACHED));
    }

    @Test
    @DisplayName("does not cache diagnostics anchored in an untracked included resource")
    void refusesUntrackedIncludedResourceDiagnostic(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final AtomicInteger calls = new AtomicInteger();
        final Path includedPath = directory.resolve("included.calc");
        Files.writeString(includedPath, "included");
        final UnitCompiler<Void> compiler = context -> {
            calls.incrementAndGet();
            final SourceUnit included = context.sources().addIncluded(
                    context.source().span(0, 1),
                    SourceText.of("untracked", Files.readString(includedPath)),
                    ResourceId.file(includedPath));
            context.diagnostics().emit(codedWarning(included));
            return UnitResult.none();
        };
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, compiler)
                .cache(cache).codes(CODES).build();
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        TestBuildSupport.run(settings, scan);
        final TestBuildSupport.Run second = TestBuildSupport.run(settings, scan);

        assertAll(
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(second.execution().report().units()).singleElement().satisfies(report -> {
                    assertThat(report.status()).isEqualTo(UnitStatus.COMPILED);
                    assertThat(report.reasons()).containsExactly(new RebuildReason.NoEntry());
                }),
                () -> assertThat(codeIds(second.diagnostics())).containsExactly(
                        DriverCodes.CORRUPT_CACHE_ENTRY.id()));
    }

    @Test
    @DisplayName("does not cache diagnostics anchored in synthetic sources")
    void refusesSyntheticDiagnosticCache(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final AtomicInteger calls = new AtomicInteger();
        final UnitCompiler<Void> compiler = context -> {
            calls.incrementAndGet();
            final SourceUnit synthetic = context.sources().addSynthetic(
                    SourceText.of("generated", "x"), "fixture", context.source().span(0, 1));
            context.diagnostics().emit(codedWarning(synthetic));
            return UnitResult.none();
        };
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, compiler)
                .cache(cache).codes(CODES).build();

        final TestBuildSupport.Run first = TestBuildSupport.run(settings, scan);
        final TestBuildSupport.Run second = TestBuildSupport.run(settings, scan);

        assertAll(
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(first.execution().report().units()).singleElement()
                        .satisfies(report -> assertThat(report.reasons())
                                .containsExactly(new RebuildReason.NoEntry())),
                () -> assertThat(second.execution().report().units()).singleElement().satisfies(report -> {
                    assertThat(report.status()).isEqualTo(UnitStatus.COMPILED);
                    assertThat(report.reasons()).containsExactly(new RebuildReason.NoEntry());
                }),
                () -> assertThat(second.diagnostics()).hasSize(1));
    }

    @Test
    @DisplayName("cuts off dependants when a body changes without changing its interface")
    void cutsOffUnchangedInterface(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final UnitId a = new UnitId("src", "a.calc");
        final UnitCompiler<String> compiler = context -> {
            final String text = context.source().text().asString();
            context.outputs().writeString(OutputPath.of(context.unitId().path() + ".out"), text);
            return UnitResult.of(text.substring(0, text.indexOf(':')));
        };
        final LinkedHashMap<String, String> firstFiles = new LinkedHashMap<>();
        firstFiles.put("a.calc", "same:body-one");
        firstFiles.put("b.calc", "b:body");
        runDependencyBuild(directory, cache, compiler, firstFiles);

        final LinkedHashMap<String, String> bodyFiles = new LinkedHashMap<>();
        bodyFiles.put("a.calc", "same:body-two");
        bodyFiles.put("b.calc", "b:body");
        final TestBuildSupport.Run body = runDependencyBuild(directory, cache, compiler, bodyFiles);

        final LinkedHashMap<String, String> signatureFiles = new LinkedHashMap<>();
        signatureFiles.put("a.calc", "changed:body-three");
        signatureFiles.put("b.calc", "b:body");
        final TestBuildSupport.Run signature = runDependencyBuild(directory, cache, compiler, signatureFiles);

        assertAll(
                () -> assertThat(body.execution().report().units()).extracting(report -> report.status())
                        .containsExactly(UnitStatus.COMPILED, UnitStatus.CACHED),
                () -> assertThat(body.execution().report().units().get(0).reasons())
                        .containsExactly(new RebuildReason.SourceChanged()),
                () -> assertThat(signature.execution().report().units()).extracting(report -> report.status())
                        .containsExactly(UnitStatus.COMPILED, UnitStatus.COMPILED),
                () -> assertThat(signature.execution().report().units().get(1).reasons())
                        .containsExactly(new RebuildReason.DependencyInterfaceChanged(a)));
    }

    @Test
    @DisplayName("recompiles a diagnostic that points into a dependency source whose body changed")
    void doesNotReplayCrossUnitDiagnosticWithStaleSpan(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final UnitId a = new UnitId("src", "a.calc");
        final UnitCompiler<String> compiler = context -> {
            if (context.unitId().equals(a)) {
                return UnitResult.of("stable-interface");
            }
            final SourceUnit declaration = java.util.Objects.requireNonNull(context.sources().findRoot(
                    ResourceId.file(directory.resolve("a.calc").toAbsolutePath().normalize())), "a source");
            context.diagnostics().emit(Diagnostic.builder(
                            DriverCodes.CORRUPT_CACHE_ENTRY,
                            DriverCodes.CORRUPT_CACHE_ENTRY.template().bind(
                                    Arg.path("unit", context.unitId().toWire()), Arg.text("detail", "uses a")))
                    .label(Label.primary(context.source().span(0, 1), "uses declaration"))
                    .label(Label.secondary(declaration.span(
                            declaration.text().asString().indexOf("fn"),
                            declaration.text().asString().indexOf("fn") + 7), "declared here"))
                    .build());
            return UnitResult.of("b-interface");
        };
        final BuildSettings<String> settings = TestBuildSupport.<String>settings(directory, compiler)
                .cache(cache)
                .codec(new StringCodec())
                .codes(CODES)
                .scanner((unit, _, _) -> new TreeSet<>(unit.text().asString().equals("b")
                        ? List.of(a) : List.of()))
                .build();
        final LinkedHashMap<String, String> first = new LinkedHashMap<>();
        first.put("a.calc", "fn main body");
        first.put("b.calc", "b");
        TestBuildSupport.run(settings, TestBuildSupport.scan(directory, first));
        final LinkedHashMap<String, String> changed = new LinkedHashMap<>();
        changed.put("a.calc", "  fn main body");
        changed.put("b.calc", "b");
        final TestBuildSupport.Run second = TestBuildSupport.run(settings, TestBuildSupport.scan(directory, changed));

        assertAll(
                () -> assertThat(second.execution().report().units()).extracting(report -> report.status())
                        .containsExactly(UnitStatus.COMPILED, UnitStatus.COMPILED),
                () -> assertThat(second.diagnostics()).singleElement().satisfies(diagnostic -> assertThat(
                        diagnostic.labels().get(1).span().start()).isEqualTo(2)));
    }

    @Test
    @DisplayName("explains compiler identity and previous-failure misses")
    void explainsCompilerAndPreviousFailure(@NotNull @TempDir final Path directory) throws IOException {
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        final BuildCache identityCache = BuildCache.inMemory(0L);
        final UnitCompiler<Void> success = _ -> UnitResult.none();
        TestBuildSupport.run(settings(directory, success, identityCache, Digest.of(new byte[]{1})), scan);
        final TestBuildSupport.Run changed = TestBuildSupport.run(
                settings(directory, success, identityCache, Digest.of(new byte[]{2})), scan);

        final BuildCache failureCache = BuildCache.inMemory(0L);
        final AtomicBoolean fail = new AtomicBoolean(true);
        final UnitCompiler<Void> recovers = context -> {
            if (fail.getAndSet(false)) {
                context.diagnostics().emit(Diagnostic.error(context.source().span(), "first failed"));
            }
            return UnitResult.none();
        };
        TestBuildSupport.run(settings(directory, recovers, failureCache, Digest.of(new byte[]{1})), scan);
        final TestBuildSupport.Run recovered = TestBuildSupport.run(
                settings(directory, recovers, failureCache, Digest.of(new byte[]{1})), scan);

        assertAll(
                () -> assertThat(changed.execution().report().units()).singleElement()
                        .satisfies(report -> assertThat(report.reasons())
                                .containsExactly(new RebuildReason.CompilerChanged())),
                () -> assertThat(recovered.execution().report().units()).singleElement()
                        .satisfies(report -> assertThat(report.reasons())
                                .containsExactly(new RebuildReason.PreviousFailure())),
                () -> assertThat(recovered.execution().exitCode()).isEqualTo(ExitCode.SUCCESS));
    }

    @Test
    @DisplayName("rebuilds when an absent environment value becomes present-empty")
    void tracksAbsentAndEmptyEnvironment(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final UnitCompiler<Void> compiler = context -> {
            final String value = context.environment("X");
            context.outputs().writeString(OutputPath.of("env.txt"), value == null ? "absent" : value);
            return UnitResult.none();
        };
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler).cache(cache).build(), scan);
        final TestBuildSupport.Run changed = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler)
                        .cache(cache).environment(Map.of("X", "")).build(), scan);

        assertAll(
                () -> assertThat(changed.execution().report().units()).singleElement().satisfies(report -> {
                    assertThat(report.status()).isEqualTo(UnitStatus.COMPILED);
                    assertThat(report.reasons()).containsExactly(new RebuildReason.EnvironmentChanged("X"));
                }),
                () -> assertThat(changed.target().contents().get(OutputPath.of("env.txt")))
                        .asString(StandardCharsets.UTF_8).isEmpty());
    }

    @Test
    @DisplayName("rebuilds after a tracked resource load changes without warning about corruption")
    void tracksLoadedResource(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final Path include = directory.resolve("inc.h");
        Files.writeString(include, "one");
        final UnitCompiler<Void> compiler = context -> {
            final ResourceLookup lookup = context.resources().resolve(
                    "inc.h", context.source().resource());
            final ResourceId resource = ((ResourceLookup.Found) lookup).resource();
            final LoadResult.Loaded loaded = (LoadResult.Loaded) context.resources().load(
                    resource, context.cancellation());
            context.outputs().writeString(OutputPath.of("include.txt"), loaded.text().asString());
            return UnitResult.none();
        };
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler).cache(cache).build(), scan);
        Files.writeString(include, "two");
        final TestBuildSupport.Run changed = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler).cache(cache).build(), scan);

        assertAll(
                () -> assertThat(changed.execution().report().units()).singleElement().satisfies(report -> {
                    assertThat(report.status()).isEqualTo(UnitStatus.COMPILED);
                    assertThat(report.reasons()).singleElement().isInstanceOf(RebuildReason.InputFileChanged.class);
                }),
                () -> assertThat(changed.target().contents().get(OutputPath.of("include.txt")))
                        .asString(StandardCharsets.UTF_8).isEqualTo("two"),
                () -> assertThat(codeIds(changed.diagnostics()))
                        .doesNotContain(DriverCodes.CORRUPT_CACHE_ENTRY.id()));
    }

    @Test
    @DisplayName("rebuilds when a previously missing resolved resource appears")
    void tracksNegativeResolution(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final AtomicInteger calls = new AtomicInteger();
        final UnitCompiler<Void> compiler = context -> {
            calls.incrementAndGet();
            final ResourceLookup lookup = context.resources().resolve(
                    "optional.h", context.source().resource());
            context.outputs().writeString(
                    OutputPath.of("resolve.txt"),
                    lookup instanceof ResourceLookup.Found ? "found" : "missing");
            return UnitResult.none();
        };
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        final TestBuildSupport.Run missing = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler).cache(cache).build(), scan);
        Files.writeString(directory.resolve("optional.h"), "optional");
        final TestBuildSupport.Run found = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler).cache(cache).build(), scan);

        assertAll(
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(missing.target().contents().get(OutputPath.of("resolve.txt")))
                        .asString(StandardCharsets.UTF_8).isEqualTo("missing"),
                () -> assertThat(found.target().contents().get(OutputPath.of("resolve.txt")))
                        .asString(StandardCharsets.UTF_8).isEqualTo("found"),
                () -> assertThat(found.execution().report().units()).singleElement().satisfies(report -> {
                    assertThat(report.status()).isEqualTo(UnitStatus.COMPILED);
                    assertThat(report.reasons()).singleElement()
                            .isInstanceOf(RebuildReason.InputFileChanged.class);
                }));
    }

    @Test
    @DisplayName("treats a malformed cached interface as corruption and recompiles")
    void repairsMalformedInterface(@NotNull @TempDir final Path directory) throws IOException {
        final MalformedInterfaceCache cache = new MalformedInterfaceCache();
        final AtomicInteger calls = new AtomicInteger();
        final UnitCompiler<String> compiler = _ -> {
            calls.incrementAndGet();
            return UnitResult.of("value");
        };
        final TestBuildSupport.Run run = TestBuildSupport.run(
                TestBuildSupport.<String>settings(directory, compiler)
                        .cache(cache).codec(new StringCodec()).build(),
                TestBuildSupport.scan(directory, Map.of("main.calc", "main")));

        assertAll(
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(run.execution().report().units()).singleElement().satisfies(report -> {
                    assertThat(report.status()).isEqualTo(UnitStatus.COMPILED);
                    assertThat(report.reasons()).singleElement()
                            .isInstanceOf(RebuildReason.CacheCorrupt.class)
                            .satisfies(reason -> assertThat(((RebuildReason.CacheCorrupt) reason).detail())
                                    .startsWith("interface: "));
                }),
                () -> assertThat(codeIds(run.diagnostics())).containsExactly(
                        DriverCodes.CORRUPT_CACHE_ENTRY.id()),
                () -> assertThat(cache.puts()).isEqualTo(2));
    }

    @Test
    @DisplayName("warns once for a missing cache blob, repairs it, and replays next time")
    void repairsMissingBlob(@NotNull @TempDir final Path directory) throws IOException {
        final MissingBlobCache cache = new MissingBlobCache();
        final AtomicInteger calls = new AtomicInteger();
        final UnitCompiler<Void> compiler = context -> {
            calls.incrementAndGet();
            context.outputs().writeString(OutputPath.of("out.txt"), "output");
            return UnitResult.none();
        };
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler).cache(cache).build(), scan);
        cache.failNextBlob();
        final TestBuildSupport.Run repaired = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler).cache(cache).build(), scan);
        final TestBuildSupport.Run warm = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler).cache(cache).build(), scan);

        assertAll(
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(repaired.execution().report().units()).singleElement().satisfies(report -> {
                    assertThat(report.status()).isEqualTo(UnitStatus.COMPILED);
                    assertThat(report.reasons()).singleElement().isInstanceOf(RebuildReason.CacheCorrupt.class);
                }),
                () -> assertThat(codeIds(repaired.diagnostics())).containsExactly(
                        DriverCodes.CORRUPT_CACHE_ENTRY.id()),
                () -> assertThat(warm.execution().report().units()).singleElement()
                        .extracting(report -> report.status()).isEqualTo(UnitStatus.CACHED),
                () -> assertThat(warm.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("verifies a hit, commits fresh bytes, and reports the first mismatch")
    void verifiesCacheHit(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final AtomicInteger counter = new AtomicInteger();
        final UnitCompiler<Void> compiler = context -> {
            context.outputs().writeString(OutputPath.of("out.txt"), Integer.toString(counter.incrementAndGet()));
            return UnitResult.none();
        };
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler).cache(cache).build(), scan);
        final long puts = cache.stats().puts();
        final TestBuildSupport.Run verified = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler)
                        .cache(cache).verifyCache(true).build(), scan);

        assertAll(
                () -> assertThat(verified.execution().report().units()).singleElement().satisfies(report -> {
                    assertThat(report.status()).isEqualTo(UnitStatus.COMPILED);
                    assertThat(report.reasons()).containsExactly(new RebuildReason.Forced());
                }),
                () -> assertThat(verified.execution().exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(codeIds(verified.diagnostics())).containsExactly(
                        DriverCodes.CACHE_VERIFICATION_FAILED.id()),
                () -> assertThat(verified.target().contents().get(OutputPath.of("out.txt")))
                        .asString(StandardCharsets.UTF_8).isEqualTo("2"),
                () -> assertThat(cache.stats().puts()).isEqualTo(puts));
    }

    @Test
    @DisplayName("accepts a matching verified hit without rewriting the cache")
    void acceptsMatchingVerifiedHit(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final UnitCompiler<Void> compiler = context -> {
            context.outputs().writeString(OutputPath.of("out.txt"), "stable");
            return UnitResult.none();
        };
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler).cache(cache).build(), scan);
        final long puts = cache.stats().puts();

        final TestBuildSupport.Run verified = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(directory, compiler)
                        .cache(cache).verifyCache(true).build(), scan);

        assertAll(
                () -> assertThat(verified.execution().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(verified.execution().report().units()).singleElement().satisfies(report -> {
                    assertThat(report.status()).isEqualTo(UnitStatus.COMPILED);
                    assertThat(report.reasons()).containsExactly(new RebuildReason.Forced());
                }),
                () -> assertThat(verified.diagnostics()).isEmpty(),
                () -> assertThat(verified.target().contents().get(OutputPath.of("out.txt")))
                        .asString(StandardCharsets.UTF_8).isEqualTo("stable"),
                () -> assertThat(cache.stats().puts()).isEqualTo(puts));
    }

    @Test
    @DisplayName("decodes lossy interfaces identically before and after cache replay")
    void preservesLossyCodecSemantics(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final UnitId dependency = new UnitId("src", "a.calc");
        final List<String> seen = new ArrayList<>();
        final UnitCompiler<String> compiler = context -> {
            if (context.unitId().equals(dependency)) {
                return UnitResult.of("abcdef");
            }
            seen.add(context.dependency(dependency));
            return UnitResult.of("dependent");
        };
        final BuildSettings<String> settings = TestBuildSupport.<String>settings(directory, compiler)
                .cache(cache)
                .codec(new LossyCodec())
                .scanner((unit, _, _) -> new TreeSet<>(unit.text().asString().startsWith("b")
                        ? List.of(dependency) : List.of()))
                .build();
        final LinkedHashMap<String, String> coldFiles = new LinkedHashMap<>();
        coldFiles.put("a.calc", "a");
        coldFiles.put("b.calc", "b-one");
        final TestBuildSupport.Run cold = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, coldFiles));
        final LinkedHashMap<String, String> warmFiles = new LinkedHashMap<>();
        warmFiles.put("a.calc", "a");
        warmFiles.put("b.calc", "b-two");
        final TestBuildSupport.Run warm = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, warmFiles));

        assertAll(
                () -> assertThat(seen).containsExactly("abc", "abc"),
                () -> assertThat(cold.execution().report().units()).extracting(report -> report.status())
                        .containsExactly(UnitStatus.COMPILED, UnitStatus.COMPILED),
                () -> assertThat(warm.execution().report().units()).extracting(report -> report.status())
                        .containsExactly(UnitStatus.CACHED, UnitStatus.COMPILED),
                () -> assertThat(warm.execution().report().units().get(1).reasons())
                        .containsExactly(new RebuildReason.SourceChanged()));
    }

    @Test
    @DisplayName("disables all later cache access after one put failure and warns once")
    void disablesAfterPutFailure(@NotNull @TempDir final Path directory) throws IOException {
        final FailingPutCache cache = new FailingPutCache();
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put("a.calc", "a");
        files.put("b.calc", "b");
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(
                        directory, _ -> UnitResult.none())
                .cache(cache)
                .cacheDisplayPath("test-cache")
                .jobs(1)
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, files));

        assertAll(
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(cache.puts()).isEqualTo(1),
                () -> assertThat(cache.gets()).isEqualTo(2),
                () -> assertThat(run.execution().report().units().get(1).reasons())
                        .containsExactly(new RebuildReason.CacheDisabled()),
                () -> assertThat(codeIds(run.diagnostics())).containsExactly(
                        DriverCodes.UNUSABLE_BUILD_CACHE.id()));
    }

    @Test
    @DisplayName("classifies a promoted cache warning as a compilation failure")
    void classifiesPromotedCacheWarningAsFailure(@NotNull @TempDir final Path directory) throws IOException {
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(
                        directory, _ -> UnitResult.none())
                .cache(new FailingPutCache())
                .cacheDisplayPath("test-cache")
                .build();
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.builder()
                .warningsAsErrors(true)
                .build());
        final SourceMap sources = SourceMap.create();
        final ExecutionResult execution;
        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(
                    TestBuildSupport.scan(directory, Map.of("main.calc", "main")),
                    sources, diagnostics, Cancellation.NONE);
            execution = session.execute(planned, OutputTarget.memory(), diagnostics, Cancellation.NONE);
        }

        assertAll(
                () -> assertThat(execution.exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(execution.mayFinishOutputs()).isTrue(),
                () -> assertThat(diagnostics.snapshot().hasErrors()).isTrue());
    }

    @Test
    @DisplayName("renders path-independent option, material, and compile-key explanations")
    void explainsCacheKeysWithoutHostPaths(@NotNull @TempDir final Path directory) throws IOException {
        final Path firstDirectory = Files.createDirectories(directory.resolve("first"));
        final Path secondDirectory = Files.createDirectories(directory.resolve("second"));
        final UnitCompiler<Void> compiler = _ -> UnitResult.none();
        final TestBuildSupport.Run first = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(firstDirectory, compiler)
                        .explainCache(true).build(),
                TestBuildSupport.scan(firstDirectory, Map.of("main.calc", "main")));
        final TestBuildSupport.Run second = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(secondDirectory, compiler)
                        .explainCache(true).build(),
                TestBuildSupport.scan(secondDirectory, Map.of("main.calc", "main")));
        final TestBuildSupport.Run disabled = TestBuildSupport.run(
                TestBuildSupport.<Void>settings(secondDirectory, compiler).build(),
                TestBuildSupport.scan(secondDirectory, Map.of("main.calc", "main")));
        final String explanation = first.execution().explainCache();

        assertAll(
                () -> assertThat(explanation).startsWith("cache options ")
                        .contains("  domain = \"aether-nodes/options/v1\"\n")
                        .contains("cache key-material ")
                        .contains("  domain = \"aether-nodes/key-material/v1\"\n")
                        .contains("cache key compile:src:main.calc ")
                        .contains("  domain = \"aether-nodes/compile/v1\"\n"),
                () -> assertThat(explanation).doesNotContain(directory.toAbsolutePath().toString()),
                () -> assertThat(second.execution().explainCache()).isEqualTo(explanation),
                () -> assertThat(disabled.execution().explainCache()).isEmpty());
    }

    /**
     * Creates a registered warning anchored in one included source.
     *
     * @param source included source
     * @return warning diagnostic
     */
    @NotNull
    private static Diagnostic codedWarning(@NotNull final SourceUnit source) {
        return Diagnostic.builder(
                        DriverCodes.CORRUPT_CACHE_ENTRY,
                        DriverCodes.CORRUPT_CACHE_ENTRY.template().bind(
                                Arg.path("unit", "src:main.calc"), Arg.text("detail", "fixture")))
                .label(Label.primary(source.span(0, 1), "included"))
                .build();
    }

    /**
     * Serializes diagnostics without a summary for byte-level comparison.
     *
     * @param diagnostics diagnostics to write
     * @param sources source map for locations
     * @return JSON Lines text
     */
    @NotNull
    private static String jsonLines(@NotNull final DiagnosticList diagnostics,
            @NotNull final SourceMap sources) {
        final StringWriter text = new StringWriter();
        try (JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(text, sources).build()) {
            for (final Diagnostic diagnostic : diagnostics) {
                writer.accept(diagnostic);
            }
        }
        return text.toString();
    }

    /**
     * Runs a two-unit dependency build with a string interface codec.
     *
     * @param directory source directory
     * @param cache shared cache
     * @param compiler compiler
     * @param files source files
     * @return completed build
     * @throws IOException if files cannot be written
     */
    @NotNull
    private static TestBuildSupport.Run runDependencyBuild(@NotNull final Path directory,
            @NotNull final BuildCache cache,
            @NotNull final UnitCompiler<String> compiler,
            @NotNull final Map<String, String> files) throws IOException {
        final UnitId a = new UnitId("src", "a.calc");
        final BuildSettings<String> settings = TestBuildSupport.<String>settings(directory, compiler)
                .cache(cache)
                .codec(new StringCodec())
                .scanner((unit, _, _) -> new TreeSet<>(unit.text().asString().startsWith("b:")
                        ? List.of(a) : List.of()))
                .build();
        return TestBuildSupport.run(settings, TestBuildSupport.scan(directory, files));
    }

    /**
     * Creates settings with an explicit implementation digest.
     *
     * @param directory working directory
     * @param compiler compiler
     * @param cache cache
     * @param implementation implementation digest
     * @return settings
     */
    @NotNull
    private static BuildSettings<Void> settings(@NotNull final Path directory,
            @NotNull final UnitCompiler<Void> compiler,
            @NotNull final BuildCache cache,
            @NotNull final Digest implementation) {
        return BuildSettings.builder(
                        compiler,
                        OptionSet.standard().defaults(),
                        directory,
                        KeySalt.of("test-framework", "test-language", "1", implementation))
                .cache(cache)
                .build();
    }

    /**
     * Extracts diagnostic code ids.
     *
     * @param diagnostics diagnostics
     * @return ids in order
     */
    @NotNull
    private static List<String> codeIds(@NotNull final DiagnosticList diagnostics) {
        return diagnostics.all().stream()
                .map(item -> item.code() == null ? null : item.code().id())
                .toList();
    }

    /**
     * Encodes and decodes one string.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StringCodec implements InterfaceCodec<String> {

        /**
         * Writes one string.
         *
         * @param value interface value
         * @param out writer
         */
        @Override
        public void write(@NotNull final String value, @NotNull final InterfaceWriter out) {
            out.writeString(value);
        }

        /**
         * Reads one string.
         *
         * @param in reader
         * @return decoded value
         */
        @NotNull
        @Override
        public String read(@NotNull final InterfaceReader in) {
            return in.readString();
        }

        /**
         * Returns format version one.
         *
         * @return one
         */
        @Override
        public int formatVersion() {
            return 1;
        }
    }

    /**
     * Writes only the first half of a string to prove that fresh dependants receive the decoded value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LossyCodec implements InterfaceCodec<String> {

        /**
         * Writes the first half of the interface value.
         *
         * @param value interface value
         * @param out writer
         */
        @Override
        public void write(@NotNull final String value, @NotNull final InterfaceWriter out) {
            out.writeString(value.substring(0, value.length() / 2));
        }

        /**
         * Reads the retained half.
         *
         * @param in reader
         * @return decoded interface value
         */
        @NotNull
        @Override
        public String read(@NotNull final InterfaceReader in) {
            return in.readString();
        }

        /**
         * Returns the stable lossy test format.
         *
         * @return version one
         */
        @Override
        public int formatVersion() {
            return 1;
        }
    }

    /**
     * Serves one structurally valid entry whose referenced interface blob has an invalid header.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MalformedInterfaceCache implements BuildCache {

        /**
         * Cached metadata.
         */
        @NotNull
        private final CacheEntry entry;

        /**
         * Referenced blobs.
         */
        @NotNull
        private final Map<Digest, byte[]> blobs;

        /**
         * Put count after recompilation.
         */
        private int puts;

        /**
         * Creates the malformed fixture entry.
         */
        private MalformedInterfaceCache() {
            final byte[] interfaceBlob = new byte[]{0x00};
            final byte[] diagnosticsBlob =
                    "{\"type\":\"cache-units\",\"version\":1,\"units\":[]}\n"
                            .getBytes(StandardCharsets.UTF_8);
            final Digest interfaceDigest = Digest.of(interfaceBlob);
            final Digest diagnosticsDigest = Digest.of(diagnosticsBlob);
            this.entry = CacheEntry.builder()
                    .interfaceDigest(interfaceDigest)
                    .diagnosticsDigest(diagnosticsDigest)
                    .build();
            this.blobs = Map.of(
                    interfaceDigest, interfaceBlob,
                    diagnosticsDigest, diagnosticsBlob);
        }

        /**
         * Returns the malformed fixture hit.
         *
         * @param key ignored action key
         * @return cache hit
         */
        @NotNull
        @Override
        public Lookup get(@NotNull final ActionKey key) {
            return new Hit(this.entry);
        }

        /**
         * Returns one referenced fixture blob.
         *
         * @param digest blob digest
         * @return copied bytes, or {@code null}
         */
        @Override
        public byte @Nullable [] blob(@NotNull final Digest digest) {
            final byte[] value = this.blobs.get(digest);
            return value == null ? null : value.clone();
        }

        /**
         * Counts repaired result and unit-index writes.
         *
         * @param key action key
         * @param write cache write
         */
        @Override
        public void put(@NotNull final ActionKey key, @NotNull final CacheWrite write) {
            this.puts++;
        }

        /**
         * Returns empty synthetic statistics.
         *
         * @return zero statistics
         */
        @NotNull
        @Override
        public CacheStats stats() {
            return new CacheStats(0L, 0L, 0L, 0L);
        }

        /**
         * Closes the resource-free fixture.
         */
        @Override
        public void close() {
            // No resources.
        }

        /**
         * Returns the put count.
         *
         * @return put count
         */
        int puts() {
            return this.puts;
        }
    }

    /**
     * Delegates storage while making exactly one requested blob read appear absent.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MissingBlobCache implements BuildCache {

        /**
         * Delegate cache.
         */
        @NotNull
        private final BuildCache delegate = BuildCache.inMemory(0L);

        /**
         * Whether the next blob read fails.
         */
        private boolean failNext;

        /**
         * Makes the next blob read return {@code null}.
         */
        void failNextBlob() {
            this.failNext = true;
        }

        /**
         * Looks up an action.
         *
         * @param key action key
         * @return lookup result
         */
        @NotNull
        @Override
        public Lookup get(@NotNull final ActionKey key) {
            return this.delegate.get(key);
        }

        /**
         * Reads a blob.
         *
         * @param digest blob digest
         * @return bytes, or {@code null}
         */
        @Override
        public byte @Nullable [] blob(@NotNull final Digest digest) {
            if (this.failNext) {
                this.failNext = false;
                return null;
            }
            return this.delegate.blob(digest);
        }

        /**
         * Stores an action and its blobs.
         *
         * @param key action key
         * @param write cache write
         * @throws IOException if storage fails
         */
        @Override
        public void put(@NotNull final ActionKey key, @NotNull final CacheWrite write) throws IOException {
            this.delegate.put(key, write);
        }

        /**
         * Returns cache statistics.
         *
         * @return statistics
         */
        @NotNull
        @Override
        public CacheStats stats() {
            return this.delegate.stats();
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void close() {
            this.delegate.close();
        }
    }

    /**
     * Always misses and fails its first and only allowed put.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingPutCache implements BuildCache {

        /**
         * Get count.
         */
        private int gets;

        /**
         * Put count.
         */
        private int puts;

        /**
         * Looks up an action.
         *
         * @param key action key
         * @return lookup result
         */
        @NotNull
        @Override
        public Lookup get(@NotNull final ActionKey key) {
            this.gets++;
            return new Miss(new RebuildReason.NoEntry());
        }

        /**
         * Reads a blob.
         *
         * @param digest blob digest
         * @return bytes, or {@code null}
         */
        @Override
        public byte @Nullable [] blob(@NotNull final Digest digest) {
            return null;
        }

        /**
         * Stores an action and its blobs.
         *
         * @param key action key
         * @param write cache write
         * @throws IOException if storage fails
         */
        @Override
        public void put(@NotNull final ActionKey key, @NotNull final CacheWrite write) throws IOException {
            this.puts++;
            throw new IOException("cache failed");
        }

        /**
         * Returns cache statistics.
         *
         * @return statistics
         */
        @NotNull
        @Override
        public CacheStats stats() {
            return new CacheStats(0L, 0L, 0L, 0L);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void close() {
            // No resources.
        }

        /**
         * Returns the get count.
         *
         * @return get count
         */
        int gets() {
            return this.gets;
        }

        /**
         * Returns the put count.
         *
         * @return put count
         */
        int puts() {
            return this.puts;
        }
    }
}
