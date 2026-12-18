case StructuredNode.Block block -> {
    if (frame.phase() == 0) {
        labels.put(block.label(), code.beginBlock(BlockType.empty()));
        stack.push(new Frame(block, 1));
        stack.push(new Frame(block.body(), 0));
    } else {
        code.end();
    }
}
case StructuredNode.Loop loop -> {
    if (frame.phase() == 0) {
        labels.put(loop.label(), code.beginLoop(BlockType.empty()));
        stack.push(new Frame(loop, 1));
        stack.push(new Frame(loop.body(), 0));
    } else {
        code.end();
    }
}
