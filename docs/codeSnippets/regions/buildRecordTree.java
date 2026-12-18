final NodeFactory<TinyAst> factory = new TinyNodeFactory();
final SyntaxSink<TinyAst> sink = SyntaxSink.building(tokens, factory);
return events.replay(sink).rendering();
