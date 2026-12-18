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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cache.ActionKey;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cache.CacheEntry;
import de.splatgames.aether.nodes.driver.cache.CacheWrite;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.input.ScannedUnit;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies advisory index encoding, validation, and ordered rebuild explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnitIndexTest {

    /**
     * First implementation identity.
     */
    @NotNull
    private static final Digest IMPLEMENTATION_ONE = Digest.of(new byte[]{1});

    /**
     * Second implementation identity.
     */
    @NotNull
    private static final Digest IMPLEMENTATION_TWO = Digest.of(new byte[]{2});

    @Test
    @DisplayName("encodes one deterministic JSON blob with all key parts")
    void encodesGolden(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final BuildSettings<Void> settings = settings(
                directory, cache, OptionSet.standard().defaults(), IMPLEMENTATION_ONE);
        final ActionKeys keys = new ActionKeys(settings);
        final UnitId main = new UnitId("src", "main.calc");
        final UnitId dependency = new UnitId("src", "dependency.calc");
        final Job.Compile job = job(main);
        final Digest source = Digest.of(new byte[]{3});
        final Digest output = Digest.of(new byte[]{4});
        final ActionKeys.CompileKey key = compileKey(
                keys, job, main, source,
                Map.of(dependency, new ActionKeys.DependencyKey(null, output, false)), directory);
        new UnitIndex(settings, keys).put(job, key, false);

        final BuildCache.Hit hit = (BuildCache.Hit) cache.get(indexKey(job));
        final byte[] blob = cache.blob(hit.entry().diagnosticsDigest());
        final StringBuilder expected = new StringBuilder()
                .append("{\"version\":1,\"failed\":false,\"compiler\":\"")
                .append(keys.compilerPart().toHex())
                .append("\",\"options\":{");
        boolean separator = false;
        for (final Map.Entry<String, Digest> option : keys.optionDigests().entrySet()) {
            if (separator) {
                expected.append(',');
            }
            separator = true;
            expected.append('"').append(option.getKey()).append("\":\"")
                    .append(option.getValue().toHex()).append('"');
        }
        expected.append("},\"sources\":{\"src:main.calc\":\"")
                .append(source.toHex())
                .append("\"},\"dependencies\":{\"src:dependency.calc\":\"")
                .append(output.toHex())
                .append("\"}}");

        assertAll(
                () -> assertThat(hit.entry().blobDigests()).containsExactly(hit.entry().diagnosticsDigest()),
                () -> assertThat(blob).asString(StandardCharsets.UTF_8).isEqualTo(expected.toString()));
    }

    @Test
    @DisplayName("orders compiler, literal option, source, and dependency changes")
    void ordersReasons(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final BuildSettings<Void> previousSettings = settings(
                directory, cache, OptionSet.standard().defaults(), IMPLEMENTATION_ONE);
        final ActionKeys previousKeys = new ActionKeys(previousSettings);
        final UnitId main = new UnitId("src", "main.calc");
        final UnitId alpha = new UnitId("src", "alpha.calc");
        final UnitId beta = new UnitId("src", "beta.calc");
        final Job.Compile job = job(main);
        final ActionKeys.CompileKey previous = compileKey(
                previousKeys, job, main, Digest.of(new byte[]{3}),
                Map.of(beta, new ActionKeys.DependencyKey(null, Digest.of(new byte[]{4}), false)), directory);
        new UnitIndex(previousSettings, previousKeys).put(job, previous, false);

        final ParsedOptions changedOptions = OptionSet.standard().parse(
                List.of("--werror"), Map.of(), directory, null).options();
        final BuildSettings<Void> currentSettings = settings(
                directory, cache, changedOptions, IMPLEMENTATION_TWO);
        final ActionKeys currentKeys = new ActionKeys(currentSettings);
        final ActionKeys.CompileKey current = compileKey(
                currentKeys, job, main, Digest.of(new byte[]{9}),
                Map.of(
                        alpha, new ActionKeys.DependencyKey(null, Digest.of(new byte[]{5}), false),
                        beta, new ActionKeys.DependencyKey(null, Digest.of(new byte[]{6}), false)), directory);

        assertThat(new UnitIndex(currentSettings, currentKeys).reasons(job, current, Cancellation.NONE))
                .containsExactly(
                        new RebuildReason.CompilerChanged(),
                        new RebuildReason.OptionChanged("--werror"),
                        new RebuildReason.SourceChanged(),
                        new RebuildReason.DependencyInterfaceChanged(alpha),
                        new RebuildReason.DependencyInterfaceChanged(beta));
    }

    @Test
    @DisplayName("distinguishes previous failure from unexplained missing action data")
    void distinguishesFailureAndNoEntry(@NotNull @TempDir final Path directory) throws IOException {
        final UnitId main = new UnitId("src", "main.calc");
        final Job.Compile job = job(main);
        final Digest source = Digest.of(new byte[]{3});
        final BuildCache failedCache = BuildCache.inMemory(0L);
        final BuildSettings<Void> failedSettings = settings(
                directory, failedCache, OptionSet.standard().defaults(), IMPLEMENTATION_ONE);
        final ActionKeys failedKeys = new ActionKeys(failedSettings);
        final ActionKeys.CompileKey failedKey = compileKey(
                failedKeys, job, main, source, Map.of(), directory);
        final UnitIndex failed = new UnitIndex(failedSettings, failedKeys);
        failed.put(job, failedKey, true);

        final BuildCache successfulCache = BuildCache.inMemory(0L);
        final BuildSettings<Void> successfulSettings = settings(
                directory, successfulCache, OptionSet.standard().defaults(), IMPLEMENTATION_ONE);
        final ActionKeys successfulKeys = new ActionKeys(successfulSettings);
        final ActionKeys.CompileKey successfulKey = compileKey(
                successfulKeys, job, main, source, Map.of(), directory);
        final UnitIndex successful = new UnitIndex(successfulSettings, successfulKeys);
        successful.put(job, successfulKey, false);

        assertAll(
                () -> assertThat(failed.reasons(job, failedKey, Cancellation.NONE))
                        .containsExactly(new RebuildReason.PreviousFailure()),
                () -> assertThat(successful.reasons(job, successfulKey, Cancellation.NONE))
                        .containsExactly(new RebuildReason.NoEntry()));
    }

    @Test
    @DisplayName("degrades malformed or structurally invalid records to no entry")
    void degradesMalformedRecords(@NotNull @TempDir final Path directory) throws IOException {
        final BuildCache cache = BuildCache.inMemory(0L);
        final BuildSettings<Void> settings = settings(
                directory, cache, OptionSet.standard().defaults(), IMPLEMENTATION_ONE);
        final ActionKeys keys = new ActionKeys(settings);
        final UnitId main = new UnitId("src", "main.calc");
        final Job.Compile job = job(main);
        final ActionKeys.CompileKey key = compileKey(
                keys, job, main, Digest.of(new byte[]{3}), Map.of(), directory);
        final byte[] malformed = "{}".getBytes(StandardCharsets.UTF_8);
        final Digest digest = Digest.of(malformed);
        cache.put(indexKey(job), CacheWrite.of(
                CacheEntry.builder().diagnosticsDigest(digest).build(), Map.of(digest, malformed)));

        assertThat(new UnitIndex(settings, keys).reasons(job, key, Cancellation.NONE))
                .containsExactly(new RebuildReason.NoEntry());
    }

    /**
     * Creates test settings.
     *
     * @param directory working directory
     * @param cache cache
     * @param options parsed options
     * @param implementation compiler identity
     * @return settings
     */
    @NotNull
    private static BuildSettings<Void> settings(@NotNull final Path directory,
            @NotNull final BuildCache cache,
            @NotNull final ParsedOptions options,
            @NotNull final Digest implementation) {
        return BuildSettings.<Void>builder(
                        _ -> UnitResult.none(), options, directory,
                        KeySalt.of("test-framework", "test-language", "1", implementation))
                .cache(cache)
                .build();
    }

    /**
     * Creates one compile job.
     *
     * @param unit member
     * @return job
     */
    @NotNull
    private static Job.Compile job(@NotNull final UnitId unit) {
        return new Job.Compile("compile:" + unit.toWire(), List.of(unit), List.of());
    }

    /**
     * Creates compile-key parts from fixture data.
     *
     * @param keys action-key factory
     * @param job compile job
     * @param unit member id
     * @param source source digest
     * @param dependencies dependency key parts
     * @param directory fixture directory
     * @return compile key
     */
    @NotNull
    private static ActionKeys.CompileKey compileKey(@NotNull final ActionKeys keys,
            @NotNull final Job.Compile job,
            @NotNull final UnitId unit,
            @NotNull final Digest source,
            @NotNull final Map<UnitId, ActionKeys.DependencyKey> dependencies,
            @NotNull final Path directory) {
        final LoadedUnit loaded = new LoadedUnit(new ScannedUnit(unit, directory.resolve("main.calc")));
        loaded.loaded(SourceUnit.standalone(SourceText.of("main.calc", "main")), source);
        return keys.compile(job, Map.of(unit, loaded), dependencies);
    }

    /**
     * Reconstructs the advisory index key.
     *
     * @param job compile job
     * @return index key
     */
    @NotNull
    private static ActionKey indexKey(@NotNull final Job.Compile job) {
        return KeyWriter.start("aether-nodes/unit-index/v1")
                .put("compiler.language", "test-language")
                .put("group", job.group().getFirst().toWire())
                .finish();
    }
}
