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

package de.splatgames.aether.nodes.json.rpc.transport;

import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies recoverable stackless frame rejections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RejectedFrameExceptionTest {

    @Test
    @DisplayName("rejections retain code, message, byte count, and no stack")
    void retainsStateWithoutStack() {
        final RejectedFrameException exception =
                new RejectedFrameException(RpcCodes.MESSAGE_TOO_LARGE, "too large", 70_000_000L);

        assertAll(
                () -> assertThat(exception.code()).isSameAs(RpcCodes.MESSAGE_TOO_LARGE),
                () -> assertThat(exception.getMessage()).isEqualTo("too large"),
                () -> assertThat(exception.declaredBytes()).isEqualTo(70_000_000L),
                () -> assertThat(exception.getStackTrace()).isEmpty(),
                () -> assertThat(exception.fillInStackTrace()).isSameAs(exception));
    }

    @Test
    @DisplayName("rejections reject null state and negative byte counts")
    void rejectsInvalidArguments() {
        assertAll(
                () -> assertThatThrownBy(() -> new RejectedFrameException(null, "x", 0))
                        .isInstanceOf(NullPointerException.class).hasMessage("code"),
                () -> assertThatThrownBy(() ->
                        new RejectedFrameException(RpcCodes.MESSAGE_TOO_LARGE, null, 0))
                        .isInstanceOf(NullPointerException.class).hasMessage("message"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() ->
                                new RejectedFrameException(RpcCodes.MESSAGE_TOO_LARGE, "x", -1))
                        .withMessageContaining("-1"));
    }
}
