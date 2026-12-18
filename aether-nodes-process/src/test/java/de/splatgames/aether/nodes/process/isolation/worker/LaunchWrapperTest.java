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

package de.splatgames.aether.nodes.process.isolation.worker;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies identity and prefix launch-wrapper factories.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LaunchWrapperTest {

    @Test
    @DisplayName("none returns the exact command list from one shared wrapper")
    void identityWrapperReturnsSameList() {
        final List<String> command = List.of("java", "@file");
        assertAll(
                () -> assertThat(LaunchWrapper.none()).isSameAs(LaunchWrapper.none()),
                () -> assertThat(LaunchWrapper.none().wrap(command)).isSameAs(command));
    }

    @Test
    @DisplayName("command resolves an executable and prefixes fixed arguments")
    void prefixesResolvedProgram() {
        final Path java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")
                        ? "java.exe" : "java").toAbsolutePath().normalize();
        final LaunchWrapper wrapper = LaunchWrapper.command(java.toString(), "--x");
        assertThat(wrapper.wrap(List.of("java", "@f")))
                .containsExactly(java.toString(), "--x", "java", "@f");
    }

    @Test
    @DisplayName("command retains an unresolved program for launch-time failure")
    void retainsUnresolvedProgram() {
        final LaunchWrapper wrapper = LaunchWrapper.command("aether-missing-wrapper-7901", "--x");
        assertThat(wrapper.wrap(List.of("java", "@f")))
                .containsExactly("aether-missing-wrapper-7901", "--x", "java", "@f");
    }

    @Test
    @DisplayName("command validates its program and fixed arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesFactoryArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> LaunchWrapper.command(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LaunchWrapper.command("tool", (String[]) null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LaunchWrapper.command("tool", "ok", null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> LaunchWrapper.command("")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> LaunchWrapper.command("a\0b")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LaunchWrapper.command("tool", "a\0b")));
    }

    @Test
    @DisplayName("command toString identifies only the program and fixed argument count")
    void rendersBoundedText() {
        final LaunchWrapper wrapper = LaunchWrapper.command(
                "bwrap-unresolvable", "a", "b", "c", "d", "e", "f");
        assertThat(wrapper.toString()).isEqualTo("LaunchWrapper[bwrap-unresolvable + 6 arguments]");
    }
}
