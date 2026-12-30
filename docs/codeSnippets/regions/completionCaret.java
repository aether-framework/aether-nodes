final CompletionItem item = CompletionItem.of("max", CompletionKind.FUNCTION)
        .withInsertText("max()")
        .withCaret(4);
return item.insertText() + " " + item.caret();
