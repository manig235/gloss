# 릴리스 빌드(R8) 규칙. JSON은 org.json(플랫폼)으로 다룬다.
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
-keepclassmembers class * extends androidx.work.ListenableWorker { <init>(...); }
