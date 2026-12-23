@NotNull
public static LanguageFeatures features() {
    return LanguageFeatures.builder(LANGUAGE_ID)
            .fileExtensions("conf")
            .syntax((text, sources, unit, diagnostics, cancellation) -> new ParsedFile(
                    text, ConfLanguage.LANGUAGE.parse(unit, Diagnostics.create(), cancellation)))
            .diagnostics(ConfServer::diagnostics)
            .highlighting(TokenClassifier.builder()
                    .map(ConfKind.KINDS.kind(ConfKind.COMMENT), HighlightKind.COMMENT)
                    .map(ConfKind.KINDS.kind(ConfKind.KEY), HighlightKind.PROPERTY)
                    .map(ConfKind.KINDS.kind(ConfKind.VALUE_TEXT), HighlightKind.STRING)
                    .map(ConfKind.KINDS.kind(ConfKind.DIRECTIVE), HighlightKind.MACRO)
                    .build())
            .symbols(ConfServer::symbols)
            .folding(ConfServer::folding)
            .links(ConfServer::links)
            .hover(ConfServer::hover)
            .definition(ConfServer::definition)
            .formatting(ConfServer::format)
            .completion(ConfCompletion::complete, Set.of('{', '['))
            .quickFixes(ConfFixes::nameReplacement)
            .codeActions(ConfFixes::addMissingKeys, Set.of(CodeActionKind.QUICK_FIX))
            .rename(new ConfRename())
            .inlayHints(ConfInlayHints::values)
            .build();
}
