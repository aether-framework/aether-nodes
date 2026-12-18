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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.CompilerDriverProvider;
import de.splatgames.aether.nodes.driver.DriverInvocation;
import de.splatgames.aether.nodes.driver.DriverResult;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.emit.c.CPrelude;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.debug.NameSection;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.validate.WasmValidator;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies tiny driver outputs, cache invalidation, diagnostics and provider discovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TinyCompilerTest {

    @Test
    @DisplayName("the driver builds a valid WebAssembly module whose exports execute")
    void buildsWasm(@TempDir @NotNull final Path directory) throws Exception {
        write(directory.resolve("src/area.tiny"), corpus("ok/area.tiny"));

        final Run run = run(directory, List.of("-o", "out", "src"));
        final DecodedModule module = WasmReader.read(
                Files.readAllBytes(directory.resolve("out/area.wasm")),
                WasmFeatures.wasm2()).moduleOrThrow();

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, run.result().exitCode()),
                () -> assertEquals("", run.stderr()),
                () -> assertEquals(List.of(), WasmValidator.validate(module, WasmFeatures.wasm2())),
                () -> assertEquals(List.of("area", "main"),
                        module.exports().stream().map(export -> export.name()).toList()),
                () -> assertEquals(new WasmSubsetInterpreter.Returned(42L),
                        WasmSubsetInterpreter.run(module, "main", new long[0], 10_000L)),
                () -> assertEquals(new WasmSubsetInterpreter.Returned(42L),
                        WasmSubsetInterpreter.run(module, "area", new long[]{6L, 7L}, 10_000L)));
    }

    @Test
    @DisplayName("the WebAssembly target writes names and a same-stem source map")
    void writesSourceMap(@TempDir @NotNull final Path directory) throws Exception {
        write(directory.resolve("src/area.tiny"), corpus("ok/area.tiny"));

        final Run run = run(directory, List.of("-o", "out", "src"));
        final String sourceMap = Files.readString(
                directory.resolve("out/area.wasm.map"), StandardCharsets.UTF_8);
        final DecodedModule module = WasmReader.read(
                Files.readAllBytes(directory.resolve("out/area.wasm")),
                WasmFeatures.wasm2()).moduleOrThrow();
        final NameSection names = Objects.requireNonNull(module.names(), "name section");

        Golden.assertMatches(
                Path.of("src/test/resources/examples/tiny-demos/area.wasm.map"), sourceMap);
        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, run.result().exitCode()),
                () -> assertEquals("", run.stderr()),
                () -> assertFalse(sourceMap.endsWith("\n")),
                () -> assertEquals("area.wasm.map", module.sourceMappingUrl()),
                () -> assertEquals("area", names.functionNames().find(0L)),
                () -> assertEquals("main", names.functionNames().find(1L)));
    }

    @Test
    @DisplayName("WebAssembly source maps embed sources without replacing inputs")
    void preservesSourcesWhenTheOutputDirectoryIsTheSourceDirectory(@TempDir @NotNull final Path directory)
            throws Exception {
        final String source = "fn main() { return 3; }\n";
        write(directory.resolve("src/x.tiny"), source);

        final Run wasm = run(directory, List.of("-o", "src", "src"));
        final String sourceMap = Files.readString(directory.resolve("src/x.wasm.map"), StandardCharsets.UTF_8);
        final Run c = run(directory, List.of("--target=c", "-o", "src", "src"));

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, wasm.result().exitCode()),
                () -> assertTrue(sourceMap.contains("\"sources\":[\"src/x.tiny\"]")),
                () -> assertTrue(sourceMap.contains("\"sourcesContent\":[\"fn main() { return 3; }\\n\"]")),
                () -> assertEquals(ExitCode.SUCCESS, c.result().exitCode()),
                () -> assertEquals(source, Files.readString(directory.resolve("src/x.tiny"), StandardCharsets.UTF_8)),
                () -> assertTrue(Files.exists(directory.resolve("src/x.c"))));
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "Windows allows no colon in a file name")
    @DisplayName("source-map URLs preserve colons in input file names")
    void preservesColonsInSourceMapUrls(@TempDir @NotNull final Path directory) throws Exception {
        write(directory.resolve("src/a:b.tiny"), "fn main() { return 3; }\n");

        final Run run = run(directory, List.of("-o", "out", "src"));
        final Path wasm = directory.resolve("out/a:b.wasm");
        final Path sourceMap = directory.resolve("out/a:b.wasm.map");
        final DecodedModule module = WasmReader.read(Files.readAllBytes(wasm), WasmFeatures.wasm2()).moduleOrThrow();
        final String mappingUrl = Objects.requireNonNull(module.sourceMappingUrl(), "source-mapping URL");

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, run.result().exitCode()),
                () -> assertEquals("./a:b.wasm.map", mappingUrl),
                () -> assertEquals(sourceMap.toUri(), wasm.toUri().resolve(mappingUrl)),
                () -> assertTrue(Files.readString(sourceMap, StandardCharsets.UTF_8)
                        .contains("\"sources\":[\"src/a:b.tiny\"]")));
    }

    @Test
    @DisplayName("a cached source map keeps embedded source text from its first input path")
    void keepsEmbeddedSourceMapsCorrectAcrossInputPaths(@TempDir @NotNull final Path directory) throws Exception {
        final String source = "fn main() { return 3; }\n";
        write(directory.resolve("src/good.tiny"), source);
        write(directory.resolve("other/good.tiny"), source);

        final Run first = run(directory, List.of("-o", "out", "src"));
        final Run second = run(directory, List.of("-o", "out", "other"));
        final String sourceMap = Files.readString(directory.resolve("out/good.wasm.map"), StandardCharsets.UTF_8);

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, first.result().exitCode()),
                () -> assertEquals(UnitStatus.COMPILED, first.result().report().units().getFirst().status()),
                () -> assertEquals(ExitCode.SUCCESS, second.result().exitCode()),
                () -> assertEquals(UnitStatus.CACHED, second.result().report().units().getFirst().status()),
                () -> assertEquals(1L, second.result().report().cache().hits()),
                () -> assertTrue(sourceMap.contains("\"sources\":[\"src/good.tiny\"]")),
                () -> assertTrue(sourceMap.contains("\"sourcesContent\":[\"fn main() { return 3; }\\n\"]")),
                () -> assertFalse(Files.exists(directory.resolve("out/good.tiny"))));
    }

    @Test
    @DisplayName("source-map URLs escape reserved and non-ASCII characters in output names")
    void escapesSourceMapUrls(@TempDir @NotNull final Path directory) throws Exception {
        final String name = "ä b#c%d";
        final String source = "fn main() { return 3; }\n";
        final String encoded = "%C3%A4%20b%23c%25d";
        write(directory.resolve("src/" + name + ".tiny"), source);

        final Run run = run(directory, List.of("-o", "out", "src"));
        final Path wasm = directory.resolve("out/" + name + ".wasm");
        final Path sourceMap = directory.resolve("out/" + name + ".wasm.map");
        final DecodedModule module = WasmReader.read(Files.readAllBytes(wasm), WasmFeatures.wasm2()).moduleOrThrow();
        final String mappingUrl = Objects.requireNonNull(module.sourceMappingUrl(), "source-mapping URL");
        final String mapText = Files.readString(sourceMap, StandardCharsets.UTF_8);

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, run.result().exitCode()),
                () -> assertEquals(encoded + ".wasm.map", mappingUrl),
                () -> assertEquals(
                        URI.create(sourceMap.toUri().toASCIIString()),
                        URI.create(wasm.toUri().toASCIIString()).resolve(mappingUrl)),
                () -> assertTrue(mapText.contains("\"sources\":[\"src/" + name + ".tiny\"]")),
                () -> assertTrue(mapText.contains("\"sourcesContent\":[\"fn main() { return 3; }\\n\"]")));
    }

    @Test
    @DisplayName("the driver builds C equal to the committed area snapshot with its wire name")
    void buildsC(@TempDir @NotNull final Path directory) throws Exception {
        write(directory.resolve("src/area.tiny"), corpus("ok/area.tiny"));

        final Run run = run(directory, List.of("--target=c", "-o", "out", "src"));
        final String expected = CPrelude.standard().text() + Files.readString(
                        Path.of("src/test/resources/examples/tiny/ok/area.c"), StandardCharsets.UTF_8)
                .replace("area.tiny", "r0:area.tiny");

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, run.result().exitCode()),
                () -> assertEquals("", run.stderr()),
                () -> assertEquals(expected,
                        Files.readString(directory.resolve("out/area.c"), StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("an identical run is cached while a target change recompiles and replaces the artifact")
    void tracksTargetInTheCache(@TempDir @NotNull final Path directory) throws Exception {
        write(directory.resolve("src/area.tiny"), corpus("ok/area.tiny"));
        final List<String> wasmArgs = List.of("-o", "out", "src");

        final Run first = run(directory, wasmArgs);
        final byte[] firstBytes = Files.readAllBytes(directory.resolve("out/area.wasm"));
        final byte[] firstMap = Files.readAllBytes(directory.resolve("out/area.wasm.map"));
        final Run second = run(directory, wasmArgs);
        final byte[] secondBytes = Files.readAllBytes(directory.resolve("out/area.wasm"));
        final byte[] secondMap = Files.readAllBytes(directory.resolve("out/area.wasm.map"));
        final Run changed = run(directory, List.of("--target=c", "-o", "out", "src"));

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, first.result().exitCode()),
                () -> assertEquals(UnitStatus.COMPILED, first.result().report().units().getFirst().status()),
                () -> assertEquals(UnitStatus.CACHED, second.result().report().units().getFirst().status()),
                () -> assertEquals(1L, second.result().report().cache().hits()),
                () -> assertArrayEquals(firstBytes, secondBytes),
                () -> assertArrayEquals(firstMap, secondMap),
                () -> assertEquals(UnitStatus.COMPILED, changed.result().report().units().getFirst().status()),
                () -> assertEquals(1L, changed.result().report().cache().hits()),
                () -> assertTrue(changed.result().report().units().getFirst().reasons().stream().anyMatch(
                        reason -> reason instanceof RebuildReason.OptionChanged changedOption
                                && changedOption.option().equals("--target"))),
                () -> assertFalse(Files.exists(directory.resolve("out/area.wasm"))),
                () -> assertFalse(Files.exists(directory.resolve("out/area.wasm.map"))),
                () -> assertTrue(Files.exists(directory.resolve("out/area.c"))));
    }

    @Test
    @DisplayName("driver diagnostics retain arity and extension codes with exact source paths")
    void rejectsInvalidInputs(@TempDir @NotNull final Path directory) throws Exception {
        write(directory.resolve("src/bad.tiny"), corpus("err/argument-count.tiny"));
        write(directory.resolve("src/noext"), "fn main() { return 1; }\n");

        final Run arity = run(directory, List.of("-o", "out", "src/bad.tiny"));
        final Run extension = run(directory, List.of("-o", "out", "src/noext"));

        assertAll(
                () -> assertEquals(ExitCode.COMPILATION_FAILED, arity.result().exitCode()),
                () -> assertTrue(arity.stderr().contains("error[TY0001]")),
                () -> assertTrue(arity.stderr().contains(" --> src/bad.tiny:2:20")),
                () -> assertFalse(Files.exists(directory.resolve("out/src/bad.wasm"))),
                () -> assertFalse(Files.exists(directory.resolve("out/src/bad.wasm.map"))),
                () -> assertEquals(ExitCode.COMPILATION_FAILED, extension.result().exitCode()),
                () -> assertTrue(extension.stderr().contains("error[TY0002]")),
                () -> assertTrue(extension.stderr().contains(" --> src/noext:1:1")),
                () -> assertFalse(Files.exists(directory.resolve("out/src/noext.wasm"))),
                () -> assertFalse(Files.exists(directory.resolve("out/src/noext.wasm.map"))));
    }

    @Test
    @DisplayName("nested source directories remain present in output and diagnostic paths")
    void keepsNestedPaths(@TempDir @NotNull final Path directory) throws Exception {
        write(directory.resolve("src/a.b/x.tiny"), "fn main() { return missing; }\n");

        final Run failed = run(directory, List.of("-o", "out", "src/a.b/x.tiny"));
        write(directory.resolve("src/a.b/x.tiny"), "fn main() { return 42; }\n");
        final Run succeeded = run(directory, List.of("-o", "out", "src"));

        assertAll(
                () -> assertEquals(ExitCode.COMPILATION_FAILED, failed.result().exitCode()),
                () -> assertTrue(failed.stderr().contains(" --> src/a.b/x.tiny:1:20")),
                () -> assertEquals(ExitCode.SUCCESS, succeeded.result().exitCode()),
                () -> assertTrue(Files.exists(directory.resolve("out/a.b/x.wasm"))),
                () -> assertTrue(Files.exists(directory.resolve("out/a.b/x.wasm.map"))));
    }

    @Test
    @Tag("toolchain")
    @Timeout(60)
    @DisplayName("the native target reports TY0003 before compiling a unit without a valid entry point")
    void reportsMissingEntryPoint(@TempDir @NotNull final Path directory) throws Exception {
        write(directory.resolve("src/library.tiny"), corpus("ok/library.tiny"));
        write(directory.resolve("src/parameter.tiny"), "fn main(value) { return value; }\n");

        final Run missing = run(directory, List.of("--target=native", "-o", "out", "src/library.tiny"));
        final Run parameterized = run(
                directory, List.of("--target=native", "-o", "out", "src/parameter.tiny"));

        assertAll(
                () -> assertEquals(ExitCode.COMPILATION_FAILED, missing.result().exitCode()),
                () -> assertTrue(missing.stderr().contains("error[TY0003]")),
                () -> assertTrue(missing.stderr().contains(" --> src/library.tiny:1:1")),
                () -> assertFalse(Files.exists(directory.resolve("out/src/library.bin"))),
                () -> assertEquals(ExitCode.COMPILATION_FAILED, parameterized.result().exitCode()),
                () -> assertTrue(parameterized.stderr().contains("error[TY0003]")),
                () -> assertTrue(parameterized.stderr().contains(" --> src/parameter.tiny:1:4")),
                () -> assertFalse(Files.exists(directory.resolve("out/src/parameter.bin"))));
    }

    @Test
    @DisplayName("invalid target values are usage errors and registered codes are explainable")
    void validatesOptionsAndExplainsCodes(@TempDir @NotNull final Path directory) throws Exception {
        final Run target = run(directory, List.of("--target=bogus", "src"));
        final Run own = run(directory, List.of("--explain", "TY0001"));
        final Run framework = run(directory, List.of("--explain", "AN0521"));

        assertAll(
                () -> assertEquals(ExitCode.USAGE, target.result().exitCode()),
                () -> assertTrue(target.stderr().contains(
                        "invalid value bogus for option --target: expected one of wasm, c, native")),
                () -> assertEquals(ExitCode.SUCCESS, own.result().exitCode()),
                () -> assertTrue(own.stdout().contains("TY0001")),
                () -> assertEquals(ExitCode.SUCCESS, framework.result().exitCode()),
                () -> assertTrue(framework.stdout().contains("AN0521")));
    }

    @Test
    @DisplayName("the service registry discovers exactly one tiny provider")
    void providerIsRegistered() {
        final List<CompilerDriverProvider> providers = ServiceLoader.load(
                        CompilerDriverProvider.class,
                        TinyCompiler.class.getClassLoader())
                .stream()
                .map(ServiceLoader.Provider::get)
                .filter(candidate -> candidate.language().equals("tiny"))
                .toList();

        assertEquals(1, providers.size());
        final CompilerDriverProvider provider = providers.getFirst();
        assertAll(
                () -> assertInstanceOf(TinyCompiler.Provider.class, provider),
                () -> assertEquals("tiny", provider.language()),
                () -> assertEquals("tiny", provider.create().identity().language()),
                () -> assertEquals("0.1.0", provider.create().identity().version()));
    }

    @Test
    @Timeout(60)
    @DisplayName("eight thousand left-associated additions lower on a 256 KiB stack")
    void lowersLongChainOnSmallStack() throws InterruptedException {
        final AtomicReference<TinyCompiler.Compilation> compilation = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final String text = "fn main() { return 1" + "+1".repeat(8_000) + "; }\n";
        final Thread thread = Thread.ofPlatform()
                .daemon(true)
                .stackSize(256L * 1_024L)
                .unstarted(() -> {
                    try {
                        compilation.set(TinyCompiler.compile("chain.tiny", text));
                    } catch (final Throwable throwable) {
                        failure.set(throwable);
                    }
                });

        thread.start();
        thread.join(60_000L);

        assertFalse(thread.isAlive(), "small-stack compilation did not terminate");
        assertNull(failure.get(), "small-stack compilation failed");
        final TinyCompiler.Compilation result = compilation.get();
        assertNotNull(result, "small-stack compilation result");
        assertFalse(result.diagnostics().hasErrors(), result.render());
        final WasmBinary binary = Objects.requireNonNull(result.wasm(), "WebAssembly output");
        final DecodedModule module = WasmReader.read(
                binary.bytes(), WasmFeatures.wasm2()).moduleOrThrow();
        assertEquals(new WasmSubsetInterpreter.Returned(8_001L),
                WasmSubsetInterpreter.run(module, "main", new long[0], 200_000L));
    }

    @Test
    @DisplayName("the parser accepts 512 nesting levels and reports the 513th")
    void reportsNestingLimit() {
        final TinyCompiler.Compilation accepted = TinyCompiler.compile("nested.tiny", nested(512));
        final TinyCompiler.Compilation rejected = TinyCompiler.compile("nested.tiny", nested(513));

        assertAll(
                () -> assertFalse(accepted.diagnostics().hasErrors(), accepted.render()),
                () -> assertTrue(rejected.diagnostics().hasErrors()),
                () -> assertTrue(rejected.render().contains("error[AN0202]: nesting too deep (limit 512)")));
    }

    @Test
    @DisplayName("nested calls compile without consuming the host stack")
    void compilesNestedCallsIteratively() {
        final String source = "fn f(x) { return x; } fn main() { return "
                + "f(".repeat(480) + "1" + ")".repeat(480) + "; }";
        final TinyCompiler.Compilation compilation = TinyCompiler.compile("calls.tiny", source);

        assertFalse(compilation.diagnostics().hasErrors(), compilation.render());
    }

    @Test
    @DisplayName("all container forms share the nesting limit and report it once")
    void reportsContainerNestingLimitOnce() {
        final TinyCompiler.Compilation calls = TinyCompiler.compile("calls.tiny", nestedCalls(513));
        final TinyCompiler.Compilation groups = TinyCompiler.compile("groups.tiny", rightNestedGroups(513));
        final TinyCompiler.Compilation multiArgumentCalls = TinyCompiler.compile(
                "multi-calls.tiny", nestedMultiArgumentCalls(513));
        final TinyCompiler.Compilation mixed = TinyCompiler.compile("mixed.tiny",
                "fn f(a, b) { return a; } fn main() { return f(1, "
                        + "(".repeat(512) + "1" + ")".repeat(512) + "); }");
        final TinyCompiler.Compilation tail = TinyCompiler.compile("tail.tiny",
                "fn main() { return " + "(".repeat(512) + "(1) + 2" + ")".repeat(512) + "; }");

        assertAll(
                () -> assertEquals(List.of("AN0202"), codes(calls), "calls"),
                () -> assertEquals(List.of("AN0202"), codes(groups), "groups"),
                () -> assertEquals(List.of("AN0202"), codes(multiArgumentCalls), "multi-argument calls"),
                () -> assertTrue(multiArgumentCalls.render().contains("nesting too deep (limit 512)")),
                () -> assertEquals(List.of("AN0202"), codes(mixed), "mixed containers"),
                () -> assertEquals(List.of("AN0202"), codes(tail), "tail"));
    }

    @Test
    @DisplayName("rewound nested-call parsing retains the nesting diagnostic")
    void retainsNestingDiagnosticAfterNestedCallRewind() {
        final TinyCompiler.Compilation compilation = TinyCompiler.compile("rewind.tiny",
                "fn f(a, b) { return a; } fn main() { return f(1 + "
                        + "(".repeat(513) + "5" + ")".repeat(513) + ", 2); }");

        assertEquals(List.of("AN0202"), codes(compilation));
    }

    @Test
    @Timeout(60)
    @DisplayName("nested multi-argument calls parse iteratively")
    void parsesNestedMultiArgumentCallsIteratively() {
        final TinyCompiler.Compilation compilation = TinyCompiler.compile(
                "multi-calls.tiny", nestedFirstArgumentCalls(40));

        assertFalse(compilation.diagnostics().hasErrors(), compilation.render());
    }

    @Test
    @Timeout(60)
    @DisplayName("deep multi-argument calls compile on a 256 KiB stack")
    void compilesDeepMultiArgumentCallsOnSmallStack() throws InterruptedException {
        final AtomicReference<TinyCompiler.Compilation> compilation = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform()
                .daemon(true)
                .stackSize(256L * 1_024L)
                .unstarted(() -> {
                    try {
                        compilation.set(TinyCompiler.compile("multi-calls.tiny", nestedMultiArgumentCalls(512)));
                    } catch (final Throwable throwable) {
                        failure.set(throwable);
                    }
                });

        thread.start();
        thread.join(60_000L);

        assertFalse(thread.isAlive(), "small-stack compilation did not terminate");
        assertNull(failure.get(), "small-stack compilation failed");
        final TinyCompiler.Compilation result = compilation.get();
        assertNotNull(result, "small-stack compilation result");
        assertFalse(result.diagnostics().hasErrors(), result.render());
    }

    @Test
    @Timeout(60)
    @DisplayName("long straight-line expressions keep the WebAssembly local count valid")
    void reusesWebAssemblyLocalsForLongExpressions() {
        final TinyCompiler.Compilation compilation = TinyCompiler.compile("locals.tiny",
                "fn main() { return 1" + "+1".repeat(25_000) + "; }");
        final WasmBinary binary = Objects.requireNonNull(compilation.wasm(), "WebAssembly output");
        final DecodedModule module = WasmReader.read(binary.bytes(), WasmFeatures.wasm2()).moduleOrThrow();

        assertAll(
                () -> assertFalse(compilation.diagnostics().hasErrors(), compilation.render()),
                () -> assertEquals(List.of(), WasmValidator.validate(module, WasmFeatures.wasm2())));
    }

    @Test
    @DisplayName("an empty tiny file stem is rejected without creating an output")
    void rejectsEmptyTinyStem(@TempDir @NotNull final Path directory) throws Exception {
        write(directory.resolve("src/.tiny"), "fn main() { return 1; }\n");

        final Run run = run(directory, List.of("-o", "out", "src/.tiny"));

        assertAll(
                () -> assertEquals(ExitCode.COMPILATION_FAILED, run.result().exitCode()),
                () -> assertTrue(run.stderr().contains("error[TY0002]")),
                () -> assertFalse(Files.exists(directory.resolve("out/src/.wasm"))));
    }

    @Test
    @DisplayName("dots in a file stem are preserved in the WebAssembly output name")
    void preservesDottedFileStem(@TempDir @NotNull final Path directory) throws Exception {
        write(directory.resolve("x.y.tiny"), "fn main() { return 1; }\n");

        final Run run = run(directory, List.of("-o", "out", "x.y.tiny"));

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, run.result().exitCode()),
                () -> assertTrue(Files.exists(directory.resolve("out/x.y.wasm"))));
    }

    @Test
    @DisplayName("C names remain distinct from the wrapper and C library identifiers")
    void manglesCNamesThatCouldCollide() {
        final TinyCompiler.Compilation compilation = TinyCompiler.compile("names.tiny", """
                fn an_main() { return 1; }
                fn int() { return an_main(); }
                fn printf() { return int(); }
                fn main() { return printf(); }
                """);
        final String c = Objects.requireNonNull(compilation.c(), "C output");

        assertAll(
                () -> assertFalse(compilation.diagnostics().hasErrors(), compilation.render()),
                () -> assertTrue(c.contains("int64_t an_an__main(void);")),
                () -> assertTrue(c.contains("int64_t an_int(void);")),
                () -> assertTrue(c.contains("int64_t an_printf(void);")),
                () -> assertTrue(c.contains("int64_t an_main(void);")));
    }

    @Test
    @DisplayName("public compilation entry points reject nulls and one-sided backend results")
    void rejectsInvalidCompilationApiArguments() {
        final Diagnostics diagnostics = Diagnostics.create();
        final SourceMap sources = SourceMap.create();

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> TinyCompiler.compile(null, "")),
                () -> assertThrows(NullPointerException.class, () -> TinyCompiler.compile("test.tiny", null)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> TinyCompiler.compile("\ud800.tiny", "fn main() { return 1; }")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new TinyCompiler.Compilation(diagnostics.finish(), sources, null, "")));
    }

    @NotNull
    private static List<String> codes(@NotNull final TinyCompiler.Compilation compilation) {
        return compilation.diagnostics().all().stream().map(diagnostic -> diagnostic.code().id()).toList();
    }

    @NotNull
    private static String nested(final int depth) {
        return "fn main() { return " + "(".repeat(depth) + "1 + 2" + ")".repeat(depth) + "; }\n";
    }

    @NotNull
    private static String nestedCalls(final int depth) {
        return "fn f(x) { return x; } fn main() { return "
                + "f(".repeat(depth) + "1" + ")".repeat(depth) + "; }\n";
    }

    @NotNull
    private static String rightNestedGroups(final int depth) {
        return "fn main() { return " + "(1 + ".repeat(depth) + "1" + ")".repeat(depth) + "; }\n";
    }

    @NotNull
    private static String nestedMultiArgumentCalls(final int depth) {
        final StringBuilder expression = new StringBuilder("1");
        for (int index = 0; index < depth; index++) {
            expression.insert(0, "f(1, ");
            expression.append(')');
        }
        return "fn f(a, b) { return a; } fn main() { return " + expression + "; }\n";
    }

    @NotNull
    private static String nestedFirstArgumentCalls(final int depth) {
        final StringBuilder expression = new StringBuilder("1");
        for (int index = 0; index < depth; index++) {
            expression.insert(0, "f(1 + ");
            expression.append(", 2)");
        }
        return "fn f(a, b) { return a; } fn main() { return " + expression + "; }\n";
    }

    private static void write(@NotNull final Path path, @NotNull final String text) throws Exception {
        Files.createDirectories(path.getParent());
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }

    @NotNull
    private static String corpus(@NotNull final String relative) throws Exception {
        return Files.readString(
                Path.of("src/test/resources/examples/tiny").resolve(relative),
                StandardCharsets.UTF_8);
    }

    @NotNull
    private static Run run(@NotNull final Path directory, @NotNull final List<String> args) {
        final StringBuilder stdout = new StringBuilder();
        final StringBuilder stderr = new StringBuilder();
        final DriverResult result = TinyCompiler.driver().run(DriverInvocation.builder(args)
                .workingDirectory(directory)
                .stdout(stdout)
                .stderr(stderr)
                .build());
        return new Run(result, stdout.toString(), stderr.toString());
    }

    /**
     * Retains one embedded run and both captured streams.
     *
     * @param result complete driver result
     * @param stdout captured standard output
     * @param stderr captured standard error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(@NotNull DriverResult result, @NotNull String stdout, @NotNull String stderr) {
    }
}
