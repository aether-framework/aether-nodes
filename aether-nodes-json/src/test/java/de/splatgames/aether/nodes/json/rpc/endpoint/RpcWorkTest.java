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

package de.splatgames.aether.nodes.json.rpc.endpoint;

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the immutable immediate and asynchronous work alternatives.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RpcWorkTest {

    @Test
    @DisplayName("result and error factories retain their values and bounded descriptions")
    void createsImmediateWork() {
        final JsonString value = new JsonString("ok");
        final RpcError error = RpcError.of(-32000, "bad");
        final RpcWork result = RpcWork.result(value);
        final RpcWork nullResult = RpcWork.result(null);
        final RpcWork failed = RpcWork.error(error);

        assertAll(
                () -> assertThat(result.isResult()).isTrue(),
                () -> assertThat(result.resultValue()).isSameAs(value),
                () -> assertThat(result.toString()).isEqualTo("RpcWork[result]"),
                () -> assertThat(nullResult.resultValue()).isSameAs(JsonNull.INSTANCE),
                () -> assertThat(failed.isError()).isTrue(),
                () -> assertThat(failed.errorValue()).isSameAs(error),
                () -> assertThat(failed.toString()).isEqualTo("RpcWork[error -32000]"));
    }

    @Test
    @DisplayName("async factories retain task and optional executor")
    void createsAsyncWork() {
        final RpcTask task = cancellation -> JsonNull.INSTANCE;
        final Executor executor = Runnable::run;
        final RpcWork virtual = RpcWork.async(task);
        final RpcWork selected = RpcWork.async(task, executor);

        assertAll(
                () -> assertThat(virtual.task()).isSameAs(task),
                () -> assertThat(virtual.executor()).isNull(),
                () -> assertThat(virtual.toString()).isEqualTo("RpcWork[async]"),
                () -> assertThat(selected.task()).isSameAs(task),
                () -> assertThat(selected.executor()).isSameAs(executor),
                () -> assertThat(selected.toString()).isEqualTo("RpcWork[async on executor]"));
    }

    @Test
    @DisplayName("factories reject missing required collaborators")
    void rejectsNulls() {
        final RpcTask task = cancellation -> JsonNull.INSTANCE;
        final Executor executor = Runnable::run;
        assertAll(
                () -> assertThatThrownBy(() -> RpcWork.error(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("error"),
                () -> assertThatThrownBy(() -> RpcWork.async(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("task"),
                () -> assertThatThrownBy(() -> RpcWork.async(null, executor))
                        .isInstanceOf(NullPointerException.class).hasMessage("task"),
                () -> assertThatThrownBy(() -> RpcWork.async(task, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("executor"));
    }
}
