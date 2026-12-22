# Nombres de línea para que el informe de errores se entienda
-keepattributes SourceFile,LineNumberTable
-dontobfuscate

# Shizuku crea esta clase por su nombre en otro proceso
-keep class com.lalocf.padcursor.motor.MotorServer { <init>(...); }
