# 崩溃栈保留行号与源文件名，R8 默认会去掉
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod

# 协程 / Compose 运行时会读 Kotlin 元数据
-keep class kotlin.Metadata { *; }
-keepclassmembers class ** {
    @kotlin.Metadata <fields>;
}

# DeviceInfo 通过 Class.forName 访问的是 android.os.* 平台类，
# 平台类不参与混淆，无需 keep；这里显式忽略可选注解依赖，避免 R8 报缺失类
-dontwarn org.jetbrains.annotations.**
-dontwarn javax.annotation.**

# mochi-compose 的 R 类会同时出现在最终资源 jar 和作为 neverlink 依赖传入的
# AAR 资源 jar 中，R8 会报告重复类；实际类已由最终资源 jar 提供。
-dontwarn ui.feice.mochi.R**

-keep class me.aqnya.nekosu.neko.NekoNative { *; }

# 管理器 JNI 桥的入口在
# manager/app/src/main/cpp/jni/src/neko_jni.cpp，方法名不能混淆。
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# JNA 通过反射调用 Library 接口方法，接口与方法名不能混淆。
-keep class com.sun.jna.** { *; }
-keep class dev.ioctl.** { *; }
-keep interface dev.ioctl.** { *; }
-keep interface me.aqnya.nekosu.neko.NekoIoctl$LibC { *; }

# JNA 的 AWT 辅助类在 Android 上不可用，且实际不会调用。
-dontwarn java.awt.**
