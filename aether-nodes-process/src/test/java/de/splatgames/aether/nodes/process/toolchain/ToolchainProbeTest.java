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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.process.exec.CapturePolicy;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests version probing, feature probing, memoization and cancellation through an in-memory runner.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("ToolchainProbe")
class ToolchainProbeTest {

    /**
     * Generous bound for fixture synchronization on a shared build machine.
     */
    private static final long CONCURRENCY_TIMEOUT_SECONDS = 60L;

    /**
     * Fourth cancellation check is the first poll within {@link ProbeMemo}'s waiter path.
     */
    private static final int MEMO_AWAIT_CHECK = 4;

    @Test
    @DisplayName("find accepts clang and eagerly records only successful applicable features")
    void findsClangWithFeatures(@TempDir @NotNull final Path temporary) throws IOException {
        final Path clang = executable(temporary.resolve("clang-21"));
        final FakeProbeRunner runner = new FakeProbeRunner();
        configureClang(runner, "clang-21", ProbeRun.Status.EXITED);
        runner.respond(
                "clang-21",
                List.of("--target=wasm32-unknown-unknown", "-S", "-x", "c", "-", "-o", "-"),
                exited(1, "", ""));
        final ToolchainProbe probe = configuredProbe(clang, ToolKind.CLANG, runner);

        final ToolInstallation installation = probe.find(ToolKind.CLANG);

        assertAll(
                () -> assertThat(installation).isNotNull(),
                () -> assertThat(installation.executable()).isEqualTo(clang),
                () -> assertThat(installation.version().number()).isEqualTo("21.1.8"),
                () -> assertThat(installation.defaultTarget()).isEqualTo("x86_64-pc-linux-gnu"),
                () -> assertThat(installation.features()).containsExactly(
                        ToolFeature.SARIF_DIAGNOSTICS,
                        ToolFeature.RSP_QUOTING,
                        ToolFeature.DEBUG_RECORDS),
                () -> assertThat(installation.fingerprint()).matches("[0-9a-f]{64}"));
    }

    @Test
    @DisplayName("GCC and Apple CC select identity-specific diagnostic probes")
    void selectsCompilerIdentityFeatures(@TempDir @NotNull final Path temporary) throws IOException {
        final Path gcc = executable(temporary.resolve("gcc"));
        final Path cc = executable(temporary.resolve("cc"));
        final FakeProbeRunner gccRunner = new FakeProbeRunner();
        gccRunner.respond("gcc", List.of("-v"), exited(0, "", "gcc version 14.2.0 (Test)"));
        gccRunner.respond(
                "gcc",
                List.of("-fsyntax-only", "-fdiagnostics-format=sarif-stderr", "-x", "c", "-"),
                exited(0, "", ""));
        gccRunner.respond(
                "gcc",
                List.of("-fsyntax-only", "-fdiagnostics-format=json", "-x", "c", "-"),
                exited(0, "[]", ""));
        final FakeProbeRunner ccRunner = new FakeProbeRunner();
        configureClang(ccRunner, "cc", ProbeRun.Status.EXITED);
        final ToolInstallation gccInstallation = configuredProbe(gcc, ToolKind.GCC, gccRunner).find(ToolKind.GCC);
        final ToolInstallation ccInstallation = configuredProbe(cc, ToolKind.CC, ccRunner).find(ToolKind.CC);

        assertAll(
                () -> assertThat(gccInstallation.features()).containsExactly(
                        ToolFeature.SARIF_DIAGNOSTICS, ToolFeature.GCC_JSON_DIAGNOSTICS),
                () -> assertThat(ccInstallation.version().vendor()).isEqualTo(ToolVendor.UPSTREAM_LLVM),
                () -> assertThat(ccInstallation.features()).contains(
                        ToolFeature.SARIF_DIAGNOSTICS, ToolFeature.RSP_QUOTING));
    }

    @Test
    @DisplayName("a GCC command variable reports its GNU identity when clang is requested")
    void reportsGccInsteadOfClang(@TempDir @NotNull final Path temporary) throws IOException {
        final Path gcc = executable(temporary.resolve(tool("gcc")));
        final FakeProbeRunner runner = new FakeProbeRunner();
        runner.respond(tool("gcc"), List.of("--version"), exited(0, "gcc (Debian 12.2.0-14+deb12u1) 12.2.0", ""));
        final ToolchainProbe probe = ToolchainProbe.create(
                OsFamily.current(),
                Map.of("CC", "gcc", "PATH", temporary.toString()),
                KnownLocations.of(List.of(), List.of()),
                runner);

        final List<ProbeCandidate> report = probe.report(ToolKind.CLANG);

        assertAll(
                () -> assertThat(report).extracting(ProbeCandidate::path).containsExactly(gcc),
                () -> assertThat(report).extracting(ProbeCandidate::reason).containsExactly("reports gcc, not clang"),
                () -> assertThat(runner.count(tool("gcc"), List.of("--version"))).isEqualTo(1));
    }

    @Test
    @DisplayName("a clang command variable reports its clang identity when GCC is requested")
    void reportsClangInsteadOfGcc(@TempDir @NotNull final Path temporary) throws IOException {
        final Path clang = executable(temporary.resolve(tool("clang")));
        final FakeProbeRunner runner = new FakeProbeRunner();
        runner.respond(tool("clang"), List.of("-v"), exited(0, "Debian clang version 21.1.8", ""));
        final ToolchainProbe probe = ToolchainProbe.create(
                OsFamily.current(),
                Map.of("CC", "clang", "PATH", temporary.toString()),
                KnownLocations.of(List.of(), List.of()),
                runner);

        final List<ProbeCandidate> report = probe.report(ToolKind.GCC);

        assertAll(
                () -> assertThat(report).extracting(ProbeCandidate::path).containsExactly(clang),
                () -> assertThat(report).extracting(ProbeCandidate::reason).containsExactly("reports clang, not gcc"),
                () -> assertThat(runner.count(tool("clang"), List.of("-v"))).isEqualTo(1));
    }

    @Test
    @DisplayName("LLC and wasm-ld derive wasm support without a wasm feature process")
    void derivesWasmFeatures(@TempDir @NotNull final Path temporary) throws IOException {
        final Path llc = executable(temporary.resolve("llc-21"));
        final Path wasmLd = executable(temporary.resolve("wasm-ld-21"));
        final FakeProbeRunner llcRunner = new FakeProbeRunner();
        llcRunner.respond(
                "llc-21",
                List.of("--version"),
                exited(
                        0,
                        "LLVM version 21.1.8\nDefault target: x86_64\nRegistered Targets:\n  wasm32 - WebAssembly",
                        ""));
        llcRunner.respond("llc-21", List.of("-o", "-"), exited(0, "", ""));
        final FakeProbeRunner linkerRunner = new FakeProbeRunner();
        linkerRunner.respond("wasm-ld-21", List.of("--version"), exited(0, "LLD 21.1.8", ""));
        linkerRunner.respond(
                "wasm-ld-21", List.of("--rsp-quoting=posix", "--version"), exited(1, "", ""));

        final ToolInstallation llcInstallation = configuredProbe(llc, ToolKind.LLC, llcRunner).find(ToolKind.LLC);
        final ToolInstallation linkerInstallation = configuredProbe(
                wasmLd, ToolKind.WASM_LD, linkerRunner).find(ToolKind.WASM_LD);

        assertAll(
                () -> assertThat(llcInstallation.features()).containsExactly(
                        ToolFeature.WASM32_TARGET, ToolFeature.DEBUG_RECORDS),
                () -> assertThat(llcRunner.totalCount()).isEqualTo(2),
                () -> assertThat(linkerInstallation.features()).containsExactly(ToolFeature.WASM32_TARGET));
    }

