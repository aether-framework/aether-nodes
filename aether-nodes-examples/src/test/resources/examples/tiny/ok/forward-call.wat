(module
  (type (;0;) (func (result i64)))
  (type (;1;) (func (param i64) (result i64)))
  (func $main (;0;) (type 0) (result i64)
    (local i64)
    i64.const 21
    local.set 0
    local.get 0
    call $twice
    local.set 0
    local.get 0
    return
  )
  (func $twice (;1;) (type 1) (param i64) (result i64)
    local.get 0
    local.get 0
    i64.add
    local.set 0
    local.get 0
    return
  )
  (export "main" (func $main))
  (export "twice" (func $twice))
)
