final AnalysisCache<IrFunction> analyses = AnalysisCache.create(IrFunction::name);
final Dominators before = analyses.get(DOMINATORS, function);
final PassPipeline<IrFunction> pipeline = PassPipeline.<IrFunction>builder()
        .add(new FoldConstants())
        .verifyAfterEachPass((unit, out) -> CfgVerifier.report(unit.cfg(), unit.name(), out))
        .verifyPreserved(true)
        .build();
pipeline.run(function, analyses, diagnostics);
return analyses.cached(DOMINATORS, function) == before;
