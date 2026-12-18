return changed
        ? PreservedAnalyses.ofSets(AnalysisSet.CFG_SHAPE)
        : PreservedAnalyses.all();
