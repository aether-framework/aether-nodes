(module
  (type (;0;) (func (param i64 i64) (result i64)))
  (type (;1;) (func (result i64)))
  (func $area (;0;) (type 0) (param i64) (param i64) (result i64)
    local.get 0
    local.get 1
    i64.mul
    local.set 1
    local.get 1
    return
  )
  (func $main (;1;) (type 1) (result i64)
    (local i64 i64)
    i64.const 6
    local.set 0
    i64.const 7
    local.set 1
    local.get 0
    local.get 1
    call $area
    local.set 1
    i64.const 1
    local.set 0
    local.get 1
    local.get 0
    i64.add
    local.set 0
    i64.const 1
    local.set 1
    local.get 0
    local.get 1
    i64.sub
    local.set 1
    local.get 1
    return
  )
  (export "area" (func $area))
  (export "main" (func $main))
)
