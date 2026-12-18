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

package de.splatgames.aether.nodes.preprocess.directive.internal;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Evaluates compact-script literals and records every host callback for differential tests.
 *
 * <p>Expression literals {@code T} and {@code F} are true and false; {@code I} reports {@code AN0426}. Defined-name
 * literals {@code D} and {@code U} are defined and undefined; every other value reports {@code AN0426}. Instances are
 * mutable and confined to one test run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptHost implements ConditionalHost {

    /**
     * Stores the collector receiving invalid-condition diagnostics.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Stores callback descriptions in encounter order.
     */
    @NotNull
    private final ArrayList<String> log = new ArrayList<>();

    /**
     * Stores callback-visible conditional state in encounter order.
     */
    @NotNull
    private final ArrayList<String> state = new ArrayList<>();

    /**
     * Stores the attached stack, or {@code null} when state capture is not needed.
     */
    @Nullable
    private ConditionalStack stack;

    /**
     * Creates a host reporting through one run's collector.
     *
     * @param diagnostics the open diagnostics collector
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    public ScriptHost(@NotNull final Diagnostics diagnostics) {
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /**
     * Attaches the stack whose state is captured during later callbacks.
     *
     * @param value the active conditional stack
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public void attach(@NotNull final ConditionalStack value) {
        this.stack = Objects.requireNonNull(value, "value");
    }

    /**
     * Evaluates {@code T}, {@code F}, or the invalid literal {@code I}.
     *
     * @param line the expression directive
     * @return the literal result, invalid after reporting {@code AN0426}
     */
    @NotNull
    @Override
    public Condition evaluate(@NotNull final DirectiveLine line) {
        Objects.requireNonNull(line, "line");
        this.record("evaluate", line);
        return switch (line.argumentText()) {
            case "T" -> Condition.of(true);
            case "F" -> Condition.of(false);
            default -> this.invalid(line);
        };
    }

    /**
     * Tests {@code D} as defined and {@code U} as undefined.
     *
     * @param line the defined-family directive
     * @return the definition result, invalid after reporting {@code AN0426}
     */
    @NotNull
    @Override
    public Condition isDefined(@NotNull final DirectiveLine line) {
        Objects.requireNonNull(line, "line");
        this.record("defined", line);
        return switch (line.argumentText()) {
            case "D" -> Condition.of(true);
            case "U" -> Condition.of(false);
            default -> this.invalid(line);
        };
    }

    /**
     * Records one trailing argument delegated by the stack.
     *
     * @param line the structurally valid directive line
     */
    @Override
    public void extraArgument(@NotNull final DirectiveLine line) {
        Objects.requireNonNull(line, "line");
        this.record("extra", line);
    }

    /**
     * Returns a snapshot of recorded callbacks.
     *
     * @return an unmodifiable copy in encounter order
     */
    @NotNull
    public @Unmodifiable List<String> log() {
        return List.copyOf(this.log);
    }

    /**
     * Returns a snapshot of callback-visible states.
     *
     * @return an unmodifiable copy in encounter order
     */
    @NotNull
    public @Unmodifiable List<String> state() {
        return List.copyOf(this.state);
    }

    /**
     * Records one callback and its visible conditional state when attached to a stack.
     *
     * @param operation the callback operation name
     * @param line the callback directive line
     */
    private void record(@NotNull final String operation, @NotNull final DirectiveLine line) {
        this.log.add(operation + '@' + line.line().start());
        if (this.stack != null) {
            this.state.add("active=" + this.stack.isActive()
                    + " depth=" + this.stack.depth()
                    + " opener=" + this.stack.innermostOpener());
        }
    }

    /**
     * Reports an invalid literal at its argument span.
     *
     * @param line the invalid directive
     * @return an invalid result carrying the error proof
     */
    @NotNull
    private Condition invalid(@NotNull final DirectiveLine line) {
        final ErrorReported proof = this.diagnostics.error(
                PreprocessCodes.INVALID_CONDITION,
                line.argument(),
                Arg.text("detail", line.argumentText()));
        return new Condition.Invalid(proof);
    }
}
