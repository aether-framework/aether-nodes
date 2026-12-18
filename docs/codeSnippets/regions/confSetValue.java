@NotNull
public static SyntaxEdit setValue(@NotNull final SyntaxTree tree, @NotNull final ConfViews.Entry entry,
                                  @NotNull final String value) {
    Objects.requireNonNull(tree, "tree");
    Objects.requireNonNull(entry, "entry");
    Objects.requireNonNull(value, "value");
    final SyntaxToken old = entry.value();
    if (old == null) {
        throw new IllegalArgumentException("entry has no value to replace");
    }
    if (value.isEmpty() || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0
            || horizontalBlank(value.charAt(0)) || horizontalBlank(value.charAt(value.length() - 1))) {
        throw new IllegalArgumentException("value must be one non-empty line without surrounding blanks");
    }
    final SyntaxEditor editor = SyntaxEditor.on(tree);
    editor.replace(old, old.green().withTokenText(value));
    return editor.finish();
}
