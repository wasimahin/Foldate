# Foldate release rules. Add keep rules here as libraries need them.

# Shizuku starts Foldate's shell helper by class name in its own process, so R8 never sees it being created and
# would strip it to an empty class. Keep its constructor and every method.
-keep class app.foldate.power.ShellService {
    <init>();
    *;
}
