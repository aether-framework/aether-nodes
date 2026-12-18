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

package de.splatgames.aether.nodes.parse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies nesting-scope lifecycle, summaries and checkpoint cleanup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NestingScopeTest {

    @Test
    @DisplayName("live scope close is idempotent and decrements depth once")
    void closesLiveScopeIdempotently() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final NestingScope scope = parser.nest();
        final String open = scope.toString();
        scope.close();
        scope.close();

        assertAll(
                () -> assertThat(open).isEqualTo("NestingScope[depth=1, open]"),
                () -> assertThat(scope.isClosed()).isTrue(),
                () -> assertThat(scope.overflowed()).isFalse(),
                () -> assertThat(scope.toString()).isEqualTo("NestingScope[depth=1, closed]"),
                () -> assertThat(parser.depth()).isZero());
    }

    @Test
    @DisplayName("live nesting scopes enforce LIFO close order")
    void enforcesLifoOrder() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final NestingScope outer = parser.nest();
        final NestingScope inner = parser.nest();

        assertThatIllegalStateException().isThrownBy(outer::close)
                .withMessageContaining("LIFO");
        inner.close();
        outer.close();
    }

    @Test
    @DisplayName("a live scope removed by rewind closes silently afterward")
    void closesAfterRewindCleanup() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final Checkpoint checkpoint = parser.checkpoint();
        final NestingScope scope = parser.nest();

        parser.rewind(checkpoint);
        scope.close();
        checkpoint.close();

        assertAll(
                () -> assertThat(scope.isClosed()).isTrue(),
                () -> assertThat(parser.depth()).isZero());
    }
}
