final Diagnostics diagnostics = Diagnostics.create();
final ErrorReported proof = diagnostics.error(span, "expected an expression");
final DiagnosticList result = diagnostics.finish();
return result.size() + ":" + diagnostics.vouchesFor(proof);
