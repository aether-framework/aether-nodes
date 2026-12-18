final AnalysisCache<DemoFunction> analyses = AnalysisCache.create(DemoFunction::name);
final Analysis<DemoFunction, Dominators> dominators =
        CfgAnalyses.dominators(DemoFunction::cfg);
final Dominators first = analyses.get(dominators, function);
final Dominators second = analyses.get(dominators, function);
return first == second;
