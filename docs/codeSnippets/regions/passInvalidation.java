final AnalysisCache<DemoFunction> analyses = AnalysisCache.create(DemoFunction::name);
final Analysis<DemoFunction, Dominators> dominators =
        CfgAnalyses.dominators(DemoFunction::cfg);
analyses.get(dominators, function);
analyses.invalidate(function, PreservedAnalyses.none());
return analyses.cached(dominators, function) == null;
