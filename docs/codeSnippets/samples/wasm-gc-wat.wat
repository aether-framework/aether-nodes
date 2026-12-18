(module
  (type (;0;) (struct (field (mut i32))))
  (type (;1;) (func (result i32)))
  (func (;0;) (type 1) (result i32)
    (local (ref 0))
    i32.const 41
    struct.new 0
    local.set 0
    local.get 0
    local.get 0
    struct.get 0 0
    i32.const 1
    i32.add
    struct.set 0 0
    local.get 0
    struct.get 0 0
  )
  (export "increment" (func 0))
)
