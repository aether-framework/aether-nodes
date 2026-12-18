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

package de.splatgames.aether.nodes.runtime.capability;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.RuntimeCodes;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies stackless capability denials and their diagnostic conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CapabilityDeniedExceptionTest {

    /**
     * Missing authority used by denial tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Missing extends Capability {
    }

    @Test
    @DisplayName("requiring an absent capability throws a stackless non-abort denial")
    void throwsDenial() {
        final CapabilityDeniedException denial = assertThrows(
                CapabilityDeniedException.class,
                () -> CapabilitySet.none().require(Missing.class));
        assertAll(
                () -> assertThat(denial).isNotInstanceOf(EvaluationAbort.class),
                () -> assertThat(denial.capability()).isSameAs(Missing.class),
                () -> assertThat(denial.getStackTrace()).isEmpty(),
                () -> assertThat(denial.getMessage()).isEqualTo(
                        "capability `de.splatgames.aether.nodes.runtime.capability."
                                + "CapabilityDeniedExceptionTest$Missing` was not granted to this evaluation"));
    }

    @Test
    @DisplayName("a null capability type is rejected")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullCapability() {
        assertThatNullPointerException()
                .isThrownBy(() -> new CapabilityDeniedException(null))
                .withMessage("capability");
    }

    @Test
    @DisplayName("diagnostics are locationless or label the supplied span")
    void convertsToDiagnostic() {
        final SourceMap sources = SourceMap.create();
        final Span span = sources.addRoot(SourceText.of("guest", "x")).span(0, 1);
        final CapabilityDeniedException denial = new CapabilityDeniedException(Missing.class);
        final Diagnostic locationless = denial.toDiagnostic(null);
        final Diagnostic located = denial.toDiagnostic(span);

        assertAll(
                () -> assertThat(locationless.code()).isSameAs(RuntimeCodes.CAPABILITY_DENIED),
                () -> assertThat(locationless.anchorSpan()).isNull(),
                () -> assertThat(located.anchorSpan()).isEqualTo(span));
    }
}
