-verbose
-optimizationpasses 5

-dontwarn org.conscrypt.**
-dontwarn kotlinx.serialization.**

# Commons Compress references the optional Zstandard backend; ZIP metadata uses XZ.
-dontwarn com.github.luben.zstd.ZstdInputStream

# Please add these rules to your existing keep rules in order to suppress warnings.
# This is generated automatically by the Android Gradle plugin.
-dontwarn com.google.auto.service.AutoService
-dontwarn com.google.j2objc.annotations.RetainedWith
-dontwarn javax.lang.model.SourceVersion
-dontwarn javax.lang.model.element.AnnotationMirror
-dontwarn javax.lang.model.element.AnnotationValue
-dontwarn javax.lang.model.element.Element
-dontwarn javax.lang.model.element.ElementKind
-dontwarn javax.lang.model.element.ElementVisitor
-dontwarn javax.lang.model.element.ExecutableElement
-dontwarn javax.lang.model.element.Modifier
-dontwarn javax.lang.model.element.Name
-dontwarn javax.lang.model.element.PackageElement
-dontwarn javax.lang.model.element.TypeElement
-dontwarn javax.lang.model.element.TypeParameterElement
-dontwarn javax.lang.model.element.VariableElement
-dontwarn javax.lang.model.type.ArrayType
-dontwarn javax.lang.model.type.DeclaredType
-dontwarn javax.lang.model.type.ExecutableType
-dontwarn javax.lang.model.type.TypeKind
-dontwarn javax.lang.model.type.TypeMirror
-dontwarn javax.lang.model.type.TypeVariable
-dontwarn javax.lang.model.type.TypeVisitor
-dontwarn javax.lang.model.util.AbstractAnnotationValueVisitor8
-dontwarn javax.lang.model.util.AbstractTypeVisitor8
-dontwarn javax.lang.model.util.ElementFilter
-dontwarn javax.lang.model.util.Elements
-dontwarn javax.lang.model.util.SimpleElementVisitor8
-dontwarn javax.lang.model.util.SimpleTypeVisitor7
-dontwarn javax.lang.model.util.SimpleTypeVisitor8
-dontwarn javax.lang.model.util.Types
-dontwarn javax.tools.Diagnostic$Kind
-dontwarn com.yalantis.ucrop**
-keep class com.yalantis.ucrop** { *; }
-keep interface com.yalantis.ucrop** { *; }

-keep interface ejyrc.anony.rootService.** { *; }

# JNI bridge: native side resolves symbols by class/method name, must not be renamed
-keep class ejyrc.anony.pzqrd.Natives { *; }
-keep class ejyrc.anony.pzqrd.Natives$* { *; }

# WebView JS bridge: method names are exposed to web pages
-keepclassmembers class ejyrc.anony.pzqrd.ui.webui.** {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class ejyrc.anony.pzqrd.ui.component.GithubMarkdown {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep annotated members and serialization metadata
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature
-keep class ejyrc.anony.pzqrd.** {
    @androidx.annotation.Keep <fields>;
    @androidx.annotation.Keep <methods>;
}

# 内置文件盒：全部保留类名与成员，避免混淆/裁剪导致组件与反射失效
-keep class com.filebox.lite.** { *; }
-keep class com.filebox.lite.MainActivity$* { *; }
