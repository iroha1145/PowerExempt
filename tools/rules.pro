# 由 Shizuku 和 app_process 按类名启动
-keep class local.powerexempt.app.QueryService { <init>(); }
-keep class local.powerexempt.app.CommandProcess { public static void main(java.lang.String[]); }
-keep class local.powerexempt.app.Resident { public static void main(java.lang.String[]); }
# ViewModel 由系统库反射创建
-keep class local.powerexempt.app.Session { <init>(android.app.Application); }
# R8 的 JVM 后端在字符串拼接的 invokedynamic 中仍会引用这两个原始类型。
# 两种产物都保留实际接口，压缩测试不再用空接口替代它们。
-keep interface androidx.compose.ui.layout.MultiContentMeasurePolicy
-keep interface androidx.compose.ui.text.Paragraph
# 安卓工程自带的 proguard-android.txt 里的几条，这里不用 Gradle，要自己写。
# 应用在后台被系统回收后再打开，系统按名字找 CREATOR 和 values() 来恢复界面状态，少了就闪退。
-keepclassmembers class * implements android.os.Parcelable { public static final ** CREATOR; }
-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
# 堆栈里留着行号
-keepattributes SourceFile,LineNumberTable
-dontwarn javax.annotation.**
-dontwarn org.jetbrains.annotations.**
-dontwarn androidx.window.extensions.**
-dontwarn androidx.window.sidecar.**
