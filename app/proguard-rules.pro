# JNI 桥：native 方法按「包名_类名_方法名」查找，禁止混淆类名与方法名。
-keep class com.yangshengzhou.moline.dwg.jni.DwgBridge { *; }