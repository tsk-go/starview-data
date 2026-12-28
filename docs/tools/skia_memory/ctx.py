import glfw
def make():
  assert glfw.init(); glfw.window_hint(glfw.VISIBLE,False); w=glfw.create_window(64,64,"x",None,None); glfw.make_context_current(w); return w
