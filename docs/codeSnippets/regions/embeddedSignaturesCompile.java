Objects.requireNonNull(sources, "sources");
Objects.requireNonNull(host, "host");
Objects.requireNonNull(hostReport, "hostReport");
final SignatureResult<CompiledMethod> result = this.compiler.method(
        SignatureInput.of(sources, host, start, end), HANDLER_CONTEXT);
for (final Diagnostic diagnostic : result.diagnostics()) {
    hostReport.accept(diagnostic);
}
return result.value();
