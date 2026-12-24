Compile-time stand-ins for the stock classes the VW/Skoda wheel-zoom jar names
in its bytecode (the superclass, the handle() signature and the constructor
descriptor), with only those members and no stock code. They are never
packaged: on the unit the real classes in lsd.jxe are used. Everything else
in the stock navigation is reached by name through reflection.
`tests/vwwheelzoom_check.sh` checks the jar against a converted stock lsd.jar.
