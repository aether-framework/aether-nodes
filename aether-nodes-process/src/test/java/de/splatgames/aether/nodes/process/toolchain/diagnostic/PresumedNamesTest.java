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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies deterministic presumed-name registration and immutable snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PresumedNamesTest {

    @Test
    @DisplayName("sanitises base names and resolves every collision in registration order")
    void allocatesSafeKeys() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit first = sources.addRoot(SourceText.of("/src/a b.tiny", "0"));
        final SourceUnit second = sources.addRoot(SourceText.of("C:\\x\\a?b.tiny", "1"));
        final SourceUnit third = sources.addRoot(SourceText.of("a.tiny", "2"));
        final SourceUnit fourth = sources.addRoot(SourceText.of("a.tiny", "3"));
        final SourceUnit fifth = sources.addRoot(SourceText.of("", "4"));
        final SourceUnit sixth = sources.addRoot(SourceText.of("..", "5"));
        final SourceUnit seventh = sources.addRoot(SourceText.of("a.tiny-2", "6"));
        final PresumedNames.Builder names = PresumedNames.builder();

        assertThat(names.register(first)).isEqualTo("a_b.tiny");
        assertThat(names.register(second)).isEqualTo("a_b.tiny-2");
        assertThat(names.register(third)).isEqualTo("a.tiny");
        assertThat(names.register(fourth)).isEqualTo("a.tiny-2");
        assertThat(names.register(fifth)).isEqualTo("unit");
        assertThat(names.register(sixth)).isEqualTo("unit-2");
        assertThat(names.register(seventh)).isEqualTo("a.tiny-2-2");
    }

    @Test
    @DisplayName("registration is idempotent and snapshots remain independent")
    void buildsIndependentSnapshots() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit first = sources.addRoot(SourceText.of("one.tiny", "one"));
        final SourceUnit second = sources.addRoot(SourceText.of("two.tiny", "two"));
        final PresumedNames.Builder builder = PresumedNames.builder();
        final String firstKey = builder.register(first);
        final PresumedNames snapshot = builder.build();

        assertThat(builder.register(first)).isEqualTo(firstKey);
        assertThat(snapshot.size()).isEqualTo(1);
        assertThat(snapshot.unitOf("one.tiny")).isEqualTo(first.id());
        assertThat(snapshot.nameOf(first.id())).isEqualTo("one.tiny");
        assertThat(snapshot.unitOf("missing")).isNull();
        assertThat(snapshot.nameOf(second.id())).isNull();
        assertThat(snapshot).hasToString("PresumedNames[1 keys]");

        builder.register(second);
        final PresumedNames later = builder.build();
        assertThat(snapshot.size()).isEqualTo(1);
        assertThat(later.size()).isEqualTo(2);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("registers a large same-leaf source set without repeatedly searching used suffixes")
    void registersManyCollidingNames() {
        final SourceMap sources = SourceMap.create();
        final PresumedNames.Builder names = PresumedNames.builder();
        final int count = 100_000;
        for (int index = 0; index < count; index++) {
            final SourceUnit unit = sources.addRoot(SourceText.of("pkg" + index + "/mod.rs", ""));
            names.register(unit);
        }

        final PresumedNames snapshot = names.build();

        assertThat(snapshot.size()).isEqualTo(count);
        assertThat(snapshot.unitOf("mod.rs")).isNotNull();
        assertThat(snapshot.unitOf("mod.rs-100000")).isNotNull();
    }

    @Test
    @DisplayName("cuts sanitised base names to sixty-four characters")
    void boundsBaseNames() {
        final SourceUnit unit = SourceMap.create().addRoot(SourceText.of("x".repeat(100) + ".tiny", ""));

        assertThat(PresumedNames.builder().register(unit)).isEqualTo("x".repeat(64));
    }

    @Test
    @DisplayName("rejects null registration and lookup inputs")
    void rejectsNullInputs() {
        final PresumedNames.Builder builder = PresumedNames.builder();
        final PresumedNames names = builder.build();

        assertThatNullPointerException().isThrownBy(() -> builder.register(null));
        assertThatNullPointerException().isThrownBy(() -> names.unitOf(null));
        assertThatNullPointerException().isThrownBy(() -> names.nameOf(null));
    }
}
