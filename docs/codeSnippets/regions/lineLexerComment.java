if (cx.eat('#')) {
    cx.eatWhile(COMMENT_CONTENT);
    cx.checkTextFlowControl("comment");
    return LineKind.COMMENT;
}
