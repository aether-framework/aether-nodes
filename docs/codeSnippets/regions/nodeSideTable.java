final NodeMap<Entry, Integer> depths = NodeMap.create();
traversal.walk(root, (entry, path) -> {
    if (path.depth() > 0) {
        depths.put(entry, path.depth());
    }
    return WalkControl.CONTINUE;
});
return depths.freeze();
