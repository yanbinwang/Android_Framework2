// 老 Gradle 用来给 Gradle 插件本身（构建阶段的插件）引入 classpath 依赖
buildscript {
    val objectbox = "5.4.2"
    dependencies {
        // 使用列表管理依赖 (没有上架到 [plugins.gradle.org](https://plugins.gradle.org)，不能用 plugins {} DSL + alias 的方式引入，只能用 buildscript + classpath)
        val pluginDependencies = listOf(
            "io.objectbox:objectbox-gradle-plugin:$objectbox",
//            "com.google.devtools.ksp:symbol-processing-gradle-plugin:${libs.versions.ksp}"
        )
        // 遍历列表添加依赖
        pluginDependencies.forEach {
            classpath(it)
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.devtools.ksp) apply false
    alias(libs.plugins.therouter.gradle) apply false
}