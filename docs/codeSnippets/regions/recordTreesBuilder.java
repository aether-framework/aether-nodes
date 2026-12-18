final RecordTrees<Expr> trees = RecordTrees.builder(Expr.class)
        .lookup(MethodHandles.publicLookup())
        .lookup(MethodHandles.lookup())
        .leafType(Span.class)
        .build();
return trees;
