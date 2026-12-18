(module
  (type (;0;) (func (result i64)))
  (func $main (;0;) (type 0) (result i64)
    (local i64 i64)
    i64.const 9223372036854775807
    local.set 0
    i64.const 1
    local.set 1
    local.get 0
    local.get 1
    i64.add
    local.set 1
    local.get 1
    return
  )
  (export "main" (func $main))
)
