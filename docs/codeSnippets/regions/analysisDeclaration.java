static final Analysis<DemoFunction, Dominators> DOMINATORS =
        CfgAnalyses.dominators(DemoFunction::cfg);
