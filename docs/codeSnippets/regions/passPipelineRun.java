final AnalysisCache<DemoFunction> analyses = AnalysisCache.create(DemoFunction::name);
final PassPipeline<DemoFunction> passes = PassPipeline.<DemoFunction>builder()
        .add(new RenumberNothing())
        .verifyPreserved(true)
        .build();
final PassRunResult result = passes.run(function, analyses, diagnostics);
return result.completed() ? "COMPLETED:" + result.timings().size() : "FAILED";
