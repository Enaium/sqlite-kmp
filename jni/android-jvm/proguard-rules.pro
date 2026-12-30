# JNI looks up the Jni object and its callbacks by name; R8 must not strip
# or rename the class or its callback methods.
-keep class cn.enaium.sqlite.Jni { *; }
