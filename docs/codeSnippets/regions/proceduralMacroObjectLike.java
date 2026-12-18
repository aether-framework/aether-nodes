final ProceduralMacro line = ProceduralMacro.objectLike("LINE", (invocation, out) -> {
    out.synthesized(
            KINDS.kind(Kind.NUMBER), Integer.toString(invocation.presumedLine()));
    return MacroResult.expanded();
});
final TokenPreprocessor cpp = TokenPreprocessor.builder(VOCABULARY, LEXER)
        .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
        .parentheses(new BracketPair(KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
        .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
        .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
        .macro(line)
        .build();
final ExpandedTokens out = cpp.run(PreprocessRequest.of(root, diagnostics));
