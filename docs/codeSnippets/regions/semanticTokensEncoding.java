final SourceText text = SourceText.of("example", "ab cd\nef");
final List<HighlightToken> tokens = List.of(
        new HighlightToken(0, 2, HighlightKind.KEYWORD, 0),
        new HighlightToken(3, 5, HighlightKind.VARIABLE, 1),
        new HighlightToken(6, 8, HighlightKind.NUMBER, 0));
return SemanticTokensEncoder.encode(tokens, text, HighlightLegend.standard());
