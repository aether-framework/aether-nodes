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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.report.Speculation;
import de.splatgames.aether.nodes.diagnostic.report.SuppressionProvider;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies complete collector and reporting examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReportingSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private ReportingSnippets() {
    }

    /**
     * Collects one error and validates its proof.
     *
     * @return {@code 1:true}
     */
    @NotNull
    public static String collectErrors() {
        final Span span = Span.of(0, 1, 2);
        // @formatter:off
        // @start region="collectErrors"
        final Diagnostics diagnostics = Diagnostics.create();
        final ErrorReported proof = diagnostics.error(span, "expected an expression");
        final DiagnosticList result = diagnostics.finish();
        return result.size() + ":" + diagnostics.vouchesFor(proof);
        // @end
        // @formatter:on
    }

    /**
     * Decorates an automatically emitted error.
     *
     * @return whether the returned proof is vouched for
     */
    public static boolean decoratedError() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Span span = Span.of(0, 1, 2);
        // @formatter:off
        // @start region="decoratedError"
        final ErrorReported proof = diagnostics.error(span, "invalid declaration", builder -> {
            final DiagnosticBuilder _ = builder
                    .primaryLabel("declaration starts here")
                    .note("a name is required")
                    .help("add an identifier after the keyword");
        });
        return diagnostics.vouchesFor(proof);
        // @end
        // @formatter:on
    }

    /**
     * Carries a collector proof in a typed failure value.
     *
     * @return whether the typed proof is vouched for
     */
    public static boolean codedPoison() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Span span = Span.of(0, 1, 2);
        // @formatter:off
        // @start region="codedPoison"
        final ErrorReported proof = diagnostics.error(span, "unknown name");
        final NameResult result = new NameResult.Error(proof);
        return result instanceof NameResult.Error error
                && diagnostics.vouchesFor(error.proof());
        // @end
        // @formatter:on
    }

    /**
     * Customizes the command-line policy preset.
     *
     * @return {@code 20:true}
     */
    @NotNull
    public static String policyPreset() {
        // @formatter:off
        // @start region="policyPreset"
        final DiagnosticPolicy policy = DiagnosticPolicy.COMMAND_LINE.toBuilder()
                .errorLimit(20)
                .warningsAsErrors(true)
                .level("unused", LintLevel.ALLOW)
                .build();
        return policy.errorLimit() + ":" + policy.warningsAsErrors();
        // @end
        // @formatter:on
    }

    /**
     * Suppresses one lint at an exact source anchor while retaining the same lint elsewhere.
     *
     * @return the diagnostic list containing only the warning at the other anchor
     */
    @NotNull
    public static DiagnosticList lintSuppression() {
        // @formatter:off
        // @start region="lintSuppression"
        final Span suppressed = Span.of(0, 1, 2);
        final SuppressionProvider suppressions = (code, span) ->
                span.equals(suppressed) ? LintLevel.ALLOW : LintLevel.WARN;
        final DiagnosticPolicy policy = DiagnosticPolicy.builder().suppressions(suppressions).build();
        final Diagnostics diagnostics = Diagnostics.create(policy);
        final ErrorReported _ = diagnostics.build(DiagnosticSnippets.ConfigCodes.SHADOWED_KEY, suppressed,
                Message.text("shadowed key")).emit();
        final Span retained = Span.of(0, 5, 6);
        final ErrorReported _ = diagnostics.build(DiagnosticSnippets.ConfigCodes.SHADOWED_KEY, retained,
                Message.text("shadowed key")).emit();
        return diagnostics.finish();
        // @end
        // @formatter:on
    }

    /**
     * Commits or discards one tentative error.
     *
     * @param keepAlternative whether the speculative branch survives
     * @return whether the collector vouches for the branch proof
     */
    public static boolean speculativeParse(final boolean keepAlternative) {
        final Diagnostics diagnostics = Diagnostics.create();
        final Span span = Span.of(0, 1, 2);
        // @formatter:off
        // @start region="speculativeParse"
        final ErrorReported proof;
        try (Speculation speculation = diagnostics.speculate()) {
            proof = diagnostics.error(span, "expected a type argument");
            if (keepAlternative) {
                speculation.commit();
            }
        }
        return diagnostics.vouchesFor(proof);
        // @end
        // @formatter:on
    }

    /**
     * Joins child collectors in explicit output order.
     *
     * @return worker messages in reverse creation order
     */
    @NotNull
    public static List<String> forkAndJoin() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        // @formatter:off
        // @start region="forkAndJoin"
        final Diagnostics first = diagnostics.fork();
        final Diagnostics second = diagnostics.fork();
        first.error("first worker failed");
        second.error("second worker failed");
        diagnostics.join(second);
        diagnostics.join(first);
        return diagnostics.finish().all().stream()
                .map(diagnostic -> diagnostic.message().toPlainString())
                .toList();
        // @end
        // @formatter:on
    }

    /**
     * Streams diagnostics without retaining a finished list.
     *
     * @return the one streamed message
     */
    @NotNull
    public static List<String> streamingSink() {
        // @formatter:off
        // @start region="streamingSink"
        final List<String> messages = new ArrayList<>();
        final Diagnostics diagnostics = Diagnostics.builder()
                .sink(diagnostic -> messages.add(diagnostic.message().toPlainString()))
                .retain(false)
                .build();
        diagnostics.error("missing input");
        diagnostics.finish();
        return messages;
        // @end
        // @formatter:on
    }

    /**
     * Models one typed name-resolution outcome for the proof example.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface NameResult {

        /**
         * Carries the proof attached to an error outcome.
         *
         * @param proof the collector proof
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Error(@NotNull ErrorReported proof) implements NameResult {
        }
    }
}
