# ============================================================================
# BoxKey Vault — Release R8 保留规则
# ----------------------------------------------------------------------------
# Release 构建开启 isMinifyEnabled = true + isShrinkResources = true。
# 本项目属于"本地加密保险库"类应用：大量功能依赖 JNI、反射、运行时注解与
# 类型擦除后的泛型签名，一旦被 R8 重命名/裁剪会在真机上直接崩溃。以下规则
# 按依赖分组给出，宁可保守也不留线上崩溃面。
# ============================================================================

# ---------------------------------------------------------------------------
# 1. SQLCipher（极关键）
# ---------------------------------------------------------------------------
# SQLCipher 的 Java 层通过 JNI 调用 libsqlcipher.so，原生侧按 类名/方法名
# 反射回查 Java 符号（如 net.sqlcipher.database.SQLiteDatabase 的 native 方法、
# net.zetetic 的入口类、异常类型与回调）。任何混淆都会导致
# UnsatisfiedLinkError / NoSuchMethodError，且发生在打开数据库的第一时间、
# 用户数据已加密之后，属于不可恢复故障。
-keep class net.zetetic.** { *; }
-keep class net.sqlcipher.** { *; }

# JNI 规范要求：被 native 声明所绑定的方法名必须原样保留，否则
# RegisterNatives / 符号查找失败。对所有依赖的 native 方法统一兜底。
-keepclasseswithmembernames class * {
    native <methods>;
}

# 保留 native 方法所在类的类名（JNI 的 FindClass 常以字符串形式持有类名）
-keepclasseswithmembers,includedescriptorclasses class * {
    native <methods>;
}

# SQLCipher 加载 .so 时会读取 Build 信息与包名相关类，避免被内联裁剪
-keep class net.sqlcipher.database.SQLiteDatabase { *; }
-keep class net.sqlcipher.database.SQLiteStatement { *; }
-keep class net.sqlcipher.CursorWindow { *; }

# ---------------------------------------------------------------------------
# 2. Room：数据库、实体、DAO、TypeConverter
# ---------------------------------------------------------------------------
# Room 在编译期（KSP）生成 *_Impl 实现，运行期由 RoomDatabase 通过
# Class.forName("..._Impl") 反射实例化；实体字段通过生成的
# Cursor 读取代码按列名访问，DAO 方法在生成代码里以静态调用出现，
# 但实体/DAO 的注解与泛型签名仍需保留以供校验。
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.boxkey.vault.data.db.** { *; }
-dontwarn androidx.room.paging.**

# Room 生成类的构造器签名（<init>(android.content.Context) 等）由反射查找
-keepclassmembers class * extends androidx.room.RoomDatabase {
    public <init>(...);
}
# TypeConverter 通过注解反射发现，保留注解与其所在类
-keep @androidx.room.TypeConverter class * { *; }
-keepclassmembers class * {
    @androidx.room.TypeConverter <methods>;
}
-keep @androidx.room.TypeConverters class * { *; }

# ---------------------------------------------------------------------------
# 3. CameraX & ZXing
# ---------------------------------------------------------------------------
# CameraX 内部通过 Camera2 的 CameraCharacteristics / 厂商扩展键做反射兼容，
# 并依赖 androidx.camera.core 的 UseCase 子类与配置类名做实例化。
# ZXing core 为纯 Java 解码库，含按类名加载的 Reader/HintType 与位运算查表，
# 保守整体保留。
-keep class androidx.camera.** { *; }
-keep class com.google.zxing.** { *; }

# ---------------------------------------------------------------------------
# 4. Biometric
# ---------------------------------------------------------------------------
# androidx.biometric 通过反射探测厂商 BiometricPrompt 实现与 CryptoObject 兼容层。
-keep class androidx.biometric.** { *; }

