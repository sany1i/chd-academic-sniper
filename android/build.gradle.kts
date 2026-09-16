// 顶层构建脚本: 只声明插件版本, 不在此处应用
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    // Kotlin 2.0 起 Compose 编译器随 Kotlin 一起发布,
    // 用这个插件就彻底免掉了"Kotlin 版本 ↔ Compose 编译器版本"对不上的老问题
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}