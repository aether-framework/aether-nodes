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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the stackless verification-restart signal contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirtySignalTest {

    @Test
    @DisplayName("restart signal is stackless, unsuppressible and targets one exact verifier")
    void retainsTargetWithoutThrowableBookkeeping() {
        final QueryTask task = new QueryTask(
                null, Cancellation.none(), 1L, new long[]{1L, 1L, 1L}, 0, 0);
        final QuerySlot slot = new QuerySlot(QueryDef.of("q", (context, key) -> key), "k", 0L);
        final Memo memo = new Memo(1, 1L, 0, false, Memo.EMPTY_DEPS, null, null);
        final Running claim = new Running(task, memo, 0);
        final VerifyEntry target = new VerifyEntry(slot, task, 0, claim, memo);
        final DirtySignal signal = new DirtySignal(target);
        signal.addSuppressed(new IllegalStateException("ignored"));

        assertAll(
                () -> assertThat(signal.target).isSameAs(target),
                () -> assertThat(signal.getMessage()).isEqualTo(
                        "a verification entry must re-execute before its cycle can be recovered"),
                () -> assertThat(signal.getCause()).isNull(),
                () -> assertThat(signal.getStackTrace()).isEmpty(),
                () -> assertThat(signal.getSuppressed()).isEmpty(),
                () -> assertThatNullPointerException().isThrownBy(() -> new DirtySignal(null))
                        .withMessage("target"));
    }
}