# ---------------------------------------------------------------------------
# 5. OkHttp / 网络栈
# ---------------------------------------------------------------------------
# OkHttp 在运行时按平台探测 Conscrypt / BouncyCastle / OpenJSSE / 原生 TLS，
# 缺失属正常降级路径，不应作为错误中断构建。
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# OkHttp 的 Platform 探测与 TLS 版本协商依赖可选类
-keep class okhttp3.internal.platform.** { *; }
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# ---------------------------------------------------------------------------
# 6. Kotlin Coroutines
# ---------------------------------------------------------------------------
# 协程的 Continuation 恢复依赖泛型签名（Signature 属性），
# DebugProbes / 异常栈恢复亦需内部类信息。
-keepclassmembernames class kotlinx.** {
    volatile <fields>;
}
-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# Kotlin 元数据与反射（Compose 编译器、协程、属性委托均依赖）
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-keepattributes RuntimeInvisibleAnnotations,RuntimeInvisibleParameterAnnotations
-keepattributes AnnotationDefault

# ---------------------------------------------------------------------------
# 7. ViewModel / Lifecycle
# ---------------------------------------------------------------------------
# ViewModelProvider 通过反射调用无参或 (Application) 构造器创建实例；
# 构造器被裁剪会抛 RuntimeException: Cannot create an instance of class ...
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>(...);
}
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}

# Compose 的 rememberSaveable / Saver 通过反射读取可保存状态
-keep class androidx.lifecycle.** { *; }
-keepclassmembers class * implements androidx.lifecycle.LifecycleObserver {
    <init>(...);
}

# ---------------------------------------------------------------------------
# 8. 通用属性与项目自身模型
# ---------------------------------------------------------------------------
# 泛型签名、内部类、闭包类名、运行时注解是本项目反射与序列化的基础。
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations

# 保留源码文件名与行号，便于线上崩溃栈定位（不影响体积）
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# 应用自身的数据模型与加密相关类：反射/序列化边界，保守保留
-keep class com.boxkey.vault.data.model.** { *; }
-keep class com.boxkey.vault.security.** { *; }

# 序列化/反序列化常依赖枚举的 values()/valueOf(String)
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Parcelable / Serializable 的 CREATOR 与 writeToParcel 反射调用
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    !static !transient <fields>;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# ---------------------------------------------------------------------------
# 9. 资源保留说明（isShrinkResources = true）
# ---------------------------------------------------------------------------
# 资源收缩只删除"代码中确实无引用"的资源。以下资源均由 Compose / Kotlin
# 代码以 R.xxx 常量直接引用，AGP 的资源引用追踪可静态识别，无需额外 keep：
#   - R.font.inter_regular / inter_semibold / inter_bold   （ui/theme/Theme.kt）
#   - R.font.jetbrains_mono_regular / jetbrains_mono_bold （ui/theme/Theme.kt）
#   - R.drawable.ic_*                                     （各 Composable 图标）
# 因此不在此处添加 -keepresources 通配规则，避免把已废弃资源重新拉回包内、
# 反而抵消本次瘦身效果。若未来新增"以字符串名动态取资源"的路径
# （如 getIdentifier("ic_xxx", ...)），再针对该前缀单独补 keep。
#
# 例外：自动填充相关资源只被系统以字符串/XML 引用（系统读取 @xml/autofill_service，
# 并以布局名 inflate RemoteViews），AGP 静态引用追踪识别不到，已在 res/raw/keep.xml
# 的 tools:keep 中显式保留，不在此重复声明。

# ---------------------------------------------------------------------------
# 10. 自动填充（Autofill Framework）
# ---------------------------------------------------------------------------
# Android 系统自动填充服务与认证页（由系统反射/PendingIntent 启动）
-keep class com.boxkey.vault.autofill.BoxKeyAutofillService { *; }
-keep class com.boxkey.vault.autofill.AutofillAuthActivity { *; }

# ---------------------------------------------------------------------------
# 11. 状态栏速填磁贴与局域网传密工作台（v0.19.0）
# ---------------------------------------------------------------------------
-keep class com.boxkey.vault.quickfill.QuickFillTileService { *; }
-keep class com.boxkey.vault.quickfill.QuickFillActivity { *; }
-keep class com.boxkey.vault.quickfill.RelayCopyReceiver { *; }
-keep class com.boxkey.vault.lan.** { *; }


