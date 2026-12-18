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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.Objects;

/**
 * Renders decoded WebAssembly modules as deterministic WebAssembly text.
 *
 * <p>The printer emits the flat instruction form with two-space indentation and a final line feed. Definition order,
 * custom-section order and all numeric spellings depend only on the decoded module. {@link WatOptions} controls whether
 * an interpreted name section supplies identifiers and whether instruction lines include module-absolute byte offsets.
 * Invalid indices and types remain numeric instead of causing validation. Use
 * {@link de.splatgames.aether.nodes.wasm.validate.WasmValidator} when validity must be established.
 *
 * <h2>Usage</h2>
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmWatPrinter :
 * final DecodedModule module = WasmReader.read(binary.bytes(), WasmFeatures.wasm3()).moduleOrThrow();
 * return WatPrinter.toString(module, WatOptions.defaults());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Bounds</h2>
 *
 * <p>Rendering is linear in the decoded module and emitted text. A binary local group can declare billions of locals in
 * a few bytes, so declared locals are capped after accounting for the function's printed parameters. All parameters are
 * printed, and at most {@link #MAX_PRINTED_LOCALS} parameters plus declared locals are represented when the parameter
 * count does not itself exceed that bound. A comment gives the omitted count; a function truncated this way is
 * intentionally not valid WebAssembly text. Indentation stops
 * growing at {@link #MAX_INDENT_DEPTH}, while instructions continue to be emitted. Cancellation is polled at entry,
 * before each function and after bounded units of other work.
 *
 * <p>{@link #toString(DecodedModule, WatOptions)} accumulates the complete result in memory and can therefore end in
 * {@link OutOfMemoryError} for an output too large for a {@link StringBuilder}. The streaming {@link #print} overloads
 * avoid that additional complete copy.
 *
 * <p>For valid, canonically encoded modules, the emitted text converts back to the same bytes. Explicit singleton
 * recursion groups and explicit zero table or memory indices use their shorter text forms and are intentionally not
 * byte-preserving. With {@link WatOptions#names()} enabled, identifiers replace the first decoded name section, so its
 * bytes are also intentionally not reproduced.
 *
 * <h2>Thread safety</h2>
 *
 * <p>The printer is stateless and thread-safe. Concurrent calls may render the same immutable module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WatOptions
 * @see WasmReader
 */
public final class WatPrinter {

    /**
     * Maximum parameters-plus-declared-locals budget applied to declared locals after all parameters print.
     */
    public static final int MAX_PRINTED_LOCALS = 50_000;

    /**
     * Maximum nesting depth that contributes additional indentation.
     */
    public static final int MAX_INDENT_DEPTH = 64;

    /**
     * Prevents construction of the static namespace.
     */
    private WatPrinter() {
        throw new AssertionError("no instances");
    }

    /**
     * Writes one module using no cancellable token.
     *
     * <p>An {@link IOException} from {@code out} is passed through unchanged. Characters already appended remain in the
     * destination after an output failure.
     *
     * @param module decoded module to render
     * @param options rendering options
     * @param out destination that receives the text
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if {@code out} rejects output
     * @see #print(DecodedModule, WatOptions, Appendable, Cancellation)
     */
    @Blocking
    public static void print(@NotNull final DecodedModule module,
            @NotNull final WatOptions options,
            @NotNull final Appendable out) throws IOException {
        print(module, options, out, Cancellation.NONE);
    }

    /**
     * Writes one module while observing cooperative cancellation.
     *
     * <p>An {@link IOException} from {@code out} and a
     * {@link de.splatgames.aether.nodes.control.CancelledException} from {@code cancellation} are passed through
     * unchanged. Characters already appended remain in the destination after either failure. Cancellation observed by
     * the entry poll appends nothing.
     *
     * @param module decoded module to render
     * @param options rendering options
     * @param out destination that receives the text
     * @param cancellation cooperative cancellation token
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if {@code out} rejects output
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Blocking
    public static void print(@NotNull final DecodedModule module,
            @NotNull final WatOptions options,
            @NotNull final Appendable out,
            @NotNull final Cancellation cancellation) throws IOException {
        final DecodedModule checkedModule = Objects.requireNonNull(module, "module");
        final WatOptions checkedOptions = Objects.requireNonNull(options, "options");
        final Appendable checkedOut = Objects.requireNonNull(out, "out");
        final Cancellation checkedCancellation = Objects.requireNonNull(cancellation, "cancellation");
        checkedCancellation.checkCancelled();
        new WatWriter(checkedModule, checkedOptions, checkedOut, checkedCancellation).write();
    }

    /**
     * Returns one module as text using no cancellable token.
     *
     * @param module decoded module to render
     * @param options rendering options
     * @return complete text ending in a line feed
     * @throws NullPointerException if an argument is {@code null}
     * @throws OutOfMemoryError if the complete text does not fit in memory
     * @see #toString(DecodedModule, WatOptions, Cancellation)
     */
    @NotNull
    public static String toString(@NotNull final DecodedModule module, @NotNull final WatOptions options) {
        return toString(module, options, Cancellation.NONE);
    }

    /**
     * Returns one module as text while observing cooperative cancellation.
     *
     * @param module decoded module to render
     * @param options rendering options
     * @param cancellation cooperative cancellation token
     * @return complete text ending in a line feed
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws OutOfMemoryError if the complete text does not fit in memory
     */
    @NotNull
    public static String toString(@NotNull final DecodedModule module,
            @NotNull final WatOptions options,
            @NotNull final Cancellation cancellation) {
        final StringBuilder text = new StringBuilder();
        try {
            print(module, options, text, cancellation);
        } catch (final IOException impossible) {
            throw new AssertionError("StringBuilder rejected output", impossible);
        }
        return text.toString();
    }
}
