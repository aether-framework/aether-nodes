final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(SourceText.of("main.c", "ADD(1,2)"));
final Diagnostics diagnostics = Diagnostics.create();
final TokenPreprocessor cpp = TokenPreprocessor.builder(VOCABULARY, LEXER)
        .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
        .parentheses(new BracketPair(KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
        .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
        .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
        .build();
final ExpandedTokens out = cpp.run(
        PreprocessRequest.of(root, diagnostics), MacroTable.of(List.of(functionMacroOf())));
return out.toTokenBuffer(KINDS.kind(Kind.WHITESPACE)).unit().text().asString();
