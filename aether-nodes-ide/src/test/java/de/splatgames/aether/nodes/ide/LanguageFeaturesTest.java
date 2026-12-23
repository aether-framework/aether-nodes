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

import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.QuickFixPolicy;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionProvider;
import de.splatgames.aether.nodes.ide.diagnostics.DiagnosticsProvider;
import de.splatgames.aether.nodes.ide.format.FormattingProvider;
import de.splatgames.aether.nodes.ide.highlight.HighlightFilter;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.ide.highlight.HighlightProvider;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.ide.hints.InlayHintProvider;
import de.splatgames.aether.nodes.ide.navigation.DefinitionProvider;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightProvider;
import de.splatgames.aether.nodes.ide.navigation.HoverProvider;
import de.splatgames.aether.nodes.ide.navigation.ReferencesProvider;
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameProvider;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpProvider;
import de.splatgames.aether.nodes.ide.structure.DocumentLinkProvider;
import de.splatgames.aether.nodes.ide.structure.FoldingProvider;
import de.splatgames.aether.nodes.ide.structure.SymbolProvider;
import de.splatgames.aether.nodes.lex.LexOptions;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable language capability registration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LanguageFeaturesTest {

    @Test
    @DisplayName("requires a non-blank id and syntax provider")
    void requiresIdentityAndSyntax() {
        assertThatNullPointerException().isThrownBy(() -> LanguageFeatures.builder(null)).withMessage("languageId");
        assertThatIllegalArgumentException().isThrownBy(() -> LanguageFeatures.builder(" \t"))
                .withMessage("languageId must not be blank");
        assertThatIllegalStateException().isThrownBy(() -> LanguageFeatures.builder("tiny").build())
                .withMessage("a syntax provider is required: call syntax(...)");
        assertThatNullPointerException().isThrownBy(() -> LanguageFeatures.builder("tiny").syntax(null))
                .withMessage("provider");
    }

    @Test
    @DisplayName("sorts extensions and exposes exact providers")
    void exposesConfiguredCapabilities() {
        final DiagnosticsProvider diagnostics = (context, sink) -> {
            // No additional diagnostics are required for this registration test.
        };
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny", "conf", "tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics(diagnostics)
                .restartableLexer(HostTestLanguage.LEXER, HostTestLanguage.KINDS.vocabulary(),
                        HostTestLanguage.relexOptions())
                .build();

        assertThat(features.languageId()).isEqualTo("tiny");
        assertThat(features.fileExtensions()).containsExactly("conf", "tiny");
        assertThat(features.syntaxProvider()).isSameAs(HostTestLanguage.SYNTAX);
        assertThat(features.diagnosticsProvider()).isSameAs(diagnostics);
        assertThat(features.relexer()).isNotNull();
        assertThat(features.toString()).isEqualTo("LanguageFeatures[tiny, extensions=[conf, tiny]]");
        assertThatThrownBy(() -> features.fileExtensions().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("bounds capability summaries and keeps them on one line")
    void boundsCapabilitySummaries() {
        final String longId = "x".repeat(60) + "😀tail";
        final String longExtension = "a".repeat(28) + "😀tail";
        final LanguageFeatures bounded = LanguageFeatures.builder(longId)
                .fileExtensions("gamma", "epsilon", longExtension, "delta", "beta")
                .syntax(HostTestLanguage.SYNTAX)
                .build();
        final LanguageFeatures oneLine = LanguageFeatures.builder("line\r\nlanguage")
                .fileExtensions("line\nbreak")
                .syntax(HostTestLanguage.SYNTAX)
                .build();

        assertThat(bounded.toString()).isEqualTo(
                "LanguageFeatures[" + "x".repeat(60) + "..., extensions=["
                        + "a".repeat(28) + "..., beta, delta, epsilon, ... +1 more]]");
        assertThat(oneLine.toString())
                .isEqualTo("LanguageFeatures[line language, extensions=[line break]]");
    }

    @Test
    @DisplayName("reports diagnostics and selection ranges for a minimal language")
    void reportsSupportedFeatures() {
        final LanguageFeatures features = HostTestLanguage.features();

        for (final LanguageFeatures.Feature feature : LanguageFeatures.Feature.values()) {
            assertThat(features.supports(feature)).isEqualTo(
                    feature == LanguageFeatures.Feature.DIAGNOSTICS
                            || feature == LanguageFeatures.Feature.SELECTION_RANGES
                            || feature == LanguageFeatures.Feature.CODE_ACTIONS);
        }
        assertThatNullPointerException().isThrownBy(() -> features.supports(null)).withMessage("feature");
        assertThat(features.diagnosticsProvider()).isNull();
        assertThat(features.tokenClassifier()).isNull();
        assertThat(features.highlightFilter()).isNull();
        assertThat(features.highlightProvider()).isNull();
        assertThat(features.highlightLegend()).isSameAs(HighlightLegend.standard());
        assertThat(features.foldingProvider()).isNull();
        assertThat(features.symbolProvider()).isNull();
        assertThat(features.linkProvider()).isNull();
        assertThat(features.hoverProvider()).isNull();
        assertThat(features.definitionProvider()).isNull();
        assertThat(features.referencesProvider()).isNull();
        assertThat(features.documentHighlightProvider()).isNull();
        assertThat(features.completionProvider()).isNull();
        assertThat(features.completionTriggers()).isEmpty();
        assertThat(features.signatureHelpProvider()).isNull();
        assertThat(features.signatureHelpTriggers()).isEmpty();
        assertThat(features.signatureHelpRetriggers()).isEmpty();
        assertThat(features.formattingProvider()).isNull();
        assertThat(features.renameProvider()).isNull();
        assertThat(features.inlayHintProvider()).isNull();
        assertThat(features.relexer()).isNull();
    }

    @Test
    @DisplayName("registers code actions and a fix policy, and joins the announced kinds in natural order")
    void registersCodeActions() {
        final CodeActionProvider first = (context, request, diagnostics) -> List.of();
        final CodeActionProvider provider = (context, request, diagnostics) -> List.of();
        final QuickFixPolicy policy = (context, diagnostic, suggestion) -> null;
        final CodeActionKind sort = CodeActionKind.of("source.sortKeys");
        final LanguageFeatures.Builder builder = LanguageFeatures.builder("tiny").syntax(HostTestLanguage.SYNTAX);
        final LanguageFeatures plain = builder.build();

        builder.codeActions(first, Set.of(CodeActionKind.REFACTOR)).codeActions(provider, Set.of(sort));
        final LanguageFeatures withProvider = builder.build();
        final LanguageFeatures withBoth = builder.quickFixes(policy).build();

        assertThat(plain.codeActionProvider()).isNull();
        assertThat(plain.quickFixPolicy()).isNull();
        assertThat(plain.codeActionKinds()).containsExactly(CodeActionKind.QUICK_FIX);
        assertThat(withProvider.codeActionProvider()).isSameAs(provider);
        assertThat(withProvider.quickFixPolicy()).isNull();
        assertThat(withProvider.codeActionKinds()).containsExactly(CodeActionKind.QUICK_FIX, sort);
        assertThat(withBoth.quickFixPolicy()).isSameAs(policy);
        assertThat(withBoth.codeActionKinds())
                .containsExactly(CodeActionKind.QUICK_FIX, CodeActionKind.SOURCE_FIX_ALL, sort);
        assertThatThrownBy(() -> withBoth.codeActionKinds().add(CodeActionKind.SOURCE))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatNullPointerException().isThrownBy(() -> builder.codeActions(null, Set.of()))
                .withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.codeActions(provider, null)).withMessage("kinds");
        assertThatNullPointerException().isThrownBy(() -> builder.quickFixes(null)).withMessage("policy");
    }

    @Test
    @DisplayName("registers every syntax feature and validates legends eagerly")
    void registersSyntaxFeatures() {
        final HighlightKind custom = HighlightKind.custom("domain", HighlightKind.TYPE);
        final TokenClassifier classifier = kind -> HighlightKind.VARIABLE;
        final HighlightProvider highlighter = (context, range, sink) -> {
            // No token is needed for capability registration.
        };
        final FoldingProvider folding = context -> List.of();
        final SymbolProvider symbols = context -> List.of();
        final DocumentLinkProvider links = context -> List.of();
        final HoverProvider hover = (context, offset) -> null;
        final DefinitionProvider definition = (context, offset) -> List.of();
        final ReferencesProvider references = (context, offset, includeDeclaration) -> List.of();
        final DocumentHighlightProvider highlights = (context, offset) -> List.of();
        final CompletionProvider completion = (context, offset, trigger) -> CompletionList.empty(offset);
        final SignatureHelpProvider signatureHelp = (context, offset, trigger) -> null;
        final FormattingProvider formatting = (context, options) -> context.text().asString();
        final RenameProvider rename = new NoRename();
        final InlayHintProvider hints = (context, range) -> List.of();
        final LanguageFeatures.Builder builder = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .highlighting(classifier)
                .semanticHighlighting(highlighter)
                .customHighlightKinds(List.of(custom))
                .folding(folding)
                .symbols(symbols)
                .links(links)
                .hover(hover)
                .definition(definition)
                .references(references)
                .documentHighlights(highlights)
                .completion(completion)
                .signatureHelp(signatureHelp, Set.of('('))
                .formatting(formatting)
                .rename(rename)
                .inlayHints(hints);
        final LanguageFeatures features = builder.build();

        assertThat(features.tokenClassifier()).isSameAs(classifier);
        assertThat(features.highlightProvider()).isSameAs(highlighter);
        assertThat(features.highlightLegend()).isEqualTo(HighlightLegend.of(List.of(custom)));
        assertThat(features.foldingProvider()).isSameAs(folding);
        assertThat(features.symbolProvider()).isSameAs(symbols);
        assertThat(features.linkProvider()).isSameAs(links);
        assertThat(features.hoverProvider()).isSameAs(hover);
        assertThat(features.definitionProvider()).isSameAs(definition);
        assertThat(features.referencesProvider()).isSameAs(references);
        assertThat(features.documentHighlightProvider()).isSameAs(highlights);
        assertThat(features.completionProvider()).isSameAs(completion);
        assertThat(features.signatureHelpProvider()).isSameAs(signatureHelp);
        assertThat(features.formattingProvider()).isSameAs(formatting);
        assertThat(features.renameProvider()).isSameAs(rename);
        assertThat(features.inlayHintProvider()).isSameAs(hints);
        for (final LanguageFeatures.Feature feature : LanguageFeatures.Feature.values()) {
            assertThat(features.supports(feature)).as(feature.name()).isTrue();
        }
        assertThat(LanguageFeatures.builder("formatting-only")
                .syntax(HostTestLanguage.SYNTAX)
                .formatting(formatting)
                .build()
                .supports(LanguageFeatures.Feature.RANGE_FORMATTING)).isTrue();
        assertThat(LanguageFeatures.builder("semantic-only")
                .syntax(HostTestLanguage.SYNTAX)
                .semanticHighlighting(highlighter)
                .build()
                .supports(LanguageFeatures.Feature.HIGHLIGHTING)).isTrue();

        assertThatNullPointerException().isThrownBy(() -> builder.highlighting(null)).withMessage("classifier");
        assertThatNullPointerException().isThrownBy(() -> builder.semanticHighlighting(null)).withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.customHighlightKinds(null))
                .withMessage("customKinds");
        assertThatNullPointerException().isThrownBy(() -> builder.folding(null)).withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.symbols(null)).withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.links(null)).withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.hover(null)).withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.definition(null)).withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.references(null)).withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.documentHighlights(null)).withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.formatting(null)).withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.rename(null)).withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.inlayHints(null)).withMessage("provider");
        assertThatIllegalArgumentException().isThrownBy(() ->
                builder.customHighlightKinds(List.of(HighlightKind.COMMENT)));
    }

    @Test
    @DisplayName("maps every navigation and formatting feature to its own provider")
    void mapsNavigationAndFormattingProviders() {
        final HoverProvider hover = (context, offset) -> null;
        final DefinitionProvider definition = (context, offset) -> List.of();
        final ReferencesProvider references = (context, offset, includeDeclaration) -> List.of();
        final FormattingProvider formatting = (context, options) -> context.text().asString();

        assertThat(supportedFeatures(LanguageFeatures.builder("hover-only")
                .syntax(HostTestLanguage.SYNTAX)
                .hover(hover)
                .build())).containsExactlyInAnyOrder(
                LanguageFeatures.Feature.DIAGNOSTICS,
                LanguageFeatures.Feature.SELECTION_RANGES,
                LanguageFeatures.Feature.CODE_ACTIONS,
                LanguageFeatures.Feature.HOVER);
        assertThat(supportedFeatures(LanguageFeatures.builder("definition-only")
                .syntax(HostTestLanguage.SYNTAX)
                .definition(definition)
                .build())).containsExactlyInAnyOrder(
                LanguageFeatures.Feature.DIAGNOSTICS,
                LanguageFeatures.Feature.SELECTION_RANGES,
                LanguageFeatures.Feature.CODE_ACTIONS,
                LanguageFeatures.Feature.DEFINITION);
        assertThat(supportedFeatures(LanguageFeatures.builder("references-only")
                .syntax(HostTestLanguage.SYNTAX)
                .references(references)
                .build())).containsExactlyInAnyOrder(
                LanguageFeatures.Feature.DIAGNOSTICS,
                LanguageFeatures.Feature.SELECTION_RANGES,
                LanguageFeatures.Feature.CODE_ACTIONS,
                LanguageFeatures.Feature.REFERENCES,
                LanguageFeatures.Feature.DOCUMENT_HIGHLIGHTS);
        assertThat(supportedFeatures(LanguageFeatures.builder("highlights-only")
                .syntax(HostTestLanguage.SYNTAX)
                .documentHighlights((context, offset) -> List.of())
                .build())).containsExactlyInAnyOrder(
                LanguageFeatures.Feature.DIAGNOSTICS,
                LanguageFeatures.Feature.SELECTION_RANGES,
                LanguageFeatures.Feature.CODE_ACTIONS,
                LanguageFeatures.Feature.DOCUMENT_HIGHLIGHTS);
        assertThat(supportedFeatures(LanguageFeatures.builder("formatting-only")
                .syntax(HostTestLanguage.SYNTAX)
                .formatting(formatting)
                .build())).containsExactlyInAnyOrder(
                LanguageFeatures.Feature.DIAGNOSTICS,
                LanguageFeatures.Feature.SELECTION_RANGES,
                LanguageFeatures.Feature.CODE_ACTIONS,
                LanguageFeatures.Feature.FORMATTING,
                LanguageFeatures.Feature.RANGE_FORMATTING);
    }

    @Test
    @DisplayName("the last completion registration replaces provider and trigger characters together")
    void registersCompletion() {
        final CompletionProvider first = (context, offset, trigger) -> CompletionList.empty(offset);
        final CompletionProvider second = (context, offset, trigger) -> CompletionList.empty(offset);
        final Set<Character> triggers = new HashSet<>(List.of('[', '#', '.'));
        final LanguageFeatures.Builder builder = LanguageFeatures.builder("completion-only")
                .syntax(HostTestLanguage.SYNTAX)
                .completion(first, triggers);
        triggers.clear();
        final LanguageFeatures features = builder.build();

        assertThat(supportedFeatures(features)).containsExactlyInAnyOrder(
                LanguageFeatures.Feature.DIAGNOSTICS,
                LanguageFeatures.Feature.SELECTION_RANGES,
                LanguageFeatures.Feature.CODE_ACTIONS,
                LanguageFeatures.Feature.COMPLETION);
        assertThat(features.completionProvider()).isSameAs(first);
        assertThat(features.completionTriggers()).containsExactly('#', '.', '[');
        assertThatThrownBy(() -> features.completionTriggers().clear())
                .isInstanceOf(UnsupportedOperationException.class);

        final LanguageFeatures replaced = builder.completion(second).build();
        assertThat(replaced.completionProvider()).isSameAs(second);
        assertThat(replaced.completionTriggers()).isEmpty();
    }

    @Test
    @DisplayName("a signature help registration replaces provider and both sets, and a rejected one changes nothing")
    void registersSignatureHelp() {
        final SignatureHelpProvider first = (context, offset, trigger) -> null;
        final SignatureHelpProvider second = (context, offset, trigger) -> null;
        final LanguageFeatures.Builder builder = LanguageFeatures.builder("signature-only")
                .syntax(HostTestLanguage.SYNTAX)
                .signatureHelp(first, Set.of(',', '('), Set.of(')', ' '));

        assertThatNullPointerException().isThrownBy(() -> builder.signatureHelp(null, Set.of()))
                .withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.signatureHelp(second, null))
                .withMessage("triggers");
        assertThatNullPointerException().isThrownBy(() -> builder.signatureHelp(second, Set.of(), null))
                .withMessage("retriggers");
        assertThatIllegalArgumentException().isThrownBy(
                () -> builder.signatureHelp(second, Set.of('x'), Set.of('\uDE00')));
        final LanguageFeatures features = builder.build();
        assertThat(features.supports(LanguageFeatures.Feature.SIGNATURE_HELP)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.COMPLETION)).isFalse();
        assertThat(features.signatureHelpProvider()).isSameAs(first);
        assertThat(features.signatureHelpTriggers()).containsExactly('(', ',');
        assertThat(features.signatureHelpRetriggers()).containsExactly(' ', ')');

        final LanguageFeatures replaced = builder.signatureHelp(second, Set.of('<')).build();
        assertThat(replaced.signatureHelpProvider()).isSameAs(second);
        assertThat(replaced.signatureHelpTriggers()).containsExactly('<');
        assertThat(replaced.signatureHelpRetriggers()).isEmpty();
    }

    @Test
    @DisplayName("a rejected completion registration changes nothing")
    void validatesCompletion() {
        final CompletionProvider provider = (context, offset, trigger) -> CompletionList.empty(offset);
        final LanguageFeatures.Builder builder = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .completion(provider, Set.of('.'));

        assertThatNullPointerException().isThrownBy(() -> builder.completion(null)).withMessage("provider");
        assertThatNullPointerException().isThrownBy(() -> builder.completion(provider, null))
                .withMessage("triggers");
        assertThatNullPointerException().isThrownBy(() -> builder.completion(
                provider, new HashSet<>(Arrays.asList('.', null)))).withMessage("trigger character");
        assertThatIllegalArgumentException().isThrownBy(() -> builder.completion(provider, Set.of('\uD83D')))
                .withMessage("a trigger character must not be half of a surrogate pair: U+D83D");
        assertThat(builder.build().completionProvider()).isSameAs(provider);
        assertThat(builder.build().completionTriggers()).containsExactly('.');
    }

    @Test
    @DisplayName("later syntax feature registrations replace earlier values")
    void replacesSyntaxFeatures() {
        final TokenClassifier classifier = kind -> HighlightKind.VARIABLE;
        final HighlightProvider highlighter = (context, range, sink) -> {
            // No token is needed for registration replacement.
        };
        final FoldingProvider folding = context -> List.of();
        final SymbolProvider symbols = context -> List.of();
        final DocumentLinkProvider links = context -> List.of();
        final HoverProvider hover = (context, offset) -> null;
        final DefinitionProvider definition = (context, offset) -> List.of();
        final ReferencesProvider references = (context, offset, includeDeclaration) -> List.of();
        final DocumentHighlightProvider highlights = (context, offset) -> List.of();
        final FormattingProvider formatting = (context, options) -> context.text().asString();
        final HighlightKind custom = HighlightKind.custom("second", HighlightKind.TYPE);
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .highlighting(kind -> HighlightKind.TYPE)
                .highlighting(classifier)
                .semanticHighlighting((context, range, sink) -> sink.token(0, 0, HighlightKind.TYPE, 0))
                .semanticHighlighting(highlighter)
                .customHighlightKinds(List.of(HighlightKind.custom("first", HighlightKind.TYPE)))
                .customHighlightKinds(List.of(custom))
                .folding(context -> List.of())
                .folding(folding)
                .symbols(context -> List.of())
                .symbols(symbols)
                .links(context -> List.of())
                .links(links)
                .hover((context, offset) -> null)
                .hover(hover)
                .definition((context, offset) -> List.of())
                .definition(definition)
                .references((context, offset, includeDeclaration) -> List.of())
                .references(references)
                .documentHighlights((context, offset) -> List.of())
                .documentHighlights(highlights)
                .formatting((context, options) -> null)
                .formatting(formatting)
                .build();

        assertThat(features.tokenClassifier()).isSameAs(classifier);
        assertThat(features.highlightProvider()).isSameAs(highlighter);
        assertThat(features.highlightLegend()).isEqualTo(HighlightLegend.of(List.of(custom)));
        assertThat(features.foldingProvider()).isSameAs(folding);
        assertThat(features.symbolProvider()).isSameAs(symbols);
        assertThat(features.linkProvider()).isSameAs(links);
        assertThat(features.hoverProvider()).isSameAs(hover);
        assertThat(features.definitionProvider()).isSameAs(definition);
        assertThat(features.referencesProvider()).isSameAs(references);
        assertThat(features.documentHighlightProvider()).isSameAs(highlights);
        assertThat(features.formattingProvider()).isSameAs(formatting);
    }

    @Test
    @DisplayName("the last highlighting call decides the classifier and its filter together")
    void replacesClassifierWithFilter() {
        final TokenClassifier classifier = kind -> HighlightKind.VARIABLE;
        final TokenClassifier other = kind -> HighlightKind.TYPE;
        final HighlightFilter filter = (context, range) -> List.of();
        final LanguageFeatures.Builder builder = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .highlighting(classifier, filter);
        final LanguageFeatures filtered = builder.build();

        assertThat(filtered.tokenClassifier()).isSameAs(classifier);
        assertThat(filtered.highlightFilter()).isSameAs(filter);
        assertThat(filtered.supports(LanguageFeatures.Feature.HIGHLIGHTING)).isTrue();

        assertThatNullPointerException().isThrownBy(() -> builder.highlighting(null, filter))
                .withMessage("classifier");
        assertThatNullPointerException().isThrownBy(() -> builder.highlighting(other, null)).withMessage("filter");
        assertThat(builder.build().tokenClassifier()).as("a rejected call changes nothing").isSameAs(classifier);

        final LanguageFeatures unfiltered = builder.highlighting(other).build();
        assertThat(unfiltered.tokenClassifier()).isSameAs(other);
        assertThat(unfiltered.highlightFilter()).isNull();
        assertThat(filtered.highlightFilter()).as("an earlier build keeps its filter").isSameAs(filter);
    }

    /**
     * Returns the feature constants enabled by one immutable registration.
     *
     * @param features the registration to inspect
     * @return enabled feature constants in declaration order
     */
    @NotNull
    private static List<LanguageFeatures.Feature> supportedFeatures(@NotNull final LanguageFeatures features) {
        return Arrays.stream(LanguageFeatures.Feature.values()).filter(features::supports).toList();
    }

    @Test
    @DisplayName("validates extension and restartable-lexer configuration immediately")
    void validatesBuilderInputs() {
        final LanguageFeatures.Builder builder = LanguageFeatures.builder("tiny").syntax(HostTestLanguage.SYNTAX);

        assertThatNullPointerException().isThrownBy(() -> builder.fileExtensions((String[]) null))
                .withMessage("extensions");
        assertThatNullPointerException().isThrownBy(() -> builder.fileExtensions("tiny", null))
                .withMessage("extensions[1]");
        assertThatIllegalArgumentException().isThrownBy(() -> builder.fileExtensions(""))
                .withMessage("invalid file extension: ");
        assertThatIllegalArgumentException().isThrownBy(() -> builder.fileExtensions(".conf"))
                .withMessage("invalid file extension: .conf");
        assertThatIllegalArgumentException().isThrownBy(() -> builder.fileExtensions("a/b"))
                .withMessage("invalid file extension: a/b");
        assertThatIllegalArgumentException().isThrownBy(() -> builder.restartableLexer(
                        HostTestLanguage.LEXER, HostTestLanguage.KINDS.vocabulary(),
                        LexOptions.defaults().withLookahead(true)))
                .withMessage("options must record mode states: use LexOptions.withStates(table)");
        assertThatNullPointerException().isThrownBy(() -> builder.diagnostics(null)).withMessage("provider");
    }

    /**
     * Finds nothing to rename.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class NoRename implements RenameProvider {

        /**
         * Creates the provider.
         */
        private NoRename() {
        }

        /**
         * Finds no name.
         *
         * @param context ignored context
         * @param offset ignored caret
         * @return {@code null}
         */
        @Nullable
        @Override
        public RenamePreparation prepare(@NotNull final FeatureContext context, final int offset) {
            return null;
        }

        /**
         * Fails, because there is never a target.
         *
         * @param context ignored context
         * @param target ignored target
         * @param newName ignored name
         * @return nothing
         */
        @NotNull
        @Override
        public RenameResult rename(@NotNull final FeatureContext context, @NotNull final RenameTarget target,
                                   @NotNull final String newName) {
            throw new AssertionError("there is no target");
        }
    }
}