    @Test
    @DisplayName("clang-cl runs no feature commands")
    void skipsClangClFeatures(@TempDir @NotNull final Path temporary) throws IOException {
        final Path clangCl = executable(temporary.resolve("clang-cl-21"));
        final FakeProbeRunner runner = new FakeProbeRunner();
        runner.respond(
                "clang-cl-21",
                List.of("--version"),
                exited(0, "clang version 21.1.8\nTarget: x86_64-pc-windows-msvc", ""));

        final ToolInstallation installation = configuredProbe(
                clangCl, ToolKind.CLANG_CL, runner).find(ToolKind.CLANG_CL);

        assertThat(installation.features()).isEmpty();
        assertThat(runner.totalCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("successful version and feature probes are shared by repeated finds and copies")
    void memoizesSuccessfulProbes(@TempDir @NotNull final Path temporary) throws IOException {
        final Path clang = executable(temporary.resolve("clang"));
        final FakeProbeRunner runner = new FakeProbeRunner();
        configureClang(runner, "clang", ProbeRun.Status.EXITED);
        final ToolchainProbe probe = configuredProbe(clang, ToolKind.CLANG, runner);

        final ToolInstallation first = probe.find(ToolKind.CLANG);
        final int afterFirst = runner.totalCount();
        final ToolInstallation second = probe.find(ToolKind.CLANG);
        final ToolInstallation copied = probe.withEnvironment(Map.of()).find(ToolKind.CLANG);

        assertThat(second).isEqualTo(first);
        assertThat(copied).isEqualTo(first);
        assertThat(runner.totalCount()).isEqualTo(afterFirst);
    }

    @Test
    @DisplayName("a changed file identity re-runs the version probe and changes the fingerprint")
    void reProbesChangedFile(@TempDir @NotNull final Path temporary) throws IOException {
        final Path clang = executable(temporary.resolve("clang"));
        final FakeProbeRunner runner = new FakeProbeRunner();
        configureClang(runner, "clang", ProbeRun.Status.EXITED);
        final ToolchainProbe probe = configuredProbe(clang, ToolKind.CLANG, runner);
        final ToolInstallation first = probe.find(ToolKind.CLANG);
        final FileTime original = Files.getLastModifiedTime(clang);
        Files.setLastModifiedTime(clang, FileTime.fromMillis(original.toMillis() + 2_000));

        final ToolInstallation second = probe.find(ToolKind.CLANG);

        assertThat(runner.count("clang", List.of("--version"))).isEqualTo(2);
        assertThat(second.fingerprint()).isNotEqualTo(first.fingerprint());
    }

    @Test
    @DisplayName("transient outcomes retry while output-limit outcomes are memoized")
    void appliesOutcomeMemoPolicy(@TempDir @NotNull final Path temporary) throws IOException {
        final Path timed = executable(temporary.resolve("timed"));
        final Path limited = executable(temporary.resolve("limited"));
        final FakeProbeRunner runner = new FakeProbeRunner();
        runner.respond("timed", List.of("--version"), result(ProbeRun.Status.TIMED_OUT));
        runner.respond("limited", List.of("--version"), result(ProbeRun.Status.OUTPUT_LIMIT));
        final ToolchainProbe timedProbe = configuredProbe(timed, ToolKind.custom("timed"), runner);
        final ToolchainProbe limitedProbe = configuredProbe(limited, ToolKind.custom("limited"), runner);

        timedProbe.report(ToolKind.custom("timed"));
        timedProbe.report(ToolKind.custom("timed"));
        limitedProbe.report(ToolKind.custom("limited"));
        limitedProbe.report(ToolKind.custom("limited"));

        assertThat(runner.count("timed", List.of("--version"))).isEqualTo(2);
        assertThat(runner.count("limited", List.of("--version"))).isEqualTo(1);
    }

    @Test
    @DisplayName("supports skips inapplicable pairs and reuses eager feature results")
    void supportsUsesFeatureMemo(@TempDir @NotNull final Path temporary) throws IOException {
        final Path clang = executable(temporary.resolve("clang"));
        final FakeProbeRunner runner = new FakeProbeRunner();
        configureClang(runner, "clang", ProbeRun.Status.EXITED);
        final ToolchainProbe probe = configuredProbe(clang, ToolKind.CLANG, runner);
        final ToolInstallation installation = probe.find(ToolKind.CLANG);
        final int before = runner.totalCount();

        final boolean sarif = probe.supports(installation, ToolFeature.SARIF_DIAGNOSTICS);
        final boolean json = probe.supports(installation, ToolFeature.GCC_JSON_DIAGNOSTICS);

        assertThat(sarif).isTrue();
        assertThat(json).isFalse();
        assertThat(runner.totalCount()).isEqualTo(before);
    }

    @Test
    @DisplayName("pre-cancelled and process-cancelled calls throw without retaining partial results")
    void propagatesCancellation(@TempDir @NotNull final Path temporary) throws IOException {
        final Path clang = executable(temporary.resolve("clang"));
        final FakeProbeRunner runner = new FakeProbeRunner();
        runner.respond("clang", List.of("--version"), result(ProbeRun.Status.CANCELLED));
        final ToolchainProbe probe = configuredProbe(clang, ToolKind.CLANG, runner);
        final Cancellation cancelled = () -> true;

        assertThatThrownBy(() -> probe.find(ToolKind.CLANG, cancelled)).isInstanceOf(CancelledException.class);
        assertThat(runner.totalCount()).isZero();
        assertThatThrownBy(() -> probe.find(ToolKind.CLANG)).isInstanceOf(CancelledException.class);
        assertThat(runner.count("clang", List.of("--version"))).isEqualTo(1);
    }

    @Test
    @Tag("concurrency")
    @DisplayName("concurrent finds coalesce one version process")
    void coalescesConcurrentFinds(@TempDir @NotNull final Path temporary) throws Exception {
        final Path clang = executable(temporary.resolve("clang"));
        final FakeProbeRunner runner = new FakeProbeRunner();
        configureClang(runner, "clang", ProbeRun.Status.EXITED);
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        runner.block("clang", List.of("--version"), entered, release);
        final ToolchainProbe probe = configuredProbe(clang, ToolKind.CLANG, runner);
        final CountDownLatch waiterAtMemoAwait = new CountDownLatch(1);
        final AtomicReference<ToolInstallation> first = new AtomicReference<>();
        final AtomicReference<ToolInstallation> second = new AtomicReference<>();
        final Thread owner = Thread.ofPlatform().unstarted(() -> first.set(probe.find(ToolKind.CLANG)));
        final Thread waiter = Thread.ofPlatform().unstarted(() -> second.set(probe.find(
                ToolKind.CLANG, new AwaitingCancellation(Cancellation.NONE, waiterAtMemoAwait))));

        owner.start();
        assertThat(entered.await(CONCURRENCY_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        waiter.start();
        assertThat(waiterAtMemoAwait.await(CONCURRENCY_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        release.countDown();
        owner.join(TimeUnit.SECONDS.toMillis(CONCURRENCY_TIMEOUT_SECONDS));
        waiter.join(TimeUnit.SECONDS.toMillis(CONCURRENCY_TIMEOUT_SECONDS));

        assertAll(
                () -> assertThat(owner.isAlive()).isFalse(),
                () -> assertThat(waiter.isAlive()).isFalse(),
                () -> assertThat(first.get()).isEqualTo(second.get()),
                () -> assertThat(runner.count("clang", List.of("--version"))).isEqualTo(1));
    }

    @Test
    @Tag("concurrency")
    @DisplayName("a cancelled waiter leaves the memo owner running")
    void cancelsWaiterIndependently(@TempDir @NotNull final Path temporary) throws Exception {
        final Path clang = executable(temporary.resolve("clang"));
        final FakeProbeRunner runner = new FakeProbeRunner();
        configureClang(runner, "clang", ProbeRun.Status.EXITED);
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        runner.block("clang", List.of("--version"), entered, release);
        final ToolchainProbe probe = configuredProbe(clang, ToolKind.CLANG, runner);
        final CancellationSource waiterCancellation = CancellationSource.create();
        final CountDownLatch waiterAtMemoAwait = new CountDownLatch(1);
        final AtomicReference<Throwable> waiterFailure = new AtomicReference<>();
        final Thread owner = Thread.ofPlatform().unstarted(() -> probe.find(ToolKind.CLANG));
        final Thread waiter = Thread.ofPlatform().unstarted(() -> {
            try {
                probe.find(
                        ToolKind.CLANG,
                        new AwaitingCancellation(waiterCancellation.token(), waiterAtMemoAwait));
            } catch (final Throwable failure) {
                waiterFailure.set(failure);
            }
        });

        owner.start();
        assertThat(entered.await(CONCURRENCY_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        waiter.start();
        assertThat(waiterAtMemoAwait.await(CONCURRENCY_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        waiterCancellation.cancel();
        waiter.join(TimeUnit.SECONDS.toMillis(CONCURRENCY_TIMEOUT_SECONDS));
        release.countDown();
        owner.join(TimeUnit.SECONDS.toMillis(CONCURRENCY_TIMEOUT_SECONDS));
        waiterCancellation.close();

        assertAll(
                () -> assertThat(waiter.isAlive()).isFalse(),
                () -> assertThat(owner.isAlive()).isFalse(),
                () -> assertThat(waiterFailure.get()).isInstanceOf(CancelledException.class),
                () -> assertThat(runner.count("clang", List.of("--version"))).isEqualTo(1));
    }

    @Test
    @Tag("concurrency")
    @DisplayName("a waiter retries after the memo owner is cancelled")
    void retriesAfterOwnerCancellation(@TempDir @NotNull final Path temporary) throws Exception {
        final Path clang = executable(temporary.resolve("clang"));
        final FakeProbeRunner runner = new FakeProbeRunner();
        configureClang(runner, "clang", ProbeRun.Status.EXITED);
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        runner.block("clang", List.of("--version"), entered, release);
        final ToolchainProbe probe = configuredProbe(clang, ToolKind.CLANG, runner);
        final CancellationSource ownerCancellation = CancellationSource.create();
        final CountDownLatch waiterAtMemoAwait = new CountDownLatch(1);
        final AtomicReference<Throwable> ownerFailure = new AtomicReference<>();
        final AtomicReference<ToolInstallation> waiterResult = new AtomicReference<>();
        final Thread owner = Thread.ofPlatform().unstarted(() -> {
            try {
                probe.find(ToolKind.CLANG, ownerCancellation.token());
            } catch (final Throwable failure) {
                ownerFailure.set(failure);
            }
        });
        final Thread waiter = Thread.ofPlatform().unstarted(() -> waiterResult.set(probe.find(
                ToolKind.CLANG, new AwaitingCancellation(Cancellation.NONE, waiterAtMemoAwait))));

        owner.start();
        assertThat(entered.await(CONCURRENCY_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        waiter.start();
        assertThat(waiterAtMemoAwait.await(CONCURRENCY_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        ownerCancellation.cancel();
        release.countDown();
        owner.join(TimeUnit.SECONDS.toMillis(CONCURRENCY_TIMEOUT_SECONDS));
        waiter.join(TimeUnit.SECONDS.toMillis(CONCURRENCY_TIMEOUT_SECONDS));
        ownerCancellation.close();

        assertAll(
                () -> assertThat(owner.isAlive()).isFalse(),
                () -> assertThat(waiter.isAlive()).isFalse(),
                () -> assertThat(ownerFailure.get()).isInstanceOf(CancelledException.class),
                () -> assertThat(waiterResult.get()).isNotNull(),
                () -> assertThat(runner.count("clang", List.of("--version"))).isEqualTo(2));
    }

    @Test
    @DisplayName("interrupted process cancellation preserves the interrupt flag")
    void preservesInterruptFlag(@TempDir @NotNull final Path temporary) throws Exception {
        final Path clang = executable(temporary.resolve("clang"));
        final AtomicBoolean ran = new AtomicBoolean();
        final ProbeRunner runner = (command, limits, cancellation) -> {
            ran.set(true);
            Thread.currentThread().interrupt();
            return result(ProbeRun.Status.CANCELLED);
        };
        final ToolchainProbe probe = ToolchainProbe.create(
                        OsFamily.LINUX, Map.of(), KnownLocations.of(List.of(), List.of()), runner)
                .withConfigured(ToolKind.CLANG, clang);
        final AtomicBoolean caught = new AtomicBoolean();
        final AtomicBoolean interrupted = new AtomicBoolean();
        final Thread thread = Thread.ofPlatform().unstarted(() -> {
            try {
                probe.find(ToolKind.CLANG);
            } catch (final CancelledException exception) {
                caught.set(true);
                interrupted.set(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
        });

        thread.start();
        thread.join(TimeUnit.SECONDS.toMillis(CONCURRENCY_TIMEOUT_SECONDS));

        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(ran).isTrue(),
                () -> assertThat(caught).isTrue(),
                () -> assertThat(interrupted).isTrue());
    }

    @Test
    @DisplayName("a pre-interrupted call aborts before candidate enumeration or process execution")
    void rejectsPreInterruptedCaller(@TempDir @NotNull final Path temporary) throws Exception {
        final AtomicBoolean ran = new AtomicBoolean();
        final ProbeRunner runner = (command, limits, cancellation) -> {
            ran.set(true);
            return exited(0, "clang version 21.1.8", "");
        };
        final ToolchainProbe probe = ToolchainProbe.create(
                        OsFamily.LINUX, Map.of(), KnownLocations.of(List.of(), List.of()), runner)
                .withConfigured(ToolKind.CLANG, temporary.resolve("missing"));
        final AtomicBoolean caught = new AtomicBoolean();
        final AtomicBoolean interrupted = new AtomicBoolean();
        final Thread thread = Thread.ofPlatform().unstarted(() -> {
            Thread.currentThread().interrupt();
            try {
                probe.report(ToolKind.CLANG);
            } catch (final CancelledException exception) {
                caught.set(true);
                interrupted.set(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
        });

        thread.start();
        thread.join(TimeUnit.SECONDS.toMillis(CONCURRENCY_TIMEOUT_SECONDS));

        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(ran).isFalse(),
                () -> assertThat(caught).isTrue(),
                () -> assertThat(interrupted).isTrue());
    }

    @Test
    @DisplayName("candidate limit probes 64 files and reports every later file without running it")
    void enforcesCandidateLimit(@TempDir @NotNull final Path temporary) throws IOException {
        final List<Path> directories = new ArrayList<>();
        final FakeProbeRunner runner = new FakeProbeRunner();
        runner.respond("many", List.of("--version"), exited(1, "", ""));
        for (int index = 0; index < 70; index++) {
            final Path directory = Files.createDirectory(temporary.resolve("d" + index));
            executable(directory.resolve("many"));
            directories.add(directory);
        }
        final ToolchainProbe probe = ToolchainProbe.create(
                OsFamily.LINUX, Map.of(), KnownLocations.of(List.of(), directories), runner);

        final List<ProbeCandidate> report = probe.report(ToolKind.custom("many"));

        assertThat(runner.count("many", List.of("--version"))).isEqualTo(64);
        assertThat(report).filteredOn(candidate -> candidate.reason().equals(
                "not probed: candidate limit 64 reached")).hasSize(6);
    }

    @Test
    @DisplayName("the same real file reached through a later symlink is not probed twice")
    void deDuplicatesRealPaths(@TempDir @NotNull final Path temporary) throws IOException {
        Assumptions.assumeTrue(
                Files.getFileStore(temporary).supportsFileAttributeView("posix"),
                "symbolic-link fixture requires a POSIX file system");
        final Path firstDirectory = Files.createDirectory(temporary.resolve("first"));
        final Path secondDirectory = Files.createDirectory(temporary.resolve("second"));
        final Path first = executable(firstDirectory.resolve("clang"));
        final Path duplicate = secondDirectory.resolve("clang");
        Files.createSymbolicLink(duplicate, Path.of("..").resolve(firstDirectory.getFileName()).resolve("clang"));
        final FakeProbeRunner runner = new FakeProbeRunner();
        runner.respond("clang", List.of("--version"), exited(1, "", ""));
        final ToolchainProbe probe = ToolchainProbe.create(
                OsFamily.LINUX,
                Map.of(),
                KnownLocations.of(List.of(), List.of(firstDirectory, secondDirectory)),
                runner);

        final List<ProbeCandidate> report = probe.report(ToolKind.CLANG);

        assertAll(
                () -> assertThat(report).extracting(ProbeCandidate::path).containsExactly(first, duplicate),
                () -> assertThat(report).extracting(ProbeCandidate::reason).containsExactly(
                        "version command exited with code 1", "same file as " + first),
                () -> assertThat(runner.count("clang", List.of("--version"))).isEqualTo(1));
    }

    @Test
    @DisplayName("versioned multi-call aliases sharing one file are probed under each invoked name")
    void probesMultiCallAliases(@TempDir @NotNull final Path temporary) throws IOException {
        Assumptions.assumeTrue(
                Files.getFileStore(temporary).supportsFileAttributeView("posix"),
                "symbolic-link fixture requires a POSIX file system");
        final Path wrapper = executable(temporary.resolve("wrapper"));
        final Path gcc13 = temporary.resolve("gcc-13");
        final Path gcc12 = temporary.resolve("gcc-12");
        Files.createSymbolicLink(gcc13, wrapper.getFileName());
        Files.createSymbolicLink(gcc12, wrapper.getFileName());
        final FakeProbeRunner runner = new FakeProbeRunner();
        runner.respond("gcc-13", List.of("-v"), exited(1, "", ""));
        runner.respond("gcc-12", List.of("-v"), exited(0, "", "gcc version 12.2.0 (Test)"));
        final ToolchainProbe probe = ToolchainProbe.create(
                OsFamily.LINUX,
                Map.of("PATH", temporary.toString()),
                KnownLocations.of(List.of(), List.of()),
                runner);

        final List<ProbeCandidate> report = probe.report(ToolKind.GCC);

        assertAll(
                () -> assertThat(report).extracting(candidate -> candidate.path().getFileName().toString())
                        .containsExactly("gcc-13", "gcc-12"),
                () -> assertThat(report).extracting(ProbeCandidate::reason)
                        .containsExactly("version command exited with code 1", "version 12.2.0"),
                () -> assertThat(runner.count("gcc-13", List.of("-v"))).isEqualTo(1),
                () -> assertThat(runner.count("gcc-12", List.of("-v"))).isEqualTo(1));
    }

    @Test
    @DisplayName("a configured symbolic-link loop reports unreadable file attributes")
    void reportsConfiguredSymbolicLinkLoop(@TempDir @NotNull final Path temporary) throws IOException {
        Assumptions.assumeTrue(
                Files.getFileStore(temporary).supportsFileAttributeView("posix"),
                "symbolic-link fixture requires a POSIX file system");
        final Path loop = temporary.resolve("loop");
        Files.createSymbolicLink(loop, loop.getFileName());
        final FakeProbeRunner runner = new FakeProbeRunner();
        final ToolchainProbe probe = configuredProbe(loop, ToolKind.CLANG, runner);

        final List<ProbeCandidate> report = probe.report(ToolKind.CLANG);

        assertThat(report).extracting(ProbeCandidate::reason).containsExactly("file attributes cannot be read");
        assertThat(runner.totalCount()).isZero();
    }

    @Test
    @DisplayName("a configured dangling symbolic link is reported as not found")
    void reportsConfiguredDanglingSymbolicLinkAsNotFound(@TempDir @NotNull final Path temporary) throws IOException {
        Assumptions.assumeTrue(
                Files.getFileStore(temporary).supportsFileAttributeView("posix"),
                "symbolic-link fixture requires a POSIX file system");
        final Path dangling = temporary.resolve("dangling");
        Files.createSymbolicLink(dangling, Path.of("missing"));
        final ToolchainProbe probe = configuredProbe(dangling, ToolKind.CLANG, new FakeProbeRunner());

        final List<ProbeCandidate> report = probe.report(ToolKind.CLANG);

        assertThat(report).extracting(ProbeCandidate::reason).containsExactly("not found");
    }

    @Test
    @DisplayName("changed capture limits do not reuse version output observed under other limits")
    void respectsCaptureConfiguration(@TempDir @NotNull final Path temporary) throws IOException {
        final Path clang = executable(temporary.resolve("clang"));
        final FakeProbeRunner runner = new FakeProbeRunner();
        runner.respond("clang", List.of("--version"), exited(0, "clang version 21.1.8", ""));
        final ToolchainProbe probe = configuredProbe(clang, ToolKind.CLANG, runner);
        final ToolchainProbe withoutCapture = probe.withLimits(
                ToolchainProbe.defaultLimits().withCapture(new CapturePolicy(0, 0)));

        assertThat(probe.report(ToolKind.CLANG)).extracting(ProbeCandidate::reason)
                .containsExactly("version 21.1.8");
        assertThat(withoutCapture.report(ToolKind.CLANG)).extracting(ProbeCandidate::reason)
                .containsExactly("unrecognised version output");
        assertThat(runner.count("clang", List.of("--version"))).isEqualTo(2);
    }

    @Test
    @DisplayName("a later-created llvm-config bindir is retried after an earlier missing-directory result")
    void retriesMissingLlvmConfigBindir(@TempDir @NotNull final Path temporary) throws IOException {
        final Path llvmConfig = executable(temporary.resolve(tool("llvm-config")));
        final Path bindir = temporary.resolve("later-bindir");
        final FakeProbeRunner runner = new FakeProbeRunner();
        runner.respond(tool("llvm-config"), List.of("--bindir"), exited(0, bindir.toString(), ""));
        final ToolchainProbe probe = ToolchainProbe.create(
                OsFamily.current(),
                Map.of("LLVM_CONFIG", llvmConfig.toString()),
                KnownLocations.of(List.of(), List.of()),
                runner);

        final List<ProbeCandidate> first = probe.report(ToolKind.CLANG);
        Files.createDirectory(bindir);
        executable(bindir.resolve(tool("clang")));
        runner.respond(tool("clang"), List.of("--version"), exited(0, "clang version 21.1.8", ""));
        final ToolInstallation second = probe.find(ToolKind.CLANG);

        assertAll(
                () -> assertThat(first).extracting(ProbeCandidate::reason)
                        .containsExactly("llvm-config --bindir failed: directory does not exist"),
                () -> assertThat(second).isNotNull().extracting(ToolInstallation::executable)
                        .isEqualTo(bindir.resolve(tool("clang"))),
                () -> assertThat(runner.count(tool("llvm-config"), List.of("--bindir"))).isEqualTo(2));
    }

    @Test
    @DisplayName("NUL in a command-variable prefix is rejected as malformed candidate input")
    void rejectsNulCommandPrefix(@TempDir @NotNull final Path temporary) throws IOException {
        final Path gcc = executable(temporary.resolve(tool("gcc")));
        final ToolchainProbe probe = ToolchainProbe.create(
                OsFamily.current(),
                Map.of("CC", "gcc a\0b", "PATH", temporary.toString()),
                KnownLocations.of(List.of(), List.of()),
                new FakeProbeRunner());

        final List<ProbeCandidate> report = probe.report(ToolKind.CC);

        assertAll(
                () -> assertThat(report).extracting(ProbeCandidate::path).containsExactly(gcc),
                () -> assertThat(report).extracting(ProbeCandidate::reason)
                        .containsExactly("invalid command argument"));
    }

    @Test
    @DisplayName("public methods reject nulls, foreign file systems and environment secrets in text")
    void validatesPublicInputs(@TempDir @NotNull final Path temporary) throws IOException {
        final FakeProbeRunner runner = new FakeProbeRunner();
        final ToolchainProbe probe = ToolchainProbe.create(
                OsFamily.LINUX,
                Map.of("SECRET", "abc"),
                KnownLocations.of(List.of(), List.of()),
                runner);
        final Path zip = temporary.resolve("paths.zip");
        final URI uri = URI.create("jar:" + zip.toUri());
        final ToolInstallation tool = new ToolInstallation(
                ToolKind.CLANG,
                temporary.resolve("clang"),
                temporary.resolve("real-clang"),
                "configured",
                new ToolVersion(
                        ToolVendor.UPSTREAM_LLVM,
                        "",
                        21,
                        1,
                        8,
                        OptionalInt.of(21),
                        "clang version 21.1.8"),
                null,
                List.of(),
                java.util.Set.of(),
                "0".repeat(64));

        assertThatNullPointerException().isThrownBy(() -> probe.find(null));
        assertThatNullPointerException().isThrownBy(() -> probe.find(ToolKind.CLANG, null));
        assertThatNullPointerException().isThrownBy(() -> probe.report(null));
        assertThatNullPointerException().isThrownBy(() -> probe.report(ToolKind.CLANG, null));
        assertThatNullPointerException().isThrownBy(() -> probe.supports(null, ToolFeature.RSP_QUOTING));
        assertThatNullPointerException().isThrownBy(() -> probe.supports(tool, null));
        assertThatNullPointerException().isThrownBy(() ->
                probe.supports(tool, ToolFeature.RSP_QUOTING, null));
        assertThatNullPointerException().isThrownBy(() -> probe.withEnvironment(null));
        final Map<String, String> nullKey = new java.util.HashMap<>();
        nullKey.put(null, "value");
        final Map<String, String> nullValue = new java.util.HashMap<>();
        nullValue.put("NAME", null);
        assertThatNullPointerException().isThrownBy(() -> probe.withEnvironment(nullKey));
        assertThatNullPointerException().isThrownBy(() -> probe.withEnvironment(nullValue));
        assertThatNullPointerException().isThrownBy(() -> probe.withLimits(null));
        assertThatNullPointerException().isThrownBy(() -> probe.withConfigured(null, temporary));
        assertThatNullPointerException().isThrownBy(() -> probe.withConfigured(ToolKind.CLANG, null));
        try (FileSystem fileSystem = FileSystems.newFileSystem(uri, Map.of("create", "true"))) {
            assertThatIllegalArgumentException().isThrownBy(() ->
                    probe.withConfigured(ToolKind.CLANG, fileSystem.getPath("/clang")));
        }
        assertThat(probe.toString()).contains("environment of 1 variables").doesNotContain("abc");
    }

    /**
     * Signals just before a waiter polls the existing memo future while delegating cancellation semantics.
     *
     * <p>The probe reaches this token's fourth check only after an owner has installed the future and the
     * {@code ProbeMemo} waiter path has begun its poll.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AwaitingCancellation implements Cancellation {

        /**
         * Actual cancellation state.
         */
        @NotNull
        private final Cancellation delegate;

        /**
         * Signals the deterministic memo-wait point.
         */
        @NotNull
        private final CountDownLatch memoAwaited;

        /**
         * Number of checks performed by the current probe path.
         */
        @NotNull
        private final AtomicInteger checks = new AtomicInteger();

        /**
         * Creates a token that observes one delegate and signals its memo-wait poll.
         *
         * @param delegate actual cancellation token
         * @param memoAwaited latch decremented immediately before polling the memo future
         */
        private AwaitingCancellation(@NotNull final Cancellation delegate,
                @NotNull final CountDownLatch memoAwaited) {
            this.delegate = delegate;
            this.memoAwaited = memoAwaited;
        }

        /**
         * Reports whether the delegated token has been cancelled.
         *
         * @return {@code true} when cancellation is requested
         */
        @Override
        public boolean isCancelled() {
            return this.delegate.isCancelled();
        }

        /**
         * Signals the first memo wait and delegates cancellation checking.
         *
         * @throws CancelledException if the delegated token has been cancelled
         */
        @Override
        public void checkCancelled() {
            if (this.checks.incrementAndGet() == MEMO_AWAIT_CHECK) {
                this.memoAwaited.countDown();
            }
            this.delegate.checkCancelled();
        }
    }

    /**
     * Names a program file the way the running platform does.
     *
     * @param name program name without an extension
     * @return the name, with {@code .exe} on Windows
     */
    @NotNull
    private static String tool(@NotNull final String name) {
        return OsFamily.current().isWindows() ? name + ".exe" : name;
    }

    /**
     * Creates a configured probe with no other discovery locations.
     *
     * @param executable configured path
     * @param kind configured kind
     * @param runner fake process runner
     * @return immutable probe
     */
    @NotNull
    private static ToolchainProbe configuredProbe(@NotNull final Path executable,
            @NotNull final ToolKind kind,
            @NotNull final FakeProbeRunner runner) {
        return ToolchainProbe.create(
                        OsFamily.LINUX, Map.of(), KnownLocations.of(List.of(), List.of()), runner)
                .withConfigured(kind, executable);
    }

    /**
     * Configures one clang version and all four clang feature commands as successful.
     *
     * @param runner fake runner
     * @param program executable file name
     * @param versionStatus version process status
     */
    private static void configureClang(@NotNull final FakeProbeRunner runner,
            @NotNull final String program,
            @NotNull final ProbeRun.Status versionStatus) {
        final ProbeRun version = new ProbeRun(
                versionStatus,
                versionStatus == ProbeRun.Status.EXITED ? 0 : -1,
                "Debian clang version 21.1.8\nTarget: x86_64-pc-linux-gnu",
                "",
                "");
        runner.respond(program, List.of("--version"), version);
        runner.respond(program, List.of("-v"), version);
        runner.respond(
                program,
                List.of("-fsyntax-only", "-fdiagnostics-format=sarif", "-x", "c", "-"),
                exited(0, "", "warning: unstable"));
        runner.respond(
                program,
                List.of("--rsp-quoting=posix", "-fsyntax-only", "-x", "c", "-"),
                exited(0, "", ""));
        runner.respond(
                program,
                List.of("--target=wasm32-unknown-unknown", "-S", "-x", "c", "-", "-o", "-"),
                exited(0, "", ""));
        runner.respond(
                program,
                List.of("-Wno-override-module", "-x", "ir", "-", "-S", "-o", "-"),
                exited(0, "", ""));
    }

    /**
     * Creates one exited fake result.
     *
     * @param code exit code
     * @param stdout standard output
     * @param stderr standard error
     * @return immutable fake result
     */
    @NotNull
    private static ProbeRun exited(final int code,
            @NotNull final String stdout,
            @NotNull final String stderr) {
        return new ProbeRun(ProbeRun.Status.EXITED, code, stdout, stderr, "");
    }

    /**
     * Creates one empty non-exited fake result.
     *
     * @param status non-exited status
     * @return immutable fake result
     */
    @NotNull
    private static ProbeRun result(@NotNull final ProbeRun.Status status) {
        return new ProbeRun(status, -1, "", "", status == ProbeRun.Status.FAILED_TO_START ? "failed" : "");
    }

    /**
     * Creates an executable test file.
     *
     * @param path file path
     * @return normalized absolute path
     * @throws IOException if fixture creation fails
     */
    @NotNull
    private static Path executable(@NotNull final Path path) throws IOException {
        Files.createFile(path);
        path.toFile().setExecutable(true, false);
        return path.toAbsolutePath().normalize();
    }
}
