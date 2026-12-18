final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("<input>", "a + b"));
final Diagnostics diagnostics = Diagnostics.create();
final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER);
final ParseResult<Void> parsed = Parsing.parseTree(
        tokens, kind(TinyKind.ROOT), ParseOptions.tree(), diagnostics,
        TinyGrammar::new, TinyGrammar::file);
final SyntaxTree tree = parsed.replay(GreenTreeSink.builder(tokens).build());
diagnostics.finish();
return SyntaxDump.indented(tree.root());
