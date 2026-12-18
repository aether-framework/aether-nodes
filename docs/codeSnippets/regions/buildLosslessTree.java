final TokenBuffer tokens = tokens("a + b");
final ParseEvents events = events(tokens);
final GreenTreeSink sink = GreenTreeSink.builder(tokens).build();
final SyntaxTree tree = events.replay(sink);
return SyntaxDump.indented(tree.root());
