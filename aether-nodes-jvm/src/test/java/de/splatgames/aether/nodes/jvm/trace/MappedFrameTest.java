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

package de.splatgames.aether.nodes.jvm.trace;

import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies mapped-frame validation, structural equality and discriminating hashes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MappedFrameTest {

    @Test
    @DisplayName("record components retain JVM sentinels, optional spans and hidden state")
    void retainsComponents() {
        final MappedFrame frame = new MappedFrame("generated.C", "run", -1, null, true);

        assertAll(
                () -> assertThat(frame.className()).isEqualTo("generated.C"),
                () -> assertThat(frame.methodName()).isEqualTo("run"),
                () -> assertThat(frame.jvmLine()).isEqualTo(-1),
                () -> assertThat(frame.span()).isNull(),
                () -> assertThat(frame.hidden()).isTrue());
    }

    @Test
    @DisplayName("class and method names reject null independently")
    void rejectsNullNames() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new MappedFrame(null, "run", 1, null, false))
                        .withMessage("className"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new MappedFrame("generated.C", null, 1, null, false))
                        .withMessage("methodName"));
    }

    @Test
    @DisplayName("line and span differences participate in equality and hashing")
    void hashesDistinctLocationsApart() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "abcd"));
        final Span firstSpan = unit.span(0, 1);
        final Span secondSpan = unit.span(1, 2);
        final MappedFrame first = new MappedFrame("generated.C", "run", 1, firstSpan, false);
        final MappedFrame equal = new MappedFrame("generated.C", "run", 1, firstSpan, false);
        final MappedFrame otherLine = new MappedFrame("generated.C", "run", 2, firstSpan, false);
        final MappedFrame otherSpan = new MappedFrame("generated.C", "run", 1, secondSpan, false);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(otherLine).isNotEqualTo(otherSpan),
                () -> assertThat(first.hashCode()).isNotEqualTo(otherLine.hashCode()),
                () -> assertThat(first.hashCode()).isNotEqualTo(otherSpan.hashCode()));
    }
}
