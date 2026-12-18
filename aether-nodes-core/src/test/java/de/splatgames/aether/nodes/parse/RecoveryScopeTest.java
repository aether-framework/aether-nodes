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

import de.splatgames.aether.nodes.kind.KindSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies recovery-scope lifecycle, LIFO enforcement and rewind cleanup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RecoveryScopeTest {

    @Test
    @DisplayName("close is idempotent and summaries expose depth and state")
    void closesIdempotently() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final RecoveryScope scope = parser.recoverAt(KindSet.of(TestParsers.kind(ParseKind.SEMI)));
        final String open = scope.toString();
        scope.close();
        scope.close();

        assertAll(
                () -> assertThat(open).isEqualTo("RecoveryScope[depth=1, open]"),
                () -> assertThat(scope.isClosed()).isTrue(),
                () -> assertThat(scope.toString()).isEqualTo("RecoveryScope[depth=1, closed]"));
    }

    @Test
    @DisplayName("live scopes must close in LIFO order")
    void enforcesLifoOrder() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final RecoveryScope outer = parser.recoverAt(KindSet.of(TestParsers.kind(ParseKind.SEMI)));
        final RecoveryScope inner = parser.recoverAt(KindSet.of(TestParsers.kind(ParseKind.COMMA)));

        assertThatIllegalStateException().isThrownBy(outer::close)
                .withMessageContaining("LIFO");
        inner.close();
        outer.close();
    }

    @Test
    @DisplayName("a scope removed by rewind closes silently afterward")
    void closesAfterRewindCleanup() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final Checkpoint checkpoint = parser.checkpoint();
        final RecoveryScope scope = parser.recoverAt(KindSet.of(TestParsers.kind(ParseKind.SEMI)));

        parser.rewind(checkpoint);
        scope.close();
        checkpoint.close();

        assertThat(scope.isClosed()).isTrue();
    }
}
