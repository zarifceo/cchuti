# kotlinx.serialization, Compose and MapLibre bring their own rules. Stack traces stay readable with the mapping file.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# Tink, behind the encrypted sign-in, refers to annotations that are only needed to compile it.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
