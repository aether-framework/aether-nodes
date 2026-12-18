final List<String> names = new ArrayList<>();
traversal.walk(root, (entry, path) -> {
    names.add(entry.name());
    return entry.name().equals("docs") ? WalkControl.SKIP_CHILDREN : WalkControl.CONTINUE;
});
return List.copyOf(names);
