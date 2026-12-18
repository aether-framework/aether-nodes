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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fatal stackless framing failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FramingExceptionTest {

    @Test
    @DisplayName("framing failures retain code, message, cause, and no stack")
    void retainsStateWithoutStack() {
        final IllegalStateException cause = new IllegalStateException("cause");
        final FramingException exception = new FramingException(RpcCodes.MALFORMED_FRAME, "bad frame", cause);

        assertAll(
                () -> assertThat(exception.code()).isSameAs(RpcCodes.MALFORMED_FRAME),
                () -> assertThat(exception.getMessage()).isEqualTo("bad frame"),
                () -> assertThat(exception.getCause()).isSameAs(cause),
                () -> assertThat(exception.getStackTrace()).isEmpty(),
                () -> assertThat(exception.fillInStackTrace()).isSameAs(exception),
                () -> assertThat(new FramingException(RpcCodes.MALFORMED_FRAME, "x").getCause()).isNull());
    }

    @Test
    @DisplayName("framing failures reject null code and message")
    void rejectsNulls() {
        assertAll(
                () -> assertThatThrownBy(() -> new FramingException(null, "x"))
                        .isInstanceOf(NullPointerException.class).hasMessage("code"),
                () -> assertThatThrownBy(() -> new FramingException(RpcCodes.MALFORMED_FRAME, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("message"));
    }
}
