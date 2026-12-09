# Reglas de R8 para el release de Migando (activado 19 nov 2026, ver arquitectura/pos-ventas.md
# "Rendimiento del POS"). Conservadoras a propósito: la meta es la velocidad de Compose, no
# exprimir el tamaño del APK.

# Para que los reportes de errores de Play digan archivo y línea.
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*
-renamesourcefileattribute SourceFile

# Modelos: se leen/escriben con Firestore (GitLive + kotlinx.serialization). Se dejan tal cual.
-keep class com.bakery.erp.model.** { *; }

# kotlinx.serialization: serializadores generados y sus companions.
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    static ** Companion;
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class **$$serializer { *; }
-keepclassmembers class * {
    *** Companion;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class **
-keep class <1>$Companion { *; }

# GitLive Firebase: delega en el SDK nativo, que trae sus propias reglas.
-keep class dev.gitlive.firebase.** { *; }

# Google Sign-In con Credential Manager.
-keep class com.google.android.libraries.identity.googleid.** { *; }
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }

# Clases opcionales que referencian librerías que no usamos.
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn javax.annotation.**
