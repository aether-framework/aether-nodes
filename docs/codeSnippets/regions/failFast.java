final DiagnosticList diagnostics = DiagnosticList.of(List.of(
        Diagnostic.error(span, "invalid port")));
try {
    diagnostics.throwIfErrors(sources);
    return "ok";
} catch (final DiagnosticException exception) {
    return exception.getMessage();
}
