final StringBuilder trace = new StringBuilder();
final ParseTracer tracer = new TextTracer(trace);
final ParseOptions options = ParseOptions.tree().withTracer(tracer);
final Parser parser = Parser.create(tokens, options, Diagnostics.create());
final Marker root = parser.open();
parser.bump();
root.complete(kind(TinyKind.ROOT));
parser.finish();
return trace.toString();
