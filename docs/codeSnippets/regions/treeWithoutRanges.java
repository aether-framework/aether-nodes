final TreeDumpOptions options = TreeDumpOptions.defaults()
        .withRanges(false)
        .withTrivia(false);
return Dumps.tree(tree, options);
