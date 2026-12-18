try (CancellationSource source = CancellationSource.create()) {
    source.cancel();
    final TreeShape<Integer> chain = value -> value < 2_000 ? List.of(value + 1) : List.of();
    final Traversal<Integer> cancellable = Traversal.over(chain).withCancellation(source.token());
    int seen = 0;
    try {
        for (final int ignored : cancellable.preorder(0)) {
            seen++;
        }
    } catch (final CancelledException ignored) {
        return seen;
    }
    return seen;
}
