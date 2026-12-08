# Reelix R8 kuralları
# Uygulama reflection kullanmıyor; kütüphaneler kendi kurallarını getiriyor.
# Hata ayıklama için satır numaralarını koru.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# OkHttp / Okio isteğe bağlı platform sınıfları
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
