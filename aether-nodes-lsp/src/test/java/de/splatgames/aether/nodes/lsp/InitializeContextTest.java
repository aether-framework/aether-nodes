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
package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests immutable initialization-hook context values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InitializeContextTest {

    @Test
    @DisplayName("required context components reject null values")
    void rejectsNullRequiredComponents() {
        assertThatNullPointerException()
                .isThrownBy(() -> new InitializeContext(null, null, ClientCapabilities.empty(), null, null))
                .withMessage("workspaceRoots");
        assertThatNullPointerException()
                .isThrownBy(() -> new InitializeContext(null, List.of(), null, null, null))
                .withMessage("client");
        final List<String> roots = new ArrayList<>();
        roots.add(null);
        assertThatNullPointerException()
                .isThrownBy(() -> new InitializeContext(null, roots, ClientCapabilities.empty(), null, null));
    }

    @Test
    @DisplayName("workspace roots are copied in client order")
    void copiesWorkspaceRoots() {
        final List<String> roots = new ArrayList<>(List.of("file:///a", "file:///b"));
        final InitializeContext context = new InitializeContext(
                JsonObject.empty(), roots, ClientCapabilities.empty(), "client", "1");

        roots.clear();

        assertThat(context.workspaceRoots()).containsExactly("file:///a", "file:///b");
        assertThat(context.workspaceRoots()).isUnmodifiable();
    }

    @Test
    @DisplayName("absent, JSON null and boolean options remain distinct and hash apart")
    void distinguishesInitializationOptions() {
        final InitializeContext absent = context(null);
        final InitializeContext jsonNull = context(JsonNull.INSTANCE);
        final InitializeContext bool = context(JsonBoolean.TRUE);

        assertThat(absent).isNotEqualTo(jsonNull).isNotEqualTo(bool);
        assertThat(jsonNull).isNotEqualTo(bool);
        assertThat(List.of(absent.hashCode(), jsonNull.hashCode(), bool.hashCode()))
                .doesNotHaveDuplicates();
        assertThat(jsonNull.hashCode()).isEqualTo(725214245);
    }

    @Test
    @DisplayName("descriptions bound document-sized option and root text")
    void boundsDescription() {
        final String large = "x".repeat(1_048_576);
        final InitializeContext context = new InitializeContext(
                new JsonString(large), List.of(large), ClientCapabilities.empty(), large, large);

        assertThat(context.toString()).hasSizeLessThan(1_000)
                .startsWith("InitializeContext[initializationOptions=");
    }

    /**
     * Creates a context varying only its raw initialization options.
     *
     * @param options optional raw value
     * @return immutable context
     */
    @NotNull
    private static InitializeContext context(@Nullable final JsonValue options) {
        return new InitializeContext(options, List.of("file:///root"), ClientCapabilities.empty(), "client", "1");
    }
}
