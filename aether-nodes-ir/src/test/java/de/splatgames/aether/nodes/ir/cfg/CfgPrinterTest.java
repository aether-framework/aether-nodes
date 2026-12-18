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

import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic CFG dump layout, alias naming and failure propagation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CfgPrinterTest {

    /**
     * Literal canonical loop dump shared by inline and golden assertions.
     */
    @NotNull
    private static final String LOOP = """
            bb0:
              %2 = const 10
              %3 = const 0
              jump bb1(%3)
            bb1(%0):
              %4 = less %0, %2
              branch %4, bb2(), bb3(%0)
            bb2:
              %5 = const 1
              %6 = add %0, %5
              jump bb1(%6)
            bb3(%1):
              return %1
            """;

    @Test
    @DisplayName("the canonical loop matches the literal and committed golden dump")
    void printsCanonicalLoop() {
        final String actual = CfgPrinter.toString(TestInsts.loop(), TestInsts::print);

        Golden.assertMatches(
                Path.of("src/test/resources/de/splatgames/aether/nodes/ir/cfg/CfgPrinterTest/loop.txt"),
                actual);
        assertThat(actual).isEqualTo(LOOP);
    }

    @Test
    @DisplayName("an empty entry prints one header and a final LF")
    void printsEmptyEntry() {
        assertThat(CfgPrinter.toString(Cfg.create(new TestInsts()), TestInsts::print))
                .isEqualTo("bb0:\n");
    }

    @Test
    @DisplayName("multi-result and zero-result instructions receive the exact assignment prefixes")
    void printsResultPrefixes() {
        final Cfg<PrintInst> cfg = Cfg.create(new PrintSet());
        cfg.append(cfg.entry(), new PrintInst("pair", 2));
        cfg.append(cfg.entry(), new PrintInst("effect", 0));

        assertThat(CfgPrinter.toString(cfg, (instruction, names, out) -> out.append(instruction.body())))
                .isEqualTo("""
                        bb0:
                          %0, %1 = pair
                          effect
                        """);
    }

    @Test
    @DisplayName("pending aliases resolve in operands, results, parameters and block calls")
    void resolvesAliasesInPrintedNames() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId target = cfg.addBlock();
        final ValueId from = cfg.addParameter(cfg.entry());
        final ValueId to = cfg.addParameter(cfg.entry());
        cfg.addParameter(target);
        cfg.append(cfg.entry(), new TestInst.Jump(new BlockCall(target, List.of(from))));
        cfg.append(target, new TestInst.Return(from));
        cfg.alias(from, to);

        assertThat(CfgPrinter.toString(cfg, TestInsts::print)).isEqualTo("""
                bb0(%1, %1):
                  jump bb1(%1)
                bb1(%2):
                  return %1
                """);
    }

    @Test
    @DisplayName("undefined operands remain printable for structural diagnosis")
    void printsUndefinedOperands() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        cfg.append(cfg.entry(), new TestInst.Return(new ValueId(9999)));

        assertThat(CfgPrinter.toString(cfg, TestInsts::print)).isEqualTo("""
                bb0:
                  return %9999
                """);
    }

    @Test
    @DisplayName("print propagates IOException from the appendable")
    void propagatesIOException() {
        final IOException failure = new IOException("closed");

        assertThatThrownBy(() -> CfgPrinter.print(
                Cfg.create(new TestInsts()),
                TestInsts::print,
                new FailingAppendable(failure)))
                .isSameAs(failure);
    }

    @Test
    @DisplayName("mutation from an instruction printer is detected")
    void detectsConcurrentMutation() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final ValueId value = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new TestInst.Return(value));

        assertThatThrownBy(() -> CfgPrinter.toString(cfg, (instruction, names, out) -> {
            out.append("return");
            cfg.addBlock();
        }))
                .isInstanceOf(ConcurrentModificationException.class)
                .hasMessageContaining("CFG changed during printing");
    }

    @Test
    @DisplayName("printer entry points reject null arguments")
    void rejectsNulls() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CfgPrinter.toString(null, TestInsts::print))
                        .withMessage("cfg"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CfgPrinter.toString(cfg, null))
                        .withMessage("printer"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CfgPrinter.print(cfg, TestInsts::print, null))
                        .withMessage("out"));
    }

    /**
     * Defines a printable instruction with configurable result arity.
     *
     * @param body the printed body text
     * @param results the result count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PrintInst(@NotNull String body, int results) {
    }

    /**
     * Adapts result-only print instructions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PrintSet implements InstructionSet<PrintInst> {

        /**
         * Returns the configured result count.
         *
         * @param instruction the instruction to inspect
         * @return its result count
         */
        @Override
        public int resultCount(@NotNull final PrintInst instruction) {
            return instruction.results();
        }

        /**
         * Returns no operands.
         *
         * @param instruction the instruction to inspect
         * @return an empty list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<ValueId> operands(@NotNull final PrintInst instruction) {
            return List.of();
        }

        /**
         * Reports that print instructions do not terminate.
         *
         * @param instruction the instruction to inspect
         * @return {@code false}
         */
        @Override
        public boolean isTerminator(@NotNull final PrintInst instruction) {
            return false;
        }

        /**
         * Returns no successors.
         *
         * @param instruction the instruction to inspect
         * @return an empty list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<BlockCall> successors(@NotNull final PrintInst instruction) {
            return List.of();
        }

        /**
         * Retains the value-free instruction by identity.
         *
         * @param instruction the instruction to rebuild
         * @param mapping the unused mapping
         * @return {@code instruction}
         */
        @NotNull
        @Override
        public PrintInst mapValues(@NotNull final PrintInst instruction,
                @NotNull final UnaryOperator<ValueId> mapping) {
            return instruction;
        }

        /**
         * Rejects successor rebuilding for a non-terminator.
         *
         * @param instruction the instruction to rebuild
         * @param successors the replacement calls
         * @return no value because the method always throws
         * @throws IllegalArgumentException always
         */
        @NotNull
        @Override
        public PrintInst withSuccessors(@NotNull final PrintInst instruction,
                @NotNull @Unmodifiable final List<BlockCall> successors) {
            throw new IllegalArgumentException("print instruction is not a terminator");
        }
    }

    /**
     * Throws one supplied checked failure from every append operation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingAppendable implements Appendable {

        /**
         * Stores the failure propagated from every method.
         */
        @NotNull
        private final IOException failure;

        /**
         * Creates a failing destination.
         *
         * @param failure the failure to throw
         */
        private FailingAppendable(@NotNull final IOException failure) {
            this.failure = failure;
        }

        /**
         * Throws the configured failure.
         *
         * @param csq ignored text
         * @return no value because the method always throws
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence csq) throws IOException {
            throw this.failure;
        }

        /**
         * Throws the configured failure.
         *
         * @param csq ignored text
         * @param start ignored start
         * @param end ignored end
         * @return no value because the method always throws
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence csq, final int start, final int end) throws IOException {
            throw this.failure;
        }

        /**
         * Throws the configured failure.
         *
         * @param c ignored character
         * @return no value because the method always throws
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(final char c) throws IOException {
            throw this.failure;
        }
    }
}
