# 릴리스 빌드(R8) 규칙. JSON은 org.json(플랫폼)으로 다룬다.
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
-keepclassmembers class * extends androidx.work.ListenableWorker { <init>(...); }

# okio(의존성)가 컴파일 전용 주석(javax.annotation)을 참조한다. 실행에는 필요 없다.
-dontwarn javax.annotation.**
