(module
  (type (;0;) (func (param i32)))
  (type (;1;) (func (param i32) (result i32)))
  (func (;0;) (type 1) (param i32) (result i32)
    block (result i32)
      try_table (catch 0 0)
        local.get 0
        throw 0
      end
      i32.const 0
    end
  )
  (tag (;0;) (type 0))
  (export "check" (func 0))
)
