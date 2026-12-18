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
import de.splatgames.aether.nodes.preprocess.UnknownDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

import static de.splatgames.aether.nodes.preprocess.PreprocessCodes.UNKNOWN_DIRECTIVE;
import static de.splatgames.aether.nodes.preprocess.PreprocessCodes.UNKNOWN_DIRECTIVE_IGNORED;

/**
 * Reports unknown active directives consistently across preprocessing engines.
 *
 * <p>Error policy emits {@code AN0420}; warning policy emits {@code AN0436}; ignore and pass-through policies emit
 * nothing. The caller decides whether pass-through text reaches output. The utility holds no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DirectiveReporting {

    /**
     * Prevents construction of the stateless utility.
     */
    private DirectiveReporting() {
    }

    /**
     * Applies the configured unknown-directive policy to one active line.
     *
     * @param diagnostics the run's open diagnostics collector
     * @param policy the configured unknown-directive policy
     * @param line the unknown active directive
     * @return an error proof for error policy or warning escalation, otherwise {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static ErrorReported unknownDirective(@NotNull final Diagnostics diagnostics,
            @NotNull final UnknownDirectivePolicy policy,
            @NotNull final DirectiveLine line) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(line, "line");
        return switch (policy) {
            case ERROR -> diagnostics.error(
                    UNKNOWN_DIRECTIVE, line.nameSpan(), Arg.code("name", line.name()));
            case WARNING -> diagnostics.report(
                    UNKNOWN_DIRECTIVE_IGNORED, line.nameSpan(), Arg.code("name", line.name()));
            case IGNORE, PASS_THROUGH -> null;
        };
    }
}
