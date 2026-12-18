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

package de.splatgames.aether.nodes.process.exec;

import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered child-environment policies under POSIX and Windows name rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProcessEnvironmentTest {

    @Test
    @DisplayName("POSIX minimal, inherit, and pass-through policies apply edits in order")
    void resolvesPosixPolicies() {
        final Map<String, String> parent = Map.of(
                "PATH", "/p",
                "HOME", "/h",
                "SECRET", "s",
                "JAVA_TOOL_OPTIONS", "-Xmx1g");
        final SortedMap<String, String> minimal = ProcessEnvironment.minimal().resolve(parent, OsFamily.LINUX);
        final SortedMap<String, String> inherited = ProcessEnvironment.inherit()
                .without("JAVA_TOOL_OPTIONS")
                .resolve(parent, OsFamily.LINUX);
        final SortedMap<String, String> passed = ProcessEnvironment.empty()
                .passThrough("HOME", "MISSING")
                .resolve(parent, OsFamily.LINUX);
        assertAll(
                () -> assertThat(minimal).containsExactly(
                        Map.entry("HOME", "/h"),
                        Map.entry("LANG", "C"),
                        Map.entry("LC_ALL", "C"),
                        Map.entry("PATH", "/p")),
                () -> assertThat(inherited).doesNotContainKey("JAVA_TOOL_OPTIONS"),
                () -> assertThat(passed).containsExactly(Map.entry("HOME", "/h")),
                () -> assertThat(ProcessEnvironment.empty().passThrough())
                        .isEqualTo(ProcessEnvironment.empty())
                        .isNotSameAs(ProcessEnvironment.empty()));
    }

    @Test
    @DisplayName("Windows matching is case-insensitive while the latest selected spelling is retained")
    void resolvesWindowsNames() {
        final Map<String, String> parent = Map.of(
                "Path", "C:\\w",
                "SystemRoot", "C:\\s",
                "PATHEXT", ".EXE");
        final SortedMap<String, String> minimal = ProcessEnvironment.minimal().resolve(parent, OsFamily.WINDOWS);
        final SortedMap<String, String> replaced = ProcessEnvironment.minimal()
                .with("path", "X")
                .resolve(parent, OsFamily.WINDOWS);
        final SortedMap<String, String> removed = ProcessEnvironment.minimal()
                .without("PATH")
                .resolve(parent, OsFamily.WINDOWS);
        assertAll(
                () -> assertThat(minimal).containsEntry("Path", "C:\\w")
                        .containsEntry("SystemRoot", "C:\\s")
                        .containsEntry("PATHEXT", ".EXE"),
                () -> assertThat(replaced.entrySet().stream()
                        .filter(entry -> entry.getKey().equalsIgnoreCase("path")))
                        .singleElement()
                        .isEqualTo(Map.entry("path", "X")),
                () -> assertThat(removed.keySet())
                        .noneMatch(name -> name.equalsIgnoreCase("path")));
    }

    @Test
    @DisplayName("invalid names, values, nulls, and null parent entries are rejected safely")
    void rejectsInvalidInput() {
        final Map<String, String> nullValue = new TreeMap<>();
        nullValue.put("A", null);
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ProcessEnvironment.minimal().with("", "x")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ProcessEnvironment.minimal().with("A=B", "x"))
                        .withMessageContaining("A=B"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ProcessEnvironment.minimal().with("A", "x\0y"))
                        .withMessageContaining("A")
                        .withMessageNotContaining("x\0y"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ProcessEnvironment.empty().passThrough((String[]) null))
                        .withMessage("names"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ProcessEnvironment.empty().passThrough("A", null))
                        .withMessageContaining("names"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ProcessEnvironment.empty().resolve(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ProcessEnvironment.empty().resolve(nullValue, OsFamily.LINUX)));
    }

    @Test
    @DisplayName("values participate in equality and hashing but never in debug text")
    void hasSafeValueSemantics() {
        final ProcessEnvironment first = ProcessEnvironment.minimal().with("TOKEN", "secret");
        final ProcessEnvironment second = ProcessEnvironment.minimal().with("TOKEN", "secret");
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 100; index++) {
            hashes.add(ProcessEnvironment.minimal().with("V", "value" + index).hashCode());
        }
        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first.toString())
                        .isEqualTo("ProcessEnvironment[minimal, set TOKEN]")
                        .doesNotContain("secret"),
                () -> assertThat(hashes).hasSizeGreaterThan(90));
    }

    @Test
    @DisplayName("seeded POSIX edit sequences equal a TreeMap reference model")
    void matchesReferenceModel() {
        final SplittableRandom random = new SplittableRandom(42);
        final String[] names = {"A", "a", "PATH", "Path"};
        final Map<String, String> parent = Map.of("A", "parent-a", "PATH", "parent-path");
        for (int iteration = 0; iteration < 500; iteration++) {
            final AtomicReference<ProcessEnvironment> environment =
                    new AtomicReference<>(ProcessEnvironment.empty());
            final TreeMap<String, String> model = new TreeMap<>();
            for (int edit = 0; edit < 12; edit++) {
                final String name = names[random.nextInt(names.length)];
                final int operation = random.nextInt(3);
                if (operation == 0) {
                    final String value = "v" + iteration + '-' + edit;
                    environment.set(environment.get().with(name, value));
                    model.put(name, value);
                } else if (operation == 1) {
                    environment.set(environment.get().without(name));
                    model.remove(name);
                } else {
                    environment.set(environment.get().passThrough(name));
                    if (parent.containsKey(name)) {
                        model.put(name, parent.get(name));
                    }
                }
            }
            assertThat(environment.get().resolve(parent, OsFamily.LINUX)).isEqualTo(model);
        }
    }
}
