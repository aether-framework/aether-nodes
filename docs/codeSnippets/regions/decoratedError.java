final ErrorReported proof = diagnostics.error(span, "invalid declaration", builder -> {
    final DiagnosticBuilder _ = builder
            .primaryLabel("declaration starts here")
            .note("a name is required")
            .help("add an identifier after the keyword");
});
return diagnostics.vouchesFor(proof);
