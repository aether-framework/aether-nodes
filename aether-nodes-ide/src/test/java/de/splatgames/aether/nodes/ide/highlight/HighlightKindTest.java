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

package de.splatgames.aether.nodes.ide.highlight;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies standard and custom highlight-kind values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HighlightKindTest {

    @Test
    @DisplayName("publishes the stable standard kind order and names")
    void publishesStandardOrder() {
        assertThat(HighlightKind.standard()).extracting(HighlightKind::name).containsExactly(
                "namespace", "type", "class", "enum", "interface", "struct", "typeParameter", "parameter",
                "variable", "property", "enumMember", "event", "function", "method", "macro", "keyword",
                "modifier", "comment", "string", "number", "regexp", "operator", "decorator", "label");
        assertThat(HighlightKind.standard()).allMatch(HighlightKind::isStandard);
        assertThat(HighlightKind.standard()).allMatch(kind -> kind.superType() == null);
        assertThat(HighlightKind.standard()).isUnmodifiable();
    }

    @Test
    @DisplayName("validates custom names and reserves standard names")
    void validatesCustomNames() {
        assertThatNullPointerException().isThrownBy(() -> HighlightKind.custom(null, HighlightKind.TYPE))
                .withMessage("name");
        assertThatNullPointerException().isThrownBy(() -> HighlightKind.custom("domainType", null))
                .withMessage("superType");
        for (final String invalid : List.of("", "1type", "a-b", "a".repeat(129))) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> HighlightKind.custom(invalid, HighlightKind.TYPE));
        }
        assertThatIllegalArgumentException()
                .isThrownBy(() -> HighlightKind.custom("comment", HighlightKind.TYPE))
                .withMessageContaining("standard highlight kind");
    }

    @Test
    @DisplayName("compares complete super-type chains by value and hashes deterministically")
    void comparesByValue() {
        final HighlightKind leftBase = HighlightKind.custom("domain", HighlightKind.TYPE);
        final HighlightKind rightBase = HighlightKind.custom("domain", HighlightKind.TYPE);
        final HighlightKind left = HighlightKind.custom("entity", leftBase);
        final HighlightKind right = HighlightKind.custom("entity", rightBase);
        final HighlightKind different = HighlightKind.custom("entity", HighlightKind.CLASS);

        assertThat(left).isEqualTo(right).hasSameHashCodeAs(right).isNotEqualTo(different);
        assertThat(HighlightKind.COMMENT.hashCode()).isEqualTo(-602415743);
        assertThat(HighlightKind.custom("x", HighlightKind.KEYWORD).hashCode()).isEqualTo(523152831);
        assertThat(left.toString()).isEqualTo("HighlightKind[entity <: domain]");
        assertThat(HighlightKind.COMMENT.toString()).isEqualTo("HighlightKind[comment]");
    }

    @Test
    @DisplayName("compares a deep custom chain on a small bounded stack")
    void comparesDeepChainIteratively() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().daemon(true).stackSize(256 * 1_024).unstarted(() -> {
            try {
                HighlightKind left = HighlightKind.KEYWORD;
                HighlightKind right = HighlightKind.KEYWORD;
                for (int index = 0; index < 100_000; index++) {
                    final String name = "k" + index;
                    left = HighlightKind.custom(name, left);
                    right = HighlightKind.custom(name, right);
                }
                assertThat(left).isEqualTo(right).hasSameHashCodeAs(right);
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        thread.start();
        thread.join(Duration.ofSeconds(60));

        assertThat(thread.isAlive()).isFalse();
        assertThat(failure.get()).isNull();
    }
}
