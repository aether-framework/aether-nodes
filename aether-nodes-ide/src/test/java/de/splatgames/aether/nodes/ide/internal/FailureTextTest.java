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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies bounded provider-failure rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FailureTextTest {

    /**
     * Query definition used only to construct a legitimate failure frame.
     */
    private static final QueryDef<String, String> QUERY = QueryDef.of("failure-text", (context, key) -> key);

    @Test
    @DisplayName("renders ordinary failures as one line")
    void rendersOneLine() {
        final IllegalArgumentException failure = new IllegalArgumentException("first\r\nsecond\nthird\rfourth");

        assertThat(FailureText.of(failure))
                .isEqualTo("java.lang.IllegalArgumentException: first second third fourth");
        assertThat(FailureText.of(new IllegalStateException())).isEqualTo("java.lang.IllegalStateException");
        assertThatNullPointerException().isThrownBy(() -> FailureText.of(null)).withMessage("failure");
    }

    @Test
    @DisplayName("selects the deepest non-query cause")
    void unwrapsQueryFailures() {
        final IllegalStateException cause = new IllegalStateException("provider failed");
        final QueryFailedException inner = QueryFailedException.of(List.of(frame("inner")), cause);
        final QueryFailedException outer = QueryFailedException.of(List.of(frame("outer")), inner);

        assertThat(FailureText.of(outer)).isEqualTo("java.lang.IllegalStateException: provider failed");
    }

    @Test
    @DisplayName("truncates without splitting a surrogate pair")
    void truncatesAtCodePointBoundary() {
        final String classPrefix = IllegalArgumentException.class.getName() + ": ";
        final String message = "x".repeat(196 - classPrefix.length()) + "𐐀suffix";
        final String rendered = FailureText.of(new IllegalArgumentException(message));

        assertThat(rendered).hasSize(199).endsWith("...");
        assertThat(rendered.charAt(195)).isEqualTo('x');
        assertThat(Character.isSurrogate(rendered.charAt(195))).isFalse();
    }

    /**
     * Creates one query frame with a literal bounded description.
     *
     * @param description the frame description
     * @return a valid query frame
     */
    @NotNull
    private static QueryFrame frame(@NotNull final String description) {
        return new QueryFrame(QUERY, description, description);
    }
}
