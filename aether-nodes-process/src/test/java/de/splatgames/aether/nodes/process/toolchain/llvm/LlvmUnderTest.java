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

package de.splatgames.aether.nodes.process.toolchain.llvm;

import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolchainProbe;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.params.provider.Arguments;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Selects real clang installations for local testing and the LLVM-major CI matrix.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LlvmUnderTest {

    /**
     * Grammar of an explicitly requested LLVM matrix major.
     */
    @NotNull
    private static final Pattern MAJOR = Pattern.compile("[0-9]{1,3}");

    /**
     * Installations discovered once per executable so real-tool tests stay inside their process budget.
     */
    @NotNull
    private static final Map<Path, ToolInstallation> INSTALLATIONS = new ConcurrentHashMap<>();

    /**
     * Prevents construction of the test utility.
     */
    private LlvmUnderTest() {
    }

    /**
     * Returns real clang paths selected by the optional {@code aether.llvm.major} property.
     *
     * <p>An explicitly requested major must name an executable installation and is never skipped. Without the property,
     * executable versioned clang paths throughout the tested window are returned in ascending order.
     *
     * @return immutable selected executable paths, possibly empty only without an explicit property
     * @throws AssertionError if the property is malformed or its requested clang is not executable
     */
    @NotNull
    public static List<Path> clangs() {
        final String requested = System.getProperty("aether.llvm.major");
        if (requested != null) {
            assertTrue(MAJOR.matcher(requested).matches(),
                    "aether.llvm.major must contain one to three decimal digits: " + requested);
            final Path clang = Path.of("/usr/lib/llvm-" + requested + "/bin/clang");
            assertTrue(Files.isExecutable(clang),
                    "LLVM " + requested + " was requested through aether.llvm.major but " + clang
                            + " is not executable");
            return List.of(clang);
        }
        final LlvmWindow window = LlvmWindow.supported();
        final List<Path> found = new ArrayList<>();
        for (int major = window.minimumMajor(); major <= window.maximumTestedMajor(); major++) {
            final Path clang = Path.of("/usr/lib/llvm-" + major + "/bin/clang");
            if (Files.isExecutable(clang)) {
                found.add(clang);
            }
        }
        return List.copyOf(found);
    }

    /**
     * Supplies one argument per selected clang or one null argument that a test can skip.
     *
     * @return non-empty parameterized-test argument stream
     */
    @NotNull
    public static Stream<Arguments> clangArguments() {
        final List<Path> clangs = clangs();
        if (clangs.isEmpty()) {
            return Stream.of(Arguments.of((Object) null));
        }
        return clangs.stream().map(Arguments::of);
    }

    /**
     * Discovers one exact clang path and all applicable features.
     *
     * @param clang executable clang path
     * @return non-null immutable installation
     * @throws AssertionError if probing does not accept the executable as clang
     */
    @NotNull
    public static ToolInstallation install(@NotNull final Path clang) {
        final Path executable = clang.toAbsolutePath().normalize();
        final ToolInstallation installation = INSTALLATIONS.computeIfAbsent(executable, LlvmUnderTest::discover);
        assertNotNull(installation, "configured clang was not accepted: " + executable);
        return installation;
    }

    /**
     * Discovers one installation for the process-wide fixture cache.
     *
     * @param clang normalized executable path
     * @return accepted installation, or {@code null} when discovery rejects the path
     */
    @Nullable
    private static ToolInstallation discover(@NotNull final Path clang) {
        return ToolchainProbe.system()
                .withConfigured(ToolKind.CLANG, clang)
                .find(ToolKind.CLANG);
    }
}
