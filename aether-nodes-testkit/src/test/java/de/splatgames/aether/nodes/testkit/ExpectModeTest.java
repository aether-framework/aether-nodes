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

package de.splatgames.aether.nodes.testkit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed expectation-mode behavior and process-wide resolution cache.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpectModeTest {

    @Test
    @DisplayName("writesMissing permits verify and update but not strict")
    void writesMissingTruthTable() {
        assertAll(
                () -> assertThat(ExpectMode.VERIFY.writesMissing()).isTrue(),
                () -> assertThat(ExpectMode.UPDATE.writesMissing()).isTrue(),
                () -> assertThat(ExpectMode.STRICT.writesMissing()).isFalse());
    }

    @Test
    @DisplayName("rewritesMismatches permits update only")
    void rewritesMismatchesTruthTable() {
        assertAll(
                () -> assertThat(ExpectMode.VERIFY.rewritesMismatches()).isFalse(),
                () -> assertThat(ExpectMode.UPDATE.rewritesMismatches()).isTrue(),
                () -> assertThat(ExpectMode.STRICT.rewritesMismatches()).isFalse());
    }

    @Test
    @DisplayName("the expectation mode constant set and order are frozen")
    void constantSetIsFrozen() {
        assertThat(ExpectMode.values()).containsExactly(
                ExpectMode.VERIFY,
                ExpectMode.UPDATE,
                ExpectMode.STRICT);
    }

    @Test
    @DisplayName("current returns one cached mode or fresh exceptions with the same message")
    void currentCachesResolution() {
        final Throwable firstFailure = catchThrowable(ExpectMode::current);
        final Throwable secondFailure = catchThrowable(ExpectMode::current);
        if (firstFailure == null) {
            assertThat(secondFailure).isNull();
            assertThat(ExpectMode.current()).isSameAs(ExpectMode.current());
        } else {
            assertAll(
                    () -> assertThat(firstFailure).isInstanceOf(IllegalStateException.class),
                    () -> assertThat(secondFailure).isInstanceOf(IllegalStateException.class),
                    () -> assertThat(secondFailure).isNotSameAs(firstFailure),
                    () -> assertThat(secondFailure).hasMessage(firstFailure.getMessage()));
        }
    }
}
