final TokenPreprocessor cpp = TokenPreprocessor.builder(KINDS.vocabulary(), LEXER)
        .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
        .parentheses(new BracketPair(KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
        .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
        .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
        .build();
final ExpandedTokens out = cpp.run(PreprocessRequest.of(root, diagnostics), table);
