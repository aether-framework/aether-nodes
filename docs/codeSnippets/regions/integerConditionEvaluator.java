final Map<String, SyntaxKind> operators = Map.ofEntries(
        Map.entry("(", KINDS.kind(Kind.L_PAREN)),
        Map.entry(")", KINDS.kind(Kind.R_PAREN)),
        Map.entry("!", KINDS.kind(Kind.BANG)),
        Map.entry("~", KINDS.kind(Kind.TILDE)),
        Map.entry("+", KINDS.kind(Kind.PLUS)),
        Map.entry("-", KINDS.kind(Kind.MINUS)),
        Map.entry("*", KINDS.kind(Kind.STAR)),
        Map.entry("/", KINDS.kind(Kind.SLASH)),
        Map.entry("%", KINDS.kind(Kind.PERCENT)),
        Map.entry("<<", KINDS.kind(Kind.SHIFT_LEFT)),
        Map.entry(">>", KINDS.kind(Kind.SHIFT_RIGHT)),
        Map.entry("<", KINDS.kind(Kind.LESS)),
        Map.entry(">", KINDS.kind(Kind.GREATER)),
        Map.entry("<=", KINDS.kind(Kind.LESS_EQUAL)),
        Map.entry(">=", KINDS.kind(Kind.GREATER_EQUAL)),
        Map.entry("==", KINDS.kind(Kind.EQUAL_EQUAL)),
        Map.entry("!=", KINDS.kind(Kind.NOT_EQUAL)),
        Map.entry("&", KINDS.kind(Kind.AMP)),
        Map.entry("^", KINDS.kind(Kind.CARET)),
        Map.entry("|", KINDS.kind(Kind.PIPE)),
        Map.entry("&&", KINDS.kind(Kind.AND_AND)),
        Map.entry("||", KINDS.kind(Kind.OR_OR)),
        Map.entry("?", KINDS.kind(Kind.QUESTION)),
        Map.entry(":", KINDS.kind(Kind.COLON)));
final IntegerConditionEvaluator.OperatorKinds kinds =
        new IntegerConditionEvaluator.OperatorKinds(
                operators,
                KindSet.of(KINDS.kind(Kind.NUMBER)),
                KindSet.of(KINDS.kind(Kind.CHAR)));
return IntegerConditionEvaluator.of(
        IntegerConditionEvaluator.IdentifierPolicy.ZERO, kinds);
