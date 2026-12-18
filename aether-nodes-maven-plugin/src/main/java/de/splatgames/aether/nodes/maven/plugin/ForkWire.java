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
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Holds the deterministic JSON codecs shared by the Maven host and its compiler worker.
 *
 * <p>The codecs are stateless, immutable, and thread-safe. No protocol version is carried because both endpoints load
 * the same plugin artifact from one class path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ForkWire {

    /**
     * Encodes and decodes the host-to-worker invocation shape.
     */
    @NotNull
    static final JsonCodec<ForkedDriverRequest> REQUEST = new RequestCodec();

    /**
     * Encodes and decodes the worker-to-host completion shape.
     */
    @NotNull
    static final JsonCodec<ForkedDriverResponse> RESPONSE = new ResponseCodec();

    /**
     * Prevents construction of the codec holder.
     */
    private ForkWire() {
    }

    /**
     * Encodes request members in a fixed order and reconstructs validated request values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RequestCodec implements JsonCodec<ForkedDriverRequest> {

        /**
         * Creates the stateless request codec.
         */
        private RequestCodec() {
        }

        /**
         * Encodes one request with naturally ordered environment members.
         *
         * @param value request to encode
         * @return request JSON object
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final ForkedDriverRequest value) {
            Objects.requireNonNull(value, "value");
            final JsonObject.Builder environment = JsonObject.builder();
            for (final Map.Entry<String, String> entry : value.environment().entrySet()) {
                environment.put(entry.getKey(), entry.getValue());
            }
            return JsonObject.builder()
                    .put("language", value.language())
                    .put("provider", value.provider())
                    .put("arguments", value.arguments(), JsonCodecs.listOf(JsonCodecs.STRING))
                    .put("workingDirectory", value.workingDirectory())
                    .put("iceReportDirectory", value.iceReportDirectory())
                    .put("environment", environment.build())
                    .build();
        }

        /**
         * Decodes and validates one request object while ignoring unknown members.
         *
         * @param value JSON value to decode
         * @return validated request
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws JsonDecodeException if the value has the wrong shape or violates the request contract
         */
        @NotNull
        @Override
        public ForkedDriverRequest decode(@NotNull final JsonValue value) {
            Objects.requireNonNull(value, "value");
            final JsonObject object = JsonFields.requireObject(value);
            final JsonValue environmentValue = JsonFields.require(object, "environment", JsonCodecs.RAW);
            final JsonObject environmentObject;
            try {
                environmentObject = JsonFields.requireObject(environmentValue);
            } catch (final JsonDecodeException failure) {
                throw failure.within("environment");
            }
            final Map<String, String> environment = new TreeMap<>();
            for (final Map.Entry<String, JsonValue> entry : environmentObject.members().entrySet()) {
                if (!(entry.getValue() instanceof JsonString string)) {
                    throw new JsonDecodeException("expected a string")
                            .within(entry.getKey())
                            .within("environment");
                }
                environment.put(entry.getKey(), string.value());
            }
            try {
                return new ForkedDriverRequest(
                        JsonFields.require(object, "language", JsonCodecs.STRING),
                        JsonFields.require(object, "provider", JsonCodecs.STRING),
                        JsonFields.require(object, "arguments", JsonCodecs.listOf(JsonCodecs.STRING)),
                        JsonFields.require(object, "workingDirectory", JsonCodecs.STRING),
                        JsonFields.require(object, "iceReportDirectory", JsonCodecs.STRING),
                        environment);
            } catch (final IllegalArgumentException failure) {
                throw new JsonDecodeException(failure.getMessage());
            }
        }

        /**
         * Returns the stable codec label used in diagnostic text.
         *
         * @return {@code ForkWire.REQUEST}
         */
        @NotNull
        @Override
        public String toString() {
            return "ForkWire.REQUEST";
        }
    }

    /**
     * Encodes response members in a fixed order and reconstructs validated response values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ResponseCodec implements JsonCodec<ForkedDriverResponse> {

        /**
         * Creates the stateless response codec.
         */
        private ResponseCodec() {
        }

        /**
         * Encodes one response, omitting an absent internal-error report.
         *
         * @param value response to encode
         * @return response JSON object
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final ForkedDriverResponse value) {
            Objects.requireNonNull(value, "value");
            return JsonObject.builder()
                    .put("exitCode", value.exitCode())
                    .put("errors", value.errors())
                    .put("units", value.units())
                    .put("compiled", value.compiled())
                    .put("cached", value.cached())
                    .putIfNotNull("iceReport", value.iceReport(), JsonCodecs.STRING)
                    .put("stdout", value.stdout())
                    .put("stderr", value.stderr())
                    .put("droppedChars", value.droppedChars())
                    .build();
        }

        /**
         * Decodes and validates one response object while ignoring unknown members.
         *
         * @param value JSON value to decode
         * @return validated response
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws JsonDecodeException if the value has the wrong shape or violates the response contract
         */
        @NotNull
        @Override
        public ForkedDriverResponse decode(@NotNull final JsonValue value) {
            Objects.requireNonNull(value, "value");
            final JsonObject object = JsonFields.requireObject(value);
            try {
                return new ForkedDriverResponse(
                        JsonFields.require(object, "exitCode", JsonCodecs.UINT),
                        JsonFields.require(object, "errors", JsonCodecs.UINT),
                        JsonFields.require(object, "units", JsonCodecs.UINT),
                        JsonFields.require(object, "compiled", JsonCodecs.UINT),
                        JsonFields.require(object, "cached", JsonCodecs.UINT),
                        JsonFields.find(object, "iceReport", JsonCodecs.STRING),
                        JsonFields.require(object, "stdout", JsonCodecs.STRING),
                        JsonFields.require(object, "stderr", JsonCodecs.STRING),
                        JsonFields.require(object, "droppedChars", JsonCodecs.LONG));
            } catch (final IllegalArgumentException failure) {
                throw new JsonDecodeException(failure.getMessage());
            }
        }

        /**
         * Returns the stable codec label used in diagnostic text.
         *
         * @return {@code ForkWire.RESPONSE}
         */
        @NotNull
        @Override
        public String toString() {
            return "ForkWire.RESPONSE";
        }
    }
}
