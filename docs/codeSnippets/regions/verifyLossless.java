final TokenBuffer tokens = tokens("a + b");
final SyntaxTree tree = events(tokens).replay(GreenTreeSink.builder(tokens).build());
final List<SyntaxProblem> problems = SyntaxVerifier.verify(tree, tokens);
return problems.size();
