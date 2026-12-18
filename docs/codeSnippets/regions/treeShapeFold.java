final Traversal<Entry> traversal = Traversal.over(Entry::children);
final long total = traversal.fold(root, (entry, childTotals) -> {
    long sum = entry.size();
    for (final long childTotal : childTotals) {
        sum += childTotal;
    }
    return sum;
});
return total;
