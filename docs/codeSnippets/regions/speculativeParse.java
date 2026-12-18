final ErrorReported proof;
try (Speculation speculation = diagnostics.speculate()) {
    proof = diagnostics.error(span, "expected a type argument");
    if (keepAlternative) {
        speculation.commit();
    }
}
return diagnostics.vouchesFor(proof);
