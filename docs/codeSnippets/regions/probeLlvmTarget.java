final LlvmTarget target = LlvmTarget.probe(clang, null);
if (target == null) {
    return "";
}
return target.header() + "define i32 @main() {\n  ret i32 0\n}\n";
