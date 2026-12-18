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

package de.splatgames.aether.nodes.wasm.text;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.DecodeResult;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.validate.WasmValidator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes WAT rendering for totality, determinism, bounded output and independent parseability.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatPrinterFuzzTest {

    /**
     * Fixed output allowance independent of binary input length.
     */
    private static final long OUTPUT_ALLOWANCE = 4L * 1_024 * 1_024;

    /**
     * Maximum permitted output growth per input byte.
     */
    private static final long OUTPUT_FACTOR = 64;

    /**
     * Committed regression seed names.
     */
    private static final List<String> SEEDS = List.of(
            "empty-module",
            "all-sections",
            "gc-types",
            "exceptions",
            "simd",
            "names",
            "custom-placements",
            "deep-blocks",
            "locals-bomb",
            "duplicate-names");

    @FuzzTest
    @EnabledIfEnvironmentVariable(named = "JAZZER_FUZZ", matches = "1")
    void printNeverThrows(@NotNull final byte[] data) {
        check(data);
    }

    @Test
    @DisplayName("committed printer seeds remain deterministic and bounded")
    void seedsStayPrintable() throws IOException {
        assertAll(SEEDS.stream().<org.junit.jupiter.api.function.Executable>map(name -> () -> check(readSeed(name))));
    }

    /**
     * Applies printer invariants to one arbitrary binary.
     *
     * @param data arbitrary module bytes
     */
    private static void check(@NotNull final byte[] data) {
        final DecodeResult result = WasmReader.read(data, WasmFeatures.wasm3());
        final DecodedModule module = result.module();
        if (module == null) {
            return;
        }
        final long limit = OUTPUT_FACTOR * data.length + OUTPUT_ALLOWANCE;
        final List<WatOptions> variants = List.of(
                WatOptions.defaults(),
                WatOptions.defaults().withNames(false),
                WatOptions.defaults().withOffsets(true),
                WatOptions.defaults().withNames(false).withOffsets(true));
        String oracleText = null;
        for (final WatOptions options : variants) {
            final PrintResult first = print(module, options, limit);
            final PrintResult second = print(module, options, limit);
            assertThat(second.complete()).isEqualTo(first.complete());
            if (first.complete()) {
                assertThat(second.text()).isEqualTo(first.text());
                assertThat(first.text()).endsWith(")\n");
                if (!options.names() && !options.offsets()) {
                    oracleText = first.text();
                }
            }
        }
        if (oracleText != null
                && module.customSections().isEmpty()
                && WasmValidator.validate(module, WasmFeatures.wasm3()).isEmpty()) {
            assertThat(ChicoryOracle.wat(oracleText)).isNotEmpty();
        }
    }

    /**
     * Prints into a bounded string destination.
     *
     * @param module decoded module
     * @param options printer options
     * @param limit maximum accepted character count
     * @return complete text or a bounded marker result
     */
    @NotNull
    private static PrintResult print(@NotNull final DecodedModule module,
            @NotNull final WatOptions options,
            final long limit) {
        final BoundedAppendable out = new BoundedAppendable(limit);
        try {
            WatPrinter.print(module, options, out);
            return new PrintResult(true, out.text());
        } catch (final OutputLimitException bounded) {
            return new PrintResult(false, "");
        } catch (final IOException unexpected) {
            throw new AssertionError("unexpected append failure", unexpected);
        }
    }

    /**
     * Reads one committed Jazzer seed.
     *
     * @param name seed file name
     * @return exact seed bytes
     * @throws IOException if the seed is missing or unreadable
     */
    private static byte @NotNull [] readSeed(@NotNull final String name) throws IOException {
        final String path = "/de/splatgames/aether/nodes/wasm/text/"
                + "WatPrinterFuzzTestInputs/printNeverThrows/" + name;
        try (final InputStream input = WatPrinterFuzzTest.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IOException("missing seed resource " + path);
            }
            return input.readAllBytes();
        }
    }

    /**
     * Carries a bounded rendering result.
     *
     * @param complete whether rendering reached the module terminator
     * @param text complete text, or the empty string when bounded
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PrintResult(boolean complete, @NotNull String text) {
    }

    /**
     * Retains text until a configured character limit is exceeded.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BoundedAppendable implements Appendable {

        /**
         * Maximum accepted character count.
         */
        private final long limit;

        /**
         * Retained characters below the limit.
         */
        @NotNull
        private final StringBuilder text = new StringBuilder();

        /**
         * Creates one bounded destination.
         *
         * @param limit non-negative character limit
         */
        private BoundedAppendable(final long limit) {
            this.limit = limit;
        }

        /**
         * Appends one sequence when it fits.
         *
         * @param csq sequence, with {@code null} represented as {@code "null"}
         * @return this destination
         * @throws OutputLimitException if the append would exceed the limit
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence csq) throws OutputLimitException {
            final CharSequence actual = csq == null ? "null" : csq;
            appendChecked(actual, 0, actual.length());
            return this;
        }

        /**
         * Appends one sequence range when it fits.
         *
         * @param csq sequence, with {@code null} represented as {@code "null"}
         * @param start first included index
         * @param end first excluded index
         * @return this destination
         * @throws OutputLimitException if the append would exceed the limit
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence csq, final int start, final int end)
                throws OutputLimitException {
            final CharSequence actual = csq == null ? "null" : csq;
            appendChecked(actual, start, end);
            return this;
        }

        /**
         * Appends one character when it fits.
         *
         * @param character character to append
         * @return this destination
         * @throws OutputLimitException if the append would exceed the limit
         */
        @NotNull
        @Override
        public Appendable append(final char character) throws OutputLimitException {
            if ((long) this.text.length() + 1 > this.limit) {
                throw new OutputLimitException();
            }
            this.text.append(character);
            return this;
        }

        /**
         * Applies one range append after checking the configured bound.
         *
         * @param sequence source sequence
         * @param start first included index
         * @param end first excluded index
         * @throws OutputLimitException if the append would exceed the limit
         */
        private void appendChecked(@NotNull final CharSequence sequence,
                final int start,
                final int end) throws OutputLimitException {
            if ((long) this.text.length() + end - start > this.limit) {
                throw new OutputLimitException();
            }
            this.text.append(sequence, start, end);
        }

        /**
         * Returns all retained text.
         *
         * @return complete retained text
         */
        @NotNull
        private String text() {
            return this.text.toString();
        }
    }

    /**
     * Marks the expected bounded-output stop condition.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OutputLimitException extends IOException {

        /**
         * Serialization identifier.
         */
        private static final long serialVersionUID = 1L;
    }
}
