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

package de.splatgames.aether.nodes.process.isolation.internal.wire;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact version-one isolation message codecs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IsolationWireTest {

    @Test
    void encodesProtocolObjectsInMemberOrder() {
        final IsolationWire.ReadyParams ready = new IsolationWire.ReadyParams(1, 42, "25.0.3");
        final IsolationWire.RunResult result = new IsolationWire.RunResult(
                IsolationWire.RunStatus.BUDGET_EXCEEDED,
                null,
                BudgetKind.CALL_DEPTH,
                List.of(),
                new IsolationWire.TaskStats(5, 6, 0, 0));
        assertAll(
                () -> assertThat(Json.write(IsolationWire.READY.encode(ready)))
                        .isEqualTo("{\"protocol\":1,\"pid\":42,\"javaVersion\":\"25.0.3\"}"),
                () -> assertThat(Json.write(IsolationWire.RUN_RESULT.encode(result))).isEqualTo(
                        "{\"status\":\"budgetExceeded\",\"kind\":\"callDepth\",\"diagnostics\":[],"
                                + "\"stats\":{\"elapsedNanos\":5,\"heapUsedAfter\":6,\"logDropped\":0,"
                                + "\"diagnosticsDropped\":0}}"),
                () -> assertThat(Json.write(IsolationWire.INITIALIZE.encode(
                        new IsolationWire.InitializeParams("echo", JsonNull.INSTANCE))))
                        .isEqualTo("{\"task\":\"echo\"}"),
                () -> assertThat(Json.write(IsolationWire.TASK_FAILURE.encode(
                        new IsolationWire.TaskFailure("java.lang.Error", null))))
                        .isEqualTo("{\"type\":\"java.lang.Error\"}"));
    }

    @Test
    void roundTripsEveryMessageRecord() {
        final IsolationWire.ReadyParams ready = new IsolationWire.ReadyParams(1, 42, "25");
        final IsolationWire.InitializeParams initialize = new IsolationWire.InitializeParams(
                "echo", Json.parse("{\"mode\":true}"));
        final IsolationWire.WireSource source = new IsolationWire.WireSource("main", "a.txt", "text");
        final IsolationBudget budget = new IsolationBudget(1, 2, 3, 0);
        final IsolationWire.RunParams run = new IsolationWire.RunParams(
                Json.parse("[1]"), budget, 101, List.of(source));
        final IsolationWire.TaskStats stats = new IsolationWire.TaskStats(1, 2, 3, 4);
        final IsolationWire.TaskFailure failure = new IsolationWire.TaskFailure("E", "m");
        assertAll(
                () -> assertRoundTrip(IsolationWire.READY, ready),
                () -> assertRoundTrip(IsolationWire.INITIALIZE, initialize),
                () -> assertRoundTrip(IsolationWire.WIRE_SOURCE, source),
                () -> assertRoundTrip(IsolationWire.BUDGET, budget),
                () -> assertRoundTrip(IsolationWire.RUN, run),
                () -> assertRoundTrip(IsolationWire.TASK_STATS, stats),
                () -> assertRoundTrip(IsolationWire.TASK_FAILURE, failure),
                () -> assertRoundTrip(IsolationWire.RUN_RESULT, new IsolationWire.RunResult(
                        IsolationWire.RunStatus.COMPLETED, JsonNull.INSTANCE, null, List.of(), stats)),
                () -> assertRoundTrip(IsolationWire.RUN_RESULT, new IsolationWire.RunResult(
                        IsolationWire.RunStatus.GUEST_FAILURE, null, null, List.of(JsonNull.INSTANCE), stats)),
                () -> assertRoundTrip(IsolationWire.RUN_RESULT, new IsolationWire.RunResult(
                        IsolationWire.RunStatus.BUDGET_EXCEEDED, null, BudgetKind.OUTPUT, List.of(), stats)),
                () -> assertRoundTrip(IsolationWire.RUN_RESULT, new IsolationWire.RunResult(
                        IsolationWire.RunStatus.DEADLINE_EXCEEDED, null, null, List.of(), stats)));
    }

    @Test
    void ignoresUnknownMembersAndSuppliesDefaultConfig() {
        assertAll(
                () -> assertThat(IsolationWire.READY.decode(Json.parse(
                        "{\"protocol\":1,\"pid\":42,\"javaVersion\":\"25\",\"future\":true}")))
                        .isEqualTo(new IsolationWire.ReadyParams(1, 42, "25")),
                () -> assertThat(IsolationWire.INITIALIZE.decode(Json.parse("{\"task\":\"echo\"}")))
                        .isEqualTo(new IsolationWire.InitializeParams("echo", JsonNull.INSTANCE)));
    }

    @Test
    void rejectsMalformedRunParametersAtPreciseMembers() {
        assertDecodePath(IsolationWire.RUN,
                "{\"budget\":{\"steps\":1,\"callDepth\":1,\"allocationUnits\":1,\"outputChars\":0},"
                        + "\"deadlineMillis\":1,\"sources\":[]}", "/input");
        assertDecodePath(IsolationWire.RUN,
                runJson("{\"steps\":0,\"callDepth\":1,\"allocationUnits\":1,\"outputChars\":0}", "1", "[]"),
                "/budget/steps");
        assertDecodePath(IsolationWire.RUN,
                runJson("{\"steps\":1,\"callDepth\":2147483648,\"allocationUnits\":1,\"outputChars\":0}",
                        "1", "[]"), "/budget/callDepth");
        assertDecodePath(IsolationWire.RUN,
                runJson("{\"steps\":1.5,\"callDepth\":1,\"allocationUnits\":1,\"outputChars\":0}", "1", "[]"),
                "/budget/steps");
        assertDecodePath(IsolationWire.RUN,
                runJson("{\"steps\":1,\"callDepth\":1,\"allocationUnits\":1}", "1", "[]"),
                "/budget/outputChars");
        assertDecodePath(IsolationWire.RUN,
                runJson(validBudget(), "0", "[]"), "/deadlineMillis");
        assertDecodePath(IsolationWire.RUN,
                runJson(validBudget(), "1", "[{\"key\":\"\",\"name\":\"n\",\"text\":\"\"}]"),
                "/sources/0/key");
        assertDecodePath(IsolationWire.RUN,
                runJson(validBudget(), "1", "[{\"key\":\"a\",\"name\":\"n\",\"text\":\"\"},"
                        + "{\"key\":\"a\",\"name\":\"m\",\"text\":\"\"}]"), "/sources/1");
    }

    @Test
    void validatesStatusDependentMembers() {
        final String suffix = ",\"diagnostics\":[],\"stats\":{\"elapsedNanos\":0,\"heapUsedAfter\":0,"
                + "\"logDropped\":0,\"diagnosticsDropped\":0}}";
        assertDecodePath(IsolationWire.RUN_RESULT, "{\"status\":\"completed\"" + suffix, "/value");
        assertDecodePath(IsolationWire.RUN_RESULT,
                "{\"status\":\"guestFailure\",\"value\":0" + suffix, "/value");
        assertDecodePath(IsolationWire.RUN_RESULT,
                "{\"status\":\"budgetExceeded\"" + suffix, "/kind");
        assertDecodePath(IsolationWire.RUN_RESULT,
                "{\"status\":\"completed\",\"value\":0,\"kind\":\"steps\"" + suffix, "/kind");
        assertDecodePath(IsolationWire.RUN_RESULT,
                "{\"status\":\"future\"" + suffix, "/status");
        assertThatIllegalArgumentException().isThrownBy(() -> new IsolationWire.RunResult(
                IsolationWire.RunStatus.COMPLETED, null, null, List.of(), new IsolationWire.TaskStats(0, 0, 0, 0)));
    }

    private static <T> void assertRoundTrip(@NotNull final JsonCodec<T> codec, @NotNull final T value) {
        assertThat(codec.decode(codec.encode(value))).isEqualTo(value);
    }

    private static void assertDecodePath(@NotNull final JsonCodec<?> codec,
            @NotNull final String json,
            @NotNull final String expectedPath) {
        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> codec.decode(Json.parse(json)))
                .satisfies(failure -> assertThat(failure.path()).hasToString(expectedPath));
    }

    @NotNull
    private static String runJson(@NotNull final String budget,
            @NotNull final String deadline,
            @NotNull final String sources) {
        return "{\"input\":null,\"budget\":" + budget + ",\"deadlineMillis\":" + deadline
                + ",\"sources\":" + sources + '}';
    }

    @NotNull
    private static String validBudget() {
        return "{\"steps\":1,\"callDepth\":1,\"allocationUnits\":1,\"outputChars\":0}";
    }
}
