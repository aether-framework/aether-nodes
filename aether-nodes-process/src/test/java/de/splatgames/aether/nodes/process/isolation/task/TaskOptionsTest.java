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

package de.splatgames.aether.nodes.process.isolation.task;

import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies defaults, immutable copies, ordered source ownership, and validation for task options.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TaskOptionsTest {

    @Test
    @DisplayName("defaults inherit limits and carry no sources or configuration")
    void exposesDefaults() {
        final TaskOptions first = TaskOptions.defaults();
        final TaskOptions second = TaskOptions.defaults();
        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.deadline()).isNull(),
                () -> assertThat(first.budget()).isNull(),
                () -> assertThat(first.sources()).isEmpty(),
                () -> assertThat(first.config()).isSameAs(JsonNull.INSTANCE),
                () -> assertThat(first.log()).isNotNull(),
                () -> assertThat(first.codes().codes()).isEmpty());
    }

    @Test
    @DisplayName("with methods return independent copies and keep the original unchanged")
    void createsImmutableCopies() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("one", "one"));
        final AtomicInteger logged = new AtomicInteger();
        final CodeRegistry codes = CodeRegistry.empty();
        final TaskOptions original = TaskOptions.defaults();
        final TaskOptions changed = original
                .withDeadline(Duration.ofMillis(250))
                .withBudget(IsolationBudget.defaults())
                .withSource("one", unit)
                .withConfig(JsonObject.empty())
                .withLog(text -> logged.addAndGet(text.length()))
                .withCodes(codes);
        changed.log().accept("abc");
        assertAll(
                () -> assertThat(changed).isNotSameAs(original),
                () -> assertThat(original.deadline()).isNull(),
                () -> assertThat(original.sources()).isEmpty(),
                () -> assertThat(changed.deadline()).isEqualTo(Duration.ofMillis(250)),
                () -> assertThat(changed.budget()).isEqualTo(IsolationBudget.defaults()),
                () -> assertThat(changed.sources()).containsExactlyEntriesOf(java.util.Map.of("one", unit)),
                () -> assertThat(changed.config()).isEqualTo(JsonObject.empty()),
                () -> assertThat(changed.codes()).isSameAs(codes),
                () -> assertThat(logged).hasValue(3));
    }

    @Test
    @DisplayName("source keys retain insertion order and the exposed map is unmodifiable")
    void preservesSourceOrder() {
        final SourceMap map = SourceMap.create();
        final SourceUnit first = map.addRoot(SourceText.of("a", "a"));
        final SourceUnit second = map.addRoot(SourceText.of("b", "b"));
        final TaskOptions options = TaskOptions.defaults()
                .withSource("b", second)
                .withSource("a", first);
        assertThat(options.sources().keySet()).containsExactly("b", "a");
        assertThat(options.sources()).isUnmodifiable();
        assertThat(options.toString()).contains("sources=[b, a]").doesNotContain("SourceText");
    }

    @Test
    @DisplayName("empty, duplicate, and cross-map source additions are rejected")
    void rejectsInvalidSources() {
        final SourceMap firstMap = SourceMap.create();
        final SourceMap secondMap = SourceMap.create();
        final SourceUnit first = firstMap.addRoot(SourceText.of("a", "a"));
        final SourceUnit second = secondMap.addRoot(SourceText.of("b", "b"));
        final TaskOptions one = TaskOptions.defaults().withSource("one", first);
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> TaskOptions.defaults().withSource("", first)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> one.withSource("one", first)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> one.withSource("two", second)));
    }

    @Test
    @DisplayName("deadlines must be positive and nanosecond-representable")
    void rejectsInvalidDeadlines() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> TaskOptions.defaults().withDeadline(Duration.ZERO)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> TaskOptions.defaults().withDeadline(Duration.ofNanos(-1))),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> TaskOptions.defaults().withDeadline(Duration.ofSeconds(Long.MAX_VALUE))));
    }

    @Test
    @DisplayName("reference setters reject null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNulls() {
        assertAll(List.of(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> TaskOptions.defaults().withDeadline(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> TaskOptions.defaults().withBudget(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> TaskOptions.defaults().withSource(null, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> TaskOptions.defaults().withConfig(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> TaskOptions.defaults().withLog(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> TaskOptions.defaults().withCodes(null))));
    }
}
