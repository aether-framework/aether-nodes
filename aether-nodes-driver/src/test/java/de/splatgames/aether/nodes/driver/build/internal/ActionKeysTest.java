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

import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cache.Digest;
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

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies canonical compile action keys and explanatory option fingerprints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ActionKeysTest {

    /**
     * Compiler implementation digest.
     */
    @NotNull
    private static final Digest IMPLEMENTATION = Digest.of(new byte[]{9});

    /**
     * Additional language key material.
     */
    @NotNull
    private static final Digest MATERIAL = Digest.of(new byte[]{8});

    @Test
    @DisplayName("describes every compile-key field in canonical order")
    void describesCompileKey(@NotNull @TempDir final Path directory) {
        final UnitId main = new UnitId("src", "main.calc");
        final UnitId alpha = new UnitId("src", "alpha.calc");
        final UnitId beta = new UnitId("src", "beta.calc");
        final UnitId failed = new UnitId("src", "failed.calc");
        final Digest source = Digest.of(new byte[]{1});
        final Digest alphaInterface = Digest.of(new byte[]{2});
        final Digest alphaOutputs = Digest.of(new byte[]{3});
        final Digest betaOutputs = Digest.of(new byte[]{4});
        final Digest failedOutputs = Digest.of(new byte[]{5});
        final ActionKeys keys = new ActionKeys(settings(directory, 3));
        final ActionKeys.CompileKey key = keys.compile(
                new Job.Compile("compile:src:main.calc", List.of(main), List.of()),
                Map.of(main, loaded(main, directory.resolve("absolute/source/main.calc"), source)),
                Map.of(
                        alpha, new ActionKeys.DependencyKey(alphaInterface, alphaOutputs, false),
                        beta, new ActionKeys.DependencyKey(null, betaOutputs, false),
                        failed, new ActionKeys.DependencyKey(null, failedOutputs, true)));

        assertThat(key.description()).containsExactly(
                "domain = \"aether-nodes/compile/v1\"",
                "\"format\" = 1",
                "\"framework\" = \"test-framework\"",
                "\"compiler.language\" = \"test-language\"",
                "\"compiler.version\" = \"1\"",
                "\"compiler.implementation\" = sha256:" + IMPLEMENTATION.toHex(),
                "\"key-material\" = sha256:" + MATERIAL.toHex(),
                "\"options\" = sha256:" + keys.optionsDigest().toHex(),
                "\"interface.format\" = 0",
                "\"job\" = \"compile\"",
                "\"unit\" = \"src:main.calc\"",
                "\"source\" = sha256:" + source.toHex(),
                "\"dependency\" = \"src:alpha.calc\"",
                "\"dependency.interface\" = sha256:" + alphaInterface.toHex(),
                "\"dependency\" = \"src:beta.calc\"",
                "\"dependency.outputs\" = sha256:" + betaOutputs.toHex(),
                "\"dependency\" = \"src:failed.calc\"",
                "\"dependency.failed\" = 1");
    }

    @Test
    @DisplayName("ignores absolute paths and worker-count settings")
    void ignoresPathAndWorkerCount(@NotNull @TempDir final Path directory) {
        final UnitId unit = new UnitId("src", "main.calc");
        final Digest source = Digest.of(new byte[]{1, 2, 3});
        final Job.Compile job = new Job.Compile("compile:src:main.calc", List.of(unit), List.of());
        final ActionKeys one = new ActionKeys(settings(directory.resolve("one"), 1));
        final ActionKeys eight = new ActionKeys(settings(directory.resolve("two"), 8));

        final ActionKeys.CompileKey first = one.compile(job,
                Map.of(unit, loaded(unit, directory.resolve("one/main.calc"), source)), Map.of());
        final ActionKeys.CompileKey second = eight.compile(job,
                Map.of(unit, loaded(unit, directory.resolve("unrelated/place/main.calc"), source)), Map.of());

        assertAll(
                () -> assertThat(second.key()).isEqualTo(first.key()),
                () -> assertThat(second.description()).isEqualTo(first.description()),
                () -> assertThat(String.join("\n", first.description()))
                        .doesNotContain(directory.toAbsolutePath().toString()),
                () -> assertThat(one.optionDigests()).isEqualTo(eight.optionDigests()));
    }

    @Test
    @DisplayName("groups literal tracked option names without interpreting punctuation")
    void fingerprintsLiteralOptionNames(@NotNull @TempDir final Path directory) {
        final OptionSet options = OptionSet.standard();
        final ParsedOptions parsed = options.parse(
                List.of("--werror"), Map.of(), directory, null).options();
        final BuildSettings<Void> settings = BuildSettings.<Void>builder(
                        _ -> UnitResult.none(), parsed, directory,
                        new KeySalt("test-framework", "test-language", "1", IMPLEMENTATION, MATERIAL, List.of()))
                .build();
        final ActionKeys keys = new ActionKeys(settings);

        assertAll(
                () -> assertThat(keys.optionsDescription()).anyMatch(
                        line -> line.startsWith("\"option --werror\"")),
                () -> assertThat(keys.optionDigests()).containsKey("--werror")
                        .doesNotContainKey("--werror value"));
    }

    /**
     * Creates settings whose worker count must not affect action keys.
     *
     * @param directory working directory
     * @param jobs worker count
     * @return settings
     */
    @NotNull
    private static BuildSettings<Void> settings(@NotNull final Path directory, final int jobs) {
        return BuildSettings.<Void>builder(
                        _ -> UnitResult.none(), OptionSet.standard().defaults(), directory,
                        new KeySalt("test-framework", "test-language", "1", IMPLEMENTATION, MATERIAL, List.of()))
                .jobs(jobs)
                .build();
    }

    /**
     * Creates loaded state with a caller-selected physical path and logical source digest.
     *
     * @param id unit identity
     * @param path physical path
     * @param digest source digest
     * @return loaded state
     */
    @NotNull
    private static LoadedUnit loaded(@NotNull final UnitId id,
            @NotNull final Path path,
            @NotNull final Digest digest) {
        final LoadedUnit loaded = new LoadedUnit(new ScannedUnit(id, path.toAbsolutePath()));
        loaded.loaded(SourceUnit.standalone(SourceText.of(id.toWire(), "source")), digest);
        return loaded;
    }
}
