(module
  (type (;0;) (func (result i64)))
  (func $main (;0;) (type 0) (result i64)
    (local i64 i64 i64)
    i64.const 1
    local.set 0
    i64.const 2
    local.set 1
    i64.const 3
    local.set 2
    local.get 1
    local.get 2
    i64.mul
    local.set 2
    local.get 0
    local.get 2
    i64.add
    local.set 2
    i64.const 4
    local.set 0
    local.get 2
    local.get 0
    i64.sub
    local.set 0
    local.get 0
    return
  )
  (export "main" (func $main))
)
