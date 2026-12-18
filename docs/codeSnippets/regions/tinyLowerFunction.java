final Cfg<Inst> cfg = Cfg.create(INSTRUCTIONS);
LexicalEnv<LocalValue> environment = LexicalEnv.empty();
for (final Param parameter : function.parameters()) {
    final ValueId value = cfg.addParameter(cfg.entry());
    final Resolution<LocalValue> prior = environment.resolve(parameter.name(), Ns.VALUE);
    if (prior instanceof Resolution.Found<LocalValue> found) {
        final ErrorReported _ = ResolutionDiagnostics.duplicate(
                diagnostics, parameter.span(), found.symbol().span(), parameter.name());
    }
    environment = environment.with(new LocalValue(parameter.name(), parameter.span(), value));
}
for (final Let binding : function.lets()) {
    final ValueId value = lowerExpression(
            binding.value(), cfg, environment, functionScope, diagnostics, cancellation, visited);
    environment = environment.with(new LocalValue(binding.name(), binding.nameSpan(), value));
}
final Expr result = Objects.requireNonNull(function.result(), "function result");
final ValueId value = lowerExpression(
        result, cfg, environment, functionScope, diagnostics, cancellation, visited);
cfg.append(cfg.entry(), new Ret(value, result.span()));
CfgVerifier.report(cfg, function.name().text(), diagnostics);
bodies.putIfAbsent(function.name(), cfg);
