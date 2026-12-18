@SuppressWarnings({"rawtypes", "unchecked"})
final Attribute<Entry, Long>[] holder = new Attribute[1];
final Attribute<Entry, Long> totalSize = Attribute.of("totalSize", entry -> {
    long size = entry.size();
    for (final Entry child : entry.children()) {
        size += holder[0].get(child);
    }
    return size;
});
holder[0] = totalSize;
totalSize.computeBottomUp(root, Entry::children);
return totalSize.get(root);
