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

package de.splatgames.aether.nodes.maven.plugin;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fork request and response values and their deterministic JSON codecs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForkWireTest {

    @Test
    @DisplayName("request JSON uses fixed member order and sorted environment names")
    void encodesRequestInFixedOrder() {
        final Map<String, String> environment = new LinkedHashMap<>();
        environment.put("B", "");
        environment.put("A", "1");
        final ForkedDriverRequest request = new ForkedDriverRequest(
                "calc",
                "p.C",
                List.of("--x", "a b"),
                "/w",
                "/w/t",
                environment);

        final JsonValue encoded = ForkWire.REQUEST.encode(request);

        assertThat(encoded.toString()).isEqualTo(
                "{\"language\":\"calc\",\"provider\":\"p.C\",\"arguments\":[\"--x\",\"a b\"],"
                        + "\"workingDirectory\":\"/w\",\"iceReportDirectory\":\"/w/t\","
                        + "\"environment\":{\"A\":\"1\",\"B\":\"\"}}");
    }

    @Test
    @DisplayName("a request round-trips through its codec")
    void roundTripsRequest() {
        final ForkedDriverRequest request = request();

        final ForkedDriverRequest decoded = ForkWire.REQUEST.decode(ForkWire.REQUEST.encode(request));

        assertThat(decoded).isEqualTo(request);
    }

    @Test
    @DisplayName("response JSON omits an absent report and retains fixed member order")
    void encodesResponseWithoutIceReport() {
        final ForkedDriverResponse response = new ForkedDriverResponse(1, 2, 3, 1, 1, null, "out", "err", 4L);

        final JsonValue encoded = ForkWire.RESPONSE.encode(response);

        assertThat(encoded.toString()).isEqualTo(
                "{\"exitCode\":1,\"errors\":2,\"units\":3,\"compiled\":1,\"cached\":1,"
                        + "\"stdout\":\"out\",\"stderr\":\"err\",\"droppedChars\":4}");
    }

    @Test
    @DisplayName("response JSON includes a present report in fixed member order")
    void encodesResponseWithIceReport() {
        final ForkedDriverResponse response = new ForkedDriverResponse(
                4,
                1,
                2,
                0,
                0,
                "/w/ice.txt",
                "",
                "failure",
                0L);

        final JsonValue encoded = ForkWire.RESPONSE.encode(response);

        assertThat(encoded.toString()).isEqualTo(
                "{\"exitCode\":4,\"errors\":1,\"units\":2,\"compiled\":0,\"cached\":0,"
                        + "\"iceReport\":\"/w/ice.txt\",\"stdout\":\"\",\"stderr\":\"failure\","
                        + "\"droppedChars\":0}");
    }

    @Test
    @DisplayName("a response round-trips through its codec")
    void roundTripsResponse() {
        final ForkedDriverResponse response = new ForkedDriverResponse(
                4,
                1,
                2,
                0,
                1,
                "/w/ice.txt",
                "out",
                "err",
                3L);

        final ForkedDriverResponse decoded = ForkWire.RESPONSE.decode(ForkWire.RESPONSE.encode(response));

        assertThat(decoded).isEqualTo(response);
    }

    @Test
    @DisplayName("both codecs reject a non-object value")
    void rejectsNonObject() {
        final JsonValue value = JsonCodecs.STRING.encode("not an object");

        assertAll(
                () -> assertThatThrownBy(() -> ForkWire.REQUEST.decode(value))
                        .isInstanceOf(JsonDecodeException.class),
                () -> assertThatThrownBy(() -> ForkWire.RESPONSE.decode(value))
                        .isInstanceOf(JsonDecodeException.class));
    }

    @Test
    @DisplayName("each required request member is enforced")
    void rejectsMissingRequestMember() {
        for (final String missing : List.of(
                "language",
                "provider",
                "arguments",
                "workingDirectory",
                "iceReportDirectory",
                "environment")) {
            assertThatThrownBy(() -> ForkWire.REQUEST.decode(requestObject(missing)))
                    .as(missing)
                    .isInstanceOf(JsonDecodeException.class);
        }
    }

    @Test
    @DisplayName("each required response member is enforced")
    void rejectsMissingResponseMember() {
        for (final String missing : List.of(
                "exitCode",
                "errors",
                "units",
                "compiled",
                "cached",
                "stdout",
                "stderr",
                "droppedChars")) {
            assertThatThrownBy(() -> ForkWire.RESPONSE.decode(responseObject(missing)))
                    .as(missing)
                    .isInstanceOf(JsonDecodeException.class);
        }
    }

    @Test
    @DisplayName("a non-string environment value reports its complete member path")
    void rejectsNonStringEnvironmentValue() {
        final JsonObject environment = JsonObject.builder().put("A", 1L).build();
        final JsonObject value = requestObject(null, environment, false);

        assertThatThrownBy(() -> ForkWire.REQUEST.decode(value))
                .isInstanceOf(JsonDecodeException.class)
                .hasMessageContaining("expected a string at /environment/A");
    }

    @Test
    @DisplayName("response counts must describe subsets of all units")
    void rejectsInconsistentCounts() {
        final JsonObject value = JsonObject.builder()
                .put("exitCode", 0L)
                .put("errors", 0L)
                .put("units", 1L)
                .put("compiled", 1L)
                .put("cached", 1L)
                .put("stdout", "")
                .put("stderr", "")
                .put("droppedChars", 0L)
                .build();

        assertThatThrownBy(() -> ForkWire.RESPONSE.decode(value))
                .isInstanceOf(JsonDecodeException.class)
                .hasMessageContaining("compiled and cached units must not exceed all units");
    }

    @Test
    @DisplayName("an exit code outside the unsigned-byte range is rejected")
    void rejectsExitCodeOutOfRange() {
        final JsonObject value = JsonObject.builder()
                .put("exitCode", 256L)
                .put("errors", 0L)
                .put("units", 0L)
                .put("compiled", 0L)
                .put("cached", 0L)
                .put("stdout", "")
                .put("stderr", "")
                .put("droppedChars", 0L)
                .build();

        assertThatThrownBy(() -> ForkWire.RESPONSE.decode(value))
                .isInstanceOf(JsonDecodeException.class)
                .hasMessageContaining("exitCode must be between 0 and 255");
    }

    @Test
    @DisplayName("unknown members are ignored by both codecs")
    void ignoresUnknownMember() {
        final JsonObject request = requestObject(null, JsonObject.builder().put("A", "1").build(), true);
        final JsonObject response = responseObject(null, true);

        assertAll(
                () -> assertThat(ForkWire.REQUEST.decode(request)).isEqualTo(request()),
                () -> assertThat(ForkWire.RESPONSE.decode(response))
                        .isEqualTo(new ForkedDriverResponse(0, 0, 1, 1, 0, null, "", "", 0L)));
    }

    @Test
    @DisplayName("request construction copies collections and sorts the environment")
    void requestDefensivelyCopiesCollections() {
        final List<String> arguments = new ArrayList<>(List.of("a"));
        final Map<String, String> environment = new LinkedHashMap<>();
        environment.put("B", "2");
        environment.put("A", "1");
        final ForkedDriverRequest request = new ForkedDriverRequest(
                "calc",
                "p.C",
                arguments,
                "/w",
                "/w/t",
                environment);

        arguments.add("later");
        environment.put("C", "3");

        assertAll(
                () -> assertThat(request.arguments()).containsExactly("a"),
                () -> assertThat(request.environment()).containsExactly(
                        Map.entry("A", "1"),
                        Map.entry("B", "2")),
                () -> assertThatThrownBy(() -> request.arguments().add("x"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> request.environment().put("C", "3"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("request construction rejects null and empty components")
    void requestRejectsInvalidComponents() {
        final List<String> nullArgument = new ArrayList<>();
        nullArgument.add(null);
        final Map<String, String> nullKey = new HashMap<>();
        nullKey.put(null, "v");
        final Map<String, String> nullValue = new HashMap<>();
        nullValue.put("A", null);

        assertAll(
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        null, "p.C", List.of(), "/w", "/w/t", Map.of()))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("language"),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "calc", null, List.of(), "/w", "/w/t", Map.of()))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("provider"),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "calc", "p.C", null, "/w", "/w/t", Map.of()))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("arguments"),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "calc", "p.C", nullArgument, "/w", "/w/t", Map.of()))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "calc", "p.C", List.of(), null, "/w/t", Map.of()))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("workingDirectory"),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "calc", "p.C", List.of(), "/w", null, Map.of()))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("iceReportDirectory"),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "calc", "p.C", List.of(), "/w", "/w/t", null))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("environment"),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "", "p.C", List.of(), "/w", "/w/t", Map.of()))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "calc", "", List.of(), "/w", "/w/t", Map.of()))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "calc", "p.C", List.of(), "", "/w/t", Map.of()))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "calc", "p.C", List.of(), "/w", "", Map.of()))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "calc", "p.C", List.of(), "/w", "/w/t", Map.of("", "v")))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "calc", "p.C", List.of(), "/w", "/w/t", nullKey))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> new ForkedDriverRequest(
                        "calc", "p.C", List.of(), "/w", "/w/t", nullValue))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("response construction rejects invalid counts, text, and report paths")
    void responseRejectsInvalidComponents() {
        assertAll(
                () -> assertThatThrownBy(() -> response(-1, 0, 0, 0, 0, null, "", "", 0L))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> response(256, 0, 0, 0, 0, null, "", "", 0L))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> response(0, -1, 0, 0, 0, null, "", "", 0L))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> response(0, 0, -1, 0, 0, null, "", "", 0L))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> response(0, 0, 0, -1, 0, null, "", "", 0L))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> response(0, 0, 0, 0, -1, null, "", "", 0L))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> response(0, 0, 0, 0, 0, "", "", "", 0L))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> response(0, 0, 0, 0, 0, null, null, "", 0L))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("stdout"),
                () -> assertThatThrownBy(() -> response(0, 0, 0, 0, 0, null, "", null, 0L))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("stderr"),
                () -> assertThatThrownBy(() -> response(0, 0, 0, 0, 0, null, "", "", -1L))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("both codecs reject null encode and decode arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNull() {
        assertAll(
                () -> assertThatThrownBy(() -> ForkWire.REQUEST.encode(null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> ForkWire.REQUEST.decode(null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> ForkWire.RESPONSE.encode(null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> ForkWire.RESPONSE.decode(null))
                        .isInstanceOf(NullPointerException.class));
    }

    /**
     * Creates the common request value.
     *
     * @return deterministic request fixture
     */
    @NotNull
    private static ForkedDriverRequest request() {
        return new ForkedDriverRequest(
                "calc",
                "p.C",
                List.of("--x"),
                "/w",
                "/w/t",
                Map.of("A", "1"));
    }

    /**
     * Creates one request object while omitting one member.
     *
     * @param missing member to omit
     * @return request-shaped JSON object
     */
    @NotNull
    private static JsonObject requestObject(@Nullable final String missing) {
        return requestObject(missing, JsonObject.builder().put("A", "1").build(), false);
    }

    /**
     * Creates one request object with a supplied environment.
     *
     * @param missing member to omit, or {@code null}
     * @param environment environment object
     * @param unknown whether to add an unknown member
     * @return request-shaped JSON object
     */
    @NotNull
    private static JsonObject requestObject(@Nullable final String missing,
            @NotNull final JsonObject environment,
            final boolean unknown) {
        final JsonObject.Builder builder = JsonObject.builder();
        if (!"language".equals(missing)) {
            builder.put("language", "calc");
        }
        if (!"provider".equals(missing)) {
            builder.put("provider", "p.C");
        }
        if (!"arguments".equals(missing)) {
            builder.put("arguments", List.of("--x"), JsonCodecs.listOf(JsonCodecs.STRING));
        }
        if (!"workingDirectory".equals(missing)) {
            builder.put("workingDirectory", "/w");
        }
        if (!"iceReportDirectory".equals(missing)) {
            builder.put("iceReportDirectory", "/w/t");
        }
        if (!"environment".equals(missing)) {
            builder.put("environment", environment);
        }
        if (unknown) {
            builder.put("unknown", true);
        }
        return builder.build();
    }

    /**
     * Creates one response object while omitting one member.
     *
     * @param missing member to omit
     * @return response-shaped JSON object
     */
    @NotNull
    private static JsonObject responseObject(@Nullable final String missing) {
        return responseObject(missing, false);
    }

    /**
     * Creates one response object while optionally adding an unknown member.
     *
     * @param missing member to omit, or {@code null}
     * @param unknown whether to add an unknown member
     * @return response-shaped JSON object
     */
    @NotNull
    private static JsonObject responseObject(@Nullable final String missing, final boolean unknown) {
        final JsonObject.Builder builder = JsonObject.builder();
        if (!"exitCode".equals(missing)) {
            builder.put("exitCode", 0L);
        }
        if (!"errors".equals(missing)) {
            builder.put("errors", 0L);
        }
        if (!"units".equals(missing)) {
            builder.put("units", 1L);
        }
        if (!"compiled".equals(missing)) {
            builder.put("compiled", 1L);
        }
        if (!"cached".equals(missing)) {
            builder.put("cached", 0L);
        }
        if (!"stdout".equals(missing)) {
            builder.put("stdout", "");
        }
        if (!"stderr".equals(missing)) {
            builder.put("stderr", "");
        }
        if (!"droppedChars".equals(missing)) {
            builder.put("droppedChars", 0L);
        }
        if (unknown) {
            builder.put("unknown", true);
        }
        return builder.build();
    }

    /**
     * Calls the response constructor without repeating a long constructor expression in exception assertions.
     *
     * @param exitCode driver exit code
     * @param errors error count
     * @param units unit count
     * @param compiled compiled count
     * @param cached cached count
     * @param iceReport optional report path
     * @param stdout standard output
     * @param stderr standard error
     * @param droppedChars dropped text units
     * @return response value
     */
    @NotNull
    private static ForkedDriverResponse response(final int exitCode,
            final int errors,
            final int units,
            final int compiled,
            final int cached,
            @Nullable final String iceReport,
            @Nullable final String stdout,
            @Nullable final String stderr,
            final long droppedChars) {
        return new ForkedDriverResponse(
                exitCode,
                errors,
                units,
                compiled,
                cached,
                iceReport,
                stdout,
                stderr,
                droppedChars);
    }
}
