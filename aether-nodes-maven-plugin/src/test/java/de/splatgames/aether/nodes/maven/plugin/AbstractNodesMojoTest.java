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

package de.splatgames.aether.nodes.maven.plugin;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Path;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies mojo setting snapshots, skip ordering, and concrete goal selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AbstractNodesMojoTest {

    @Test
    @DisplayName("settings copies values, drops injected null elements, and applies missing defaults")
    void snapshotsInjectedSettings() {
        final CompileMojo mojo = new CompileMojo();
        mojo.language = "";
        mojo.sourceDirectories = Arrays.asList(new File("src-one"), null, new File("src-two"));
        mojo.includes = Arrays.asList("**/*.calc", null);
        mojo.excludes = Arrays.asList(null, "skip/**");
        mojo.outputKind = null;
        mojo.outputDirectory = new File("generated");
        mojo.arguments = Arrays.asList("--x", null, "value");
        mojo.cacheDirectory = new File("cache");
        mojo.failOnWarning = true;
        mojo.outputTimestamp = "10";
        mojo.verbose = true;
        mojo.fork = true;
        mojo.forkHeap = "64m";

        final MojoSettings settings = mojo.settings();

        assertAll(
                () -> assertThat(settings.language()).isNull(),
                () -> assertThat(settings.sourceDirectories())
                        .containsExactly(Path.of("src-one"), Path.of("src-two")),
                () -> assertThat(settings.includes()).containsExactly("**/*.calc"),
                () -> assertThat(settings.excludes()).containsExactly("skip/**"),
                () -> assertThat(settings.outputKind()).isEqualTo(OutputKindParameter.SOURCES),
                () -> assertThat(settings.outputDirectory()).isEqualTo(Path.of("generated")),
                () -> assertThat(settings.arguments()).containsExactly("--x", "value"),
                () -> assertThat(settings.cacheDirectory()).isEqualTo(Path.of("cache")),
                () -> assertThat(settings.failOnWarning()).isTrue(),
                () -> assertThat(settings.outputTimestamp()).isEqualTo("10"),
                () -> assertThat(settings.verbose()).isTrue(),
                () -> assertThat(settings.fork()).isTrue(),
                () -> assertThat(settings.forkHeap()).isEqualTo("64m"),
                () -> assertThatThrownBy(() -> settings.arguments().add("later"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("a missing or empty fork heap uses the descriptor default")
    void defaultsMissingForkHeap() {
        final CompileMojo missing = new CompileMojo();
        final CompileMojo empty = new CompileMojo();
        empty.forkHeap = "";

        assertAll(
                () -> assertThat(missing.settings().forkHeap()).isEqualTo("512m"),
                () -> assertThat(empty.settings().forkHeap()).isEqualTo("512m"));
    }

    @Test
    @DisplayName("compile skip returns before reading the absent Maven project")
    void skipsCompileWithoutProject() throws Exception {
        final CompileMojo mojo = new CompileMojo();
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        mojo.setLog(log);
        mojo.skip = true;

        mojo.execute();

        assertThat(log.entries()).containsExactly("INFO|Skipping aether-nodes:compile");
    }

    @Test
    @DisplayName("maven.test.skip returns before reading the absent Maven project")
    void skipsTestCompileWithoutProject() throws Exception {
        final TestCompileMojo mojo = new TestCompileMojo();
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        mojo.setLog(log);
        mojo.testSkip = true;

        mojo.execute();

        assertThat(log.entries()).containsExactly("INFO|Skipping aether-nodes:test-compile");
    }

    @Test
    @DisplayName("concrete mojos select their matching goal kinds")
    void selectsGoalKinds() {
        assertAll(
                () -> assertThat(new CompileMojo().goal()).isEqualTo(MojoGoal.COMPILE),
                () -> assertThat(new TestCompileMojo().goal()).isEqualTo(MojoGoal.TEST_COMPILE));
    }
}
