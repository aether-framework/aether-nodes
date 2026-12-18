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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies canonical AOT key composition, class-path shapes, content changes, and memo bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AotKeysTest {

    /**
     * Fixed synthetic modules-image timestamp.
     */
    private static final long MODULES_TIME_MILLIS = 1_700_000_000_000L;

    /**
     * Path-independent canonical text used to pin the UTF-8 SHA-256 key encoding.
     */
    @NotNull
    private static final String PINNED_CANONICAL_TEXT = """
            aether-nodes-aot 1
            home 4:/jdk
            release 8315edc215279e45abf980b8ef5804d13ed7b6df6b7ac0ae5f7bd653beaeb2e6
            modules 3 1700000000000
            arg 3:-cp
            arg 11:/worker.jar
            arg 13:-Xmx268435456
            arg 27:-XX:+ExitOnOutOfMemoryError
            arg 28:-XX:+DisplayVMOutputToStderr
            arg 29:-XX:MaxMetaspaceSize=67108864
            arg 32:-XX:MaxDirectMemorySize=16777216
            arg 34:-XX:ReservedCodeCacheSize=67108864
            arg 26:-XX:ActiveProcessorCount=1
            arg 6:-Xss1m
            arg 16:-XX:-UsePerfData
            arg 26:-XX:-CreateCoredumpOnCrash
            arg 13:-Xlog:disable
            arg 24:-Xlog:all=warning:stderr
            arg 21:-Dfile.encoding=UTF-8
            arg 23:-Dstdout.encoding=UTF-8
            arg 23:-Dstderr.encoding=UTF-8
            arg 24:-Djava.awt.headless=true
            arg 62:de.splatgames.aether.nodes.process.isolation.worker.WorkerMain
            arg 21:--eval-stack=67108864
            arg 20:--max-frame=16777216
            entry 11:/worker.jar jar 3 039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81
            """;

    /**
     * Temporary synthetic Java home and class-path entries.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @DisplayName("canonical text has the exact length-prefixed launch and entry order")
    void buildsCanonicalText() throws Exception {
        final Path home = javaHome();
        final Path entry = this.temporaryDirectory.resolve("worker.jar").toAbsolutePath().normalize();
        Files.write(entry, new byte[]{1, 2, 3});
        final WorkerSpec spec = spec(home, List.of(entry));
        final String homeText = home.toString();
        final String entryText = entry.toString();
        final String expected = "aether-nodes-aot 1\n"
                + "home " + homeText.length() + ':' + homeText + "\n"
                + "release 8315edc215279e45abf980b8ef5804d13ed7b6df6b7ac0ae5f7bd653beaeb2e6\n"
                + "modules 3 " + MODULES_TIME_MILLIS + "\n"
                + argument("-cp")
                + argument(entryText)
                + argument("-Xmx268435456")
                + argument("-XX:+ExitOnOutOfMemoryError")
                + argument("-XX:+DisplayVMOutputToStderr")
                + argument("-XX:MaxMetaspaceSize=67108864")
                + argument("-XX:MaxDirectMemorySize=16777216")
                + argument("-XX:ReservedCodeCacheSize=67108864")
                + argument("-XX:ActiveProcessorCount=1")
                + argument("-Xss1m")
                + argument("-XX:-UsePerfData")
                + argument("-XX:-CreateCoredumpOnCrash")
                + argument("-Xlog:disable")
                + argument("-Xlog:all=warning:stderr")
                + argument("-Dfile.encoding=UTF-8")
                + argument("-Dstdout.encoding=UTF-8")
                + argument("-Dstderr.encoding=UTF-8")
                + argument("-Djava.awt.headless=true")
                + argument(WorkerMain.class.getName())
                + argument("--eval-stack=67108864")
                + argument("--max-frame=16777216")
                + "entry " + entryText.length() + ':' + entryText
                + " jar 3 039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81\n";
        final AotKeys keys = new AotKeys();
        final AotKeys.Result result = keys.key(spec);

        assertAll(
                () -> assertThat(keys.canonicalText(spec)).isEqualTo(expected),
                () -> assertThat(result).isInstanceOf(AotKeys.Key.class),
                () -> assertThat(((AotKeys.Key) result).hex()).matches("[0-9a-f]{64}"));
    }

    @Test
    @DisplayName("canonical text hashes as the pinned UTF-8 lowercase SHA-256 key")
    void hashesCanonicalText() {
        assertThat(AotKeys.canonicalHash(PINNED_CANONICAL_TEXT))
                .isEqualTo("f6a2b4f4da86440c33c3b096eee0e551426b2667f19a3889a3fe43ad8ae9cbaf");
    }

    @Test
    @DisplayName("jar content and command order change the key while a timestamp-only rewrite does not")
    void keysContentAndOrderedCommand() throws Exception {
        final Path home = javaHome();
        final Path first = this.temporaryDirectory.resolve("first.jar");
        final Path second = this.temporaryDirectory.resolve("second.jar");
        Files.write(first, new byte[]{1, 2, 3});
        Files.write(second, new byte[]{4, 5});
        final AotKeys keys = new AotKeys();
        final String original = key(keys, spec(home, List.of(first, second)));
        final String reordered = key(keys, spec(home, List.of(second, first)));
        final String differentFlag = key(keys, WorkerSpec.java()
                .classPath(ClassPath.of(List.of(first, second)))
                .javaHome(home)
                .jvmFlags("-XX:+UseCompactObjectHeaders")
                .build());
        final FileTime originalTime = Files.getLastModifiedTime(first);
        Files.write(first, new byte[]{9, 8, 7, 6});
        Files.setLastModifiedTime(first, FileTime.fromMillis(originalTime.toMillis() + 2_000L));
        final String rebuilt = key(keys, spec(home, List.of(first, second)));
        Files.write(first, new byte[]{9, 8, 7, 6});
        Files.setLastModifiedTime(first, FileTime.fromMillis(originalTime.toMillis() + 4_000L));
        final String timestampOnly = key(keys, spec(home, List.of(first, second)));

        assertAll(
                () -> assertThat(reordered).isNotEqualTo(original),
                () -> assertThat(differentFlag).isNotEqualTo(original),
                () -> assertThat(rebuilt).isNotEqualTo(original),
                () -> assertThat(timestampOnly).isEqualTo(rebuilt));
    }

    @Test
    @DisplayName("missing and empty entries are keyed while a directory with content is unusable")
    void classifiesEntryShapes() throws Exception {
        final Path home = javaHome();
        final Path missing = this.temporaryDirectory.resolve("missing.jar");
        final Path empty = this.temporaryDirectory.resolve("empty");
        final Path nonEmpty = this.temporaryDirectory.resolve("classes");
        Files.createDirectories(empty);
        Files.createDirectories(nonEmpty);
        Files.write(nonEmpty.resolve("C.class"), new byte[]{1});
        final AotKeys keys = new AotKeys();
        final String canonical = keys.canonicalText(spec(home, List.of(missing, empty)));
        final AotKeys.Result unusable = keys.key(spec(home, List.of(nonEmpty)));

        assertAll(
                () -> assertThat(canonical).contains(
                        "entry " + missing.toAbsolutePath().normalize().toString().length() + ':'
                                + missing.toAbsolutePath().normalize() + " missing 0 -\n"),
                () -> assertThat(canonical).contains(
                        "entry " + empty.toAbsolutePath().normalize().toString().length() + ':'
                                + empty.toAbsolutePath().normalize() + " empty 0 -\n"),
                () -> assertThat(unusable).isEqualTo(new AotKeys.Unusable(
                        "class path entry " + nonEmpty.toAbsolutePath().normalize()
                                + " is a directory with content; "
                                + "the JVM stores classes in an AOT cache only from jar files")));
    }

    @Test
    @DisplayName("a memoized jar is reused while a fresh unreadable jar is rejected")
    void reusesUnchangedJarDigest() throws Exception {
        final Path home = javaHome();
        final Path entry = this.temporaryDirectory.resolve("memo.jar");
        Files.write(entry, new byte[]{1, 2, 3});
        final AotKeys keys = new AotKeys();
        final WorkerSpec spec = spec(home, List.of(entry));
        final String first = key(keys, spec);
        final Set<PosixFilePermission> original;
        try {
            original = Files.getPosixFilePermissions(entry);
            Files.setPosixFilePermissions(entry, Set.of());
        } catch (final UnsupportedOperationException exception) {
            Assumptions.abort("POSIX permissions are unavailable");
            return;
        }
        try {
            Assumptions.assumeFalse(Files.isReadable(entry), "the current user can still read mode 000 files");
            final AotKeys.Result unreadable = new AotKeys().key(spec);
            assertAll(
                    () -> assertThat(key(keys, spec)).isEqualTo(first),
                    () -> assertThat(unreadable).isInstanceOfSatisfying(
                            AotKeys.Unusable.class,
                            failure -> assertThat(failure.detail()).startsWith(
                                    "cannot read " + entry.toAbsolutePath().normalize() + ':')));
        } finally {
            Files.setPosixFilePermissions(entry, original);
        }
    }

    @Test
    @DisplayName("the digest memo retains at most 4096 entries")
    void boundsDigestMemo() throws Exception {
        final Path home = javaHome();
        final Path entries = this.temporaryDirectory.resolve("entries");
        Files.createDirectories(entries);
        final AotKeys keys = new AotKeys();
        for (int index = 0; index < 4_097; index++) {
            final Path entry = entries.resolve("entry-" + index + ".jar");
            Files.write(entry, new byte[]{(byte) index});
            assertThat(keys.key(spec(home, List.of(entry)))).isInstanceOf(AotKeys.Key.class);
        }

        assertThat(keys.memoSize()).isEqualTo(4_096);
    }

    /**
     * Creates the fixed synthetic Java-home files used by canonical-key tests.
     *
     * @return normalized synthetic Java home
     * @throws Exception if the fixture cannot be created
     */
    @NotNull
    private Path javaHome() throws Exception {
        final Path home = this.temporaryDirectory.resolve("jdk").toAbsolutePath().normalize();
        final Path modules = home.resolve("lib").resolve("modules");
        Files.createDirectories(modules.getParent());
        Files.writeString(home.resolve("release"), "JAVA_VERSION=\"25\"\n");
        Files.write(modules, new byte[]{7, 8, 9});
        Files.setLastModifiedTime(modules, FileTime.fromMillis(MODULES_TIME_MILLIS));
        return home;
    }

    /**
     * Creates a worker spec over a synthetic Java home and ordered class path.
     *
     * @param home synthetic Java home
     * @param entries ordered class-path entries
     * @return immutable worker spec
     */
    @NotNull
    private static WorkerSpec spec(@NotNull final Path home, @NotNull final List<Path> entries) {
        return WorkerSpec.java().classPath(ClassPath.of(entries)).javaHome(home).build();
    }

    /**
     * Extracts one successful key from the result sum.
     *
     * @param keys key calculator
     * @param spec worker specification
     * @return lowercase key
     */
    @NotNull
    private static String key(@NotNull final AotKeys keys, @NotNull final WorkerSpec spec) {
        return ((AotKeys.Key) keys.key(spec)).hex();
    }

    /**
     * Encodes one expected command argument in canonical text.
     *
     * @param value exact argument
     * @return canonical argument line
     */
    @NotNull
    private static String argument(@NotNull final String value) {
        return "arg " + value.length() + ':' + value + '\n';
    }
}
