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
package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.ide.internal.FeatureOperations;
import de.splatgames.aether.nodes.ide.signature.Signature;
import de.splatgames.aether.nodes.ide.signature.SignatureHelp;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpProvider;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies signature help requests: the active parameter, overloads, failures and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AnalysisSignatureHelpTest {

    /**
     * File used by every test.
     */
    @NotNull
    private static final VfsPath PATH = VfsPath.of("mem:///call.tiny");

    @ParameterizedTest
    @CsvSource(delimiter = ';', textBlock = """
            |clamp(1)           ; none
            clamp|(1)           ; none
            clamp(|1)           ; clamp(a, b, c) 0
            clamp(1,| 2)        ; clamp(a, b, c) 1
            clamp(1, 2, 3|)     ; clamp(a, b, c) 2
            clamp(1, 2, 3, |)   ; clamp(a, b, c) none
            clamp(max(1,|), 2)  ; max(a, b) 1
            clamp(max(1, 2),|)  ; clamp(a, b, c) 1
            clamp(1)|           ; none
            """)
    @DisplayName("the active parameter follows the caret through commas and nested calls")
    void followsCaret(@NotNull final String marked, @NotNull final String expected) {
        final int caret = marked.indexOf('|');
        try (AnalysisHost host = open(calls(), marked.replace("|", ""))) {
            final SignatureHelp help = help(host, caret, SignatureHelpTrigger.invoked());

            assertThat(help == null ? "none" : help.signatures().get(help.activeSignature()).label() + ' '
                    + (help.activeParameter() == null ? "none" : help.activeParameter())).isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("the overload the user picked stays active when the provider looks at the trigger")
    void keepsOverload() {
        final List<Signature> overloads = List.of(signature("f", 1), signature("f", 2));
        final SignatureHelpProvider provider = (context, offset, trigger) -> {
            int active = 0;
            for (int index = 0; index < overloads.size(); index++) {
                if (overloads.get(index).label().equals(trigger.activeSignature())) {
                    active = index;
                }
            }
            return SignatureHelp.of(overloads, active);
        };
        try (AnalysisHost host = open(provider, "f(")) {
            assertThat(help(host, 2, SignatureHelpTrigger.invoked()).activeSignature()).isZero();
            assertThat(help(host, 2, SignatureHelpTrigger.contentChange().withRetrigger(true)
                    .withActiveSignature("f(a, b)")).activeSignature()).isEqualTo(1);
            assertThat(help(host, 2, SignatureHelpTrigger.contentChange().withRetrigger(true)
                    .withActiveSignature("gone")).activeSignature()).isZero();
        }
    }

    @Test
    @DisplayName("without a provider and above the text limit there is no help")
    void answersNullWithoutProvider() {
        try (AnalysisHost host = AnalysisHost.builder(LanguageFeatures.builder("none")
                .syntax(HostTestLanguage.SYNTAX).build()).build()) {
            change(host, "f(");
            assertThat(help(host, 2, SignatureHelpTrigger.invoked())).isNull();
        }
        try (AnalysisHost host = AnalysisHost.builder(features(calls()))
                .limits(IdeLimits.defaults().withMaxDocumentLength(7)).build()) {
            change(host, "clamp(1");
            assertThat(help(host, 7, SignatureHelpTrigger.invoked())).isNotNull();
            change(host, "clamp(12");
            assertThat(help(host, 7, SignatureHelpTrigger.invoked())).isNull();
        }
    }

    @Test
    @DisplayName("a failing provider is a query failure labelled ide.signatureHelp, and its context is dead")
    void labelsFailures() {
        final AtomicReference<FeatureContext> kept = new AtomicReference<>();
        final IllegalStateException failure = new IllegalStateException("broken");
        try (AnalysisHost host = open((context, offset, trigger) -> {
            kept.set(context);
            throw failure;
        }, "a")) {
            assertThatThrownBy(() -> help(host, 0, SignatureHelpTrigger.invoked()))
                    .isInstanceOfSatisfying(QueryFailedException.class, exception -> {
                        assertThat(exception.failedFrame().query()).isSameAs(FeatureOperations.SIGNATURE_HELP);
                        assertThat(exception.failedFrame().description())
                                .isEqualTo("ide.signatureHelp of mem:///call.tiny");
                        assertThat(exception).hasCause(failure);
                    });
            assertThatIllegalStateException().isThrownBy(() -> kept.get().text());
            assertThat(host.openSnapshots()).isZero();
        }
    }

    @Test
    @DisplayName("a cancelled request ends inside the provider")
    void observesCancellation() {
        try (CancellationSource source = CancellationSource.create();
             AnalysisHost host = open((context, offset, trigger) -> {
                 source.cancel();
                 context.cancellation().checkCancelled();
                 throw new AssertionError("cancellation was not observed");
             }, "a")) {
            assertThatThrownBy(() -> host.snapshot().signatureHelp(
                    position(host, 0), SignatureHelpTrigger.invoked(), source.token()))
                    .isInstanceOfSatisfying(QueryCancelledException.class,
                            exception -> assertThat(exception.reason()).isSameAs(CancelReason.REQUESTED));
        }
    }

    @Test
    @DisplayName("null arguments and an offset beyond the text are misuse")
    void validatesArguments() {
        try (AnalysisHost host = open(calls(), "abc")) {
            final Analysis analysis = host.snapshot();
            final FilePosition position = position(host, 0);
            final SignatureHelpTrigger trigger = SignatureHelpTrigger.invoked();

            assertThatNullPointerException().isThrownBy(() -> analysis.signatureHelp(null, trigger, Cancellation.NONE))
                    .withMessage("position");
            assertThatNullPointerException().isThrownBy(() -> analysis.signatureHelp(position, null, Cancellation.NONE))
                    .withMessage("trigger");
            assertThatNullPointerException().isThrownBy(() -> analysis.signatureHelp(position, trigger, null))
                    .withMessage("cancellation");
            assertThatIllegalArgumentException().isThrownBy(() -> help(host, 4, trigger))
                    .withMessage("signature help offset 4 is outside text length 3");
        }
    }

    /**
     * Creates a provider that knows {@code clamp} with three and {@code max} with two parameters.
     *
     * @return a new provider
     */
    @NotNull
    private static SignatureHelpProvider calls() {
        return (context, offset, trigger) -> {
            final String text = context.text().asString();
            final Deque<int[]> open = new ArrayDeque<>();
            for (int index = 0; index < offset; index++) {
                switch (text.charAt(index)) {
                    case '(' -> open.push(new int[]{index, 0});
                    case ')' -> open.pop();
                    case ',' -> open.peek()[1]++;
                    default -> {
                        // Every other character belongs to a name or an argument.
                    }
                }
            }
            if (open.isEmpty()) {
                return null;
            }
            final int[] call = open.peek();
            final Signature signature = text.startsWith("max", call[0] - 3)
                    ? signature("max", 2) : signature("clamp", 3);
            final SignatureHelp help = SignatureHelp.of(List.of(signature), 0);
            return call[1] < signature.parameters().size() ? help.withActiveParameter(call[1]) : help;
        };
    }

    /**
     * Creates a signature with the parameters {@code a}, {@code b} and so on.
     *
     * @param name name of the callable
     * @param count number of parameters
     * @return the signature
     */
    @NotNull
    private static Signature signature(@NotNull final String name, final int count) {
        final Signature.Builder result = Signature.builder().text(name + '(');
        for (int index = 0; index < count; index++) {
            result.text(index == 0 ? "" : ", ").parameter(Character.toString('a' + index));
        }
        return result.text(")").build();
    }

    /**
     * Creates a language with one signature help provider.
     *
     * @param provider the provider
     * @return language features
     */
    @NotNull
    private static LanguageFeatures features(@NotNull final SignatureHelpProvider provider) {
        return LanguageFeatures.builder("calls").syntax(HostTestLanguage.SYNTAX)
                .signatureHelp(provider, Set.of('(', ',')).build();
    }

    /**
     * Opens a host with one file.
     *
     * @param provider the provider
     * @param text text of the file
     * @return the open host
     */
    @NotNull
    private static AnalysisHost open(@NotNull final SignatureHelpProvider provider, @NotNull final String text) {
        final AnalysisHost host = AnalysisHost.builder(features(provider)).build();
        change(host, text);
        return host;
    }

    /**
     * Replaces the text of the file.
     *
     * @param host the open host
     * @param text the new text
     */
    private static void change(@NotNull final AnalysisHost host, @NotNull final String text) {
        host.apply(WorkspaceChange.builder().setOverlay(PATH, text, List.of()).build());
    }

    /**
     * Names a caret position in the file.
     *
     * @param host the open host
     * @param offset caret offset
     * @return the position
     */
    @NotNull
    private static FilePosition position(@NotNull final AnalysisHost host, final int offset) {
        return new FilePosition(host.snapshot().fileId(PATH), offset);
    }

    /**
     * Asks for signature help.
     *
     * @param host the open host
     * @param offset caret offset
     * @param trigger what made the client ask
     * @return the help, or {@code null}
     */
    @Nullable
    private static SignatureHelp help(@NotNull final AnalysisHost host, final int offset,
                                      @NotNull final SignatureHelpTrigger trigger) {
        return host.snapshot().signatureHelp(position(host, offset), trigger, Cancellation.NONE);
    }
}
