final TemplateTextMacro name = TemplateTextMacro.of("NAME", "Ada");
final TemplateTextMacro wrap = TemplateTextMacro.of(
        "wrap", List.of("value"), "<${value}>");
final TextMacroTable predefined = TextMacroTable.of(List.of(name, wrap));
return predefined;
