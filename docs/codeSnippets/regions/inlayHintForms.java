// let speed = 5minute      let speed: int = 5minute = 300 s
final InlayHint type = InlayHint.type(9, ": int");
final InlayHint unit = InlayHint.of(19, "= 300 s").withPadding(true, false);
// clamp(3, 9)              clamp(value: 3, limit: 9)
final InlayHint parameter = InlayHint.parameter(6, "value:");
