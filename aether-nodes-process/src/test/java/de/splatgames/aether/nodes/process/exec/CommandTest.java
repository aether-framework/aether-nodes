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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable command construction, copies, defaults, and redaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommandTest {

    @Test
    @DisplayName("factories copy arguments and install safe defaults")
    void copiesArgumentsAndUsesDefaults() {
        final List<String> source = new ArrayList<>(List.of("a", "b"));
        final Command command = Command.of("tool", source);
        source.set(0, "changed");
        assertAll(
                () -> assertThat(command.program()).isEqualTo("tool"),
                () -> assertThat(command.arguments()).containsExactly("a", "b"),
                () -> assertThat(command.directory()).isNull(),
                () -> assertThat(command.environment()).isEqualTo(ProcessEnvironment.minimal()),
                () -> assertThat(command.stdin()).isSameAs(Stdin.empty()),
                () -> assertThat(command.searchPath()).isNull(),
                () -> assertThat(command.windowsShellScriptAllowed()).isFalse(),
                () -> assertThatThrownBy(() -> command.arguments().add("x"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("withers copy search paths and preserve independent commands")
    void withersAreImmutable() {
        final List<Path> path = new ArrayList<>(List.of(Path.of("/a")));
        final Command original = Command.of("tool", "x");
        final Command changed = original
                .withDirectory(Path.of("work"))
                .withEnvironment(ProcessEnvironment.empty())
                .withStdin(Stdin.utf8("input"))
                .withSearchPath(path);
        path.set(0, Path.of("/changed"));
        assertAll(
                () -> assertThat(original.directory()).isNull(),
                () -> assertThat(changed.directory()).isEqualTo(Path.of("work")),
                () -> assertThat(changed.environment()).isEqualTo(ProcessEnvironment.empty()),
                () -> assertThat(changed.searchPath()).containsExactly(Path.of("/a")));
    }

    @Test
    @DisplayName("Windows shell-script permission is immutable and survives every command copy")
    void preservesWindowsShellScriptPermission() {
        final Command configured = Command.of("tool", "secret")
                .withDirectory(Path.of("work"))
                .withEnvironment(ProcessEnvironment.empty())
                .withStdin(Stdin.utf8("input"))
                .withSearchPath(List.of(Path.of("/tools")))
                .withRedactedArgument(0);
        final Command allowed = configured.allowWindowsShellScript();
        final List<Command> copies = List.of(
                allowed.withDirectory(Path.of("other")),
                allowed.withEnvironment(ProcessEnvironment.minimal()),
                allowed.withStdin(Stdin.empty()),
                allowed.withSearchPath(List.of(Path.of("/other"))),
                allowed.withRedactedArgument(0));
        assertAll(
                () -> assertThat(configured.windowsShellScriptAllowed()).isFalse(),
                () -> assertThat(allowed).isNotSameAs(configured),
                () -> assertThat(allowed.windowsShellScriptAllowed()).isTrue(),
                () -> assertThat(allowed.program()).isEqualTo(configured.program()),
                () -> assertThat(allowed.arguments()).isEqualTo(configured.arguments()),
                () -> assertThat(allowed.directory()).isEqualTo(configured.directory()),
                () -> assertThat(allowed.environment()).isEqualTo(configured.environment()),
                () -> assertThat(allowed.stdin()).isEqualTo(configured.stdin()),
                () -> assertThat(allowed.searchPath()).isEqualTo(configured.searchPath()),
                () -> assertThat(allowed.isRedacted(0)).isTrue(),
                () -> assertThat(copies).allMatch(Command::windowsShellScriptAllowed));
    }

    @Test
    @DisplayName("redacted arguments never appear in command text")
    void redactsArguments() {
        final Command command = Command.of("tool", "--token", "s3cret").withRedactedArgument(1);
        assertAll(
                () -> assertThat(command.isRedacted(1)).isTrue(),
                () -> assertThat(command.isRedacted(0)).isFalse(),
                () -> assertThat(command.toString()).isEqualTo("Command[tool --token <redacted>]")
                        .doesNotContain("s3cret"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> command.withRedactedArgument(2)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> command.isRedacted(-1)));
    }

    @Test
    @DisplayName("program and argument grammar violations identify positions without values")
    void rejectsInvalidProgramAndArguments() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Command.of(""))
                        .withMessageContaining("program"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Command.of("x", "a\0b"))
                        .withMessageContaining("argument 0")
                        .withMessageNotContaining("a\0b"),
                () -> assertThatNullPointerException().isThrownBy(() -> Command.of(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Command.of("x", (String[]) null))
                        .withMessage("arguments"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Command.of("x", List.of("a")).withDirectory(null))
                        .withMessage("directory"));
    }

    @Test
    @DisplayName("command text is bounded to 1024 characters with a trailing ellipsis")
    void boundsDebugText() {
        final Command longArgument = Command.of("tool", "x".repeat(2_000));
        final Command longProgram = Command.of("x".repeat(2_000));
        assertAll(
                () -> assertThat(longArgument.toString()).hasSize(1_024).endsWith("..."),
                () -> assertThat(longProgram.toString()).hasSize(1_024).endsWith("..."));
    }
}
