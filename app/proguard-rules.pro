# I metodi chiamati dalla pagina web interna si trovano per nome.
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-keepattributes SourceFile,LineNumberTable
