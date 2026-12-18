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

package de.splatgames.aether.nodes.ir.cfg;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Writes deterministic human-readable dumps of control-flow graphs.
 *
 * <p>Live blocks appear in ascending identifier order. A block header is its name, optional comma-separated parameter
 * names in parentheses, a colon and {@code '\n'}. Every instruction line starts with two spaces, followed by zero,
 * one or several comma-separated result names and {@code " = "} when results exist, then the language body supplied
 * by {@link InstructionPrinter} and {@code '\n'}. Output always uses LF and ends with LF because the entry block is
 * permanent. All value names are resolved through pending aliases.
 *
 * <p>The CFG stays unchanged throughout printing. A changed {@link Cfg#version()} causes
 * {@link ConcurrentModificationException}. Work is linear in live blocks, instructions and printed results; the
 * operation walks a model already held in memory and has no cancellation overload. The utility itself has no state and
 * is safe to call from any thread whose CFG is confined to that thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InstructionPrinter
 */
public final class CfgPrinter {

    /**
     * Prevents construction of the static utility.
     */
    private CfgPrinter() {
    }

    /**
     * Writes a deterministic CFG dump to an appendable.
     *
     * <p>Value identifiers outside the CFG's allocated index space retain their literal names so a structurally
     * incomplete graph remains printable for diagnosis.
     *
     * @param <I> the language-defined instruction type
     * @param cfg the unchanged CFG to print
     * @param printer the language-specific instruction body printer
     * @param out the destination receiving the dump
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if {@code out} rejects appended text
     * @throws ConcurrentModificationException if the CFG version changes during printing
     */
    public static <I> void print(@NotNull final Cfg<I> cfg,
            @NotNull final InstructionPrinter<? super I> printer,
            @NotNull final Appendable out) throws IOException {
        Objects.requireNonNull(cfg, "cfg");
        Objects.requireNonNull(printer, "printer");
        Objects.requireNonNull(out, "out");
        final long expectedVersion = cfg.version();
        final Function<ValueId, String> names = value -> (value.index() < cfg.valueCapacity()
                ? cfg.resolve(value)
                : value).toString();
        for (final BlockId block : cfg.blocks()) {
            out.append(block.toString());
            final List<ValueId> parameters = cfg.parameters(block);
            if (!parameters.isEmpty()) {
                out.append('(');
                appendValues(parameters, names, out);
                out.append(')');
            }
            out.append(':').append('\n');
            for (final InstId instruction : cfg.instructions(block)) {
                out.append("  ");
                final List<ValueId> results = cfg.results(instruction);
                if (!results.isEmpty()) {
                    appendValues(results, names, out);
                    out.append(" = ");
                }
                final StringBuilder body = new StringBuilder();
                printer.print(cfg.instruction(instruction), names, body);
                requireUnchanged(cfg, expectedVersion);
                out.append(body).append('\n');
            }
        }
        requireUnchanged(cfg, expectedVersion);
    }

    /**
     * Returns a deterministic CFG dump as a string.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=cfgPrint :
     * final InstructionPrinter<DemoInst> printer = (instruction, names, out) -> {
     *     switch (instruction) {
     *         case DemoInst.Literal(final long literal) -> out.append("literal ").append(literal);
     *         case DemoInst.Add(final ValueId left, final ValueId right) ->
     *                 out.append("add ").append(names.apply(left)).append(", ").append(names.apply(right));
     *         case DemoInst.Jump(final BlockCall target) -> out.append("jump ").append(target.target());
     *         case DemoInst.Branch(final ValueId condition, _, _) ->
     *                 out.append("branch ").append(names.apply(condition));
     *         case DemoInst.Return(final ValueId returned) ->
     *                 out.append("return ").append(names.apply(returned));
     *     }
     * };
     * return CfgPrinter.toString(cfg, printer);
     * }
     * <!-- @formatter:on -->
     *
     * @param <I> the language-defined instruction type
     * @param cfg the unchanged CFG to print
     * @param printer the language-specific instruction body printer
     * @return the complete dump ending in {@code '\n'}
     * @throws NullPointerException if an argument is {@code null}
     * @throws ConcurrentModificationException if the CFG version changes during printing
     */
    @NotNull
    public static <I> String toString(@NotNull final Cfg<I> cfg,
            @NotNull final InstructionPrinter<? super I> printer) {
        final StringBuilder out = new StringBuilder();
        try {
            print(cfg, printer, out);
        } catch (final IOException failure) {
            throw new AssertionError("StringBuilder rejected appended text", failure);
        }
        return out.toString();
    }

    /**
     * Appends comma-separated alias-resolved value names.
     *
     * @param values the ordered values to append
     * @param names the alias-resolving name function
     * @param out the destination receiving names
     * @throws IOException if {@code out} rejects appended text
     */
    private static void appendValues(@NotNull final List<ValueId> values,
            @NotNull final Function<ValueId, String> names,
            @NotNull final Appendable out) throws IOException {
        for (int index = 0; index < values.size(); index++) {
            if (index != 0) {
                out.append(", ");
            }
            out.append(names.apply(values.get(index)));
        }
    }

    /**
     * Rejects a version change observed across printing.
     *
     * @param cfg the CFG whose version is checked
     * @param expectedVersion the version captured before printing
     * @throws ConcurrentModificationException if the version differs
     */
    private static void requireUnchanged(@NotNull final Cfg<?> cfg, final long expectedVersion) {
        if (cfg.version() != expectedVersion) {
            throw new ConcurrentModificationException("CFG changed during printing: " + cfg);
        }
    }
}
