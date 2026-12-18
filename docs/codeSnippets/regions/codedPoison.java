final ErrorReported proof = diagnostics.error(span, "unknown name");
final NameResult result = new NameResult.Error(proof);
return result instanceof NameResult.Error error
        && diagnostics.vouchesFor(error.proof());
