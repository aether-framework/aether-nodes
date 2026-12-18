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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies one-time actual-location resolution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ActualDiagnosticTest {

    @Test
    @DisplayName("classifies absent, invalid and located anchors")
    void classifiesPlacements() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "abc"));
        final ActualDiagnostic absent = ActualDiagnostic.resolve(0,
                Diagnostic.builder(Severity.ERROR, Message.text("absent")).build(), sources);
        final ActualDiagnostic invalid = ActualDiagnostic.resolve(1,
                Diagnostic.error(Span.of(unit.id(), 0, 9), "invalid"), sources);
        final ActualDiagnostic located = ActualDiagnostic.resolve(2,
                Diagnostic.error(unit.span(1, 2), "located"), sources);

        assertThat(absent.location().placement()).isEqualTo(ActualDiagnostic.Placement.NONE);
        assertThat(invalid.location().placement()).isEqualTo(ActualDiagnostic.Placement.INVALID);
        assertThat(located.location()).satisfies(location -> {
            assertThat(location.placement()).isEqualTo(ActualDiagnostic.Placement.LOCATED);
            assertThat(location.startColumn()).isEqualTo(2);
            assertThat(location.endColumn()).isEqualTo(3);
        });
    }

    @Test
    @DisplayName("uses code-point columns for a range splitting a surrogate pair")
    void usesCodePointColumns() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "😀x"));
        final ActualDiagnostic actual = ActualDiagnostic.resolve(0,
                Diagnostic.error(Span.of(unit.id(), 1, 2), "split"), sources);

        assertThat(actual.location().startColumn()).isEqualTo(1);
        assertThat(actual.location().endColumn()).isEqualTo(2);
    }
}
