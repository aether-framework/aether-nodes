final MergeStrategy largestInteger = context -> {
    final Definition first = context.candidates().getFirst();
    if (!(context.valueOf(first) instanceof IntegerValue(final long firstValue))) {
        final List<Definition> conflicting = List.of(first);
        return MergeOutcome.conflict(context.reportConflict(conflicting), conflicting);
    }
    Definition winner = first;
    long largest = firstValue;
    for (final Definition candidate : context.candidates().subList(1, context.candidates().size())) {
        if (!(context.valueOf(candidate) instanceof IntegerValue(final long value))) {
            final List<Definition> conflicting = List.of(candidate);
            return MergeOutcome.conflict(context.reportConflict(conflicting), conflicting);
        }
        if (value >= largest) {
            largest = value;
            winner = candidate;
        }
    }
    return MergeOutcome.winner(winner);
};
