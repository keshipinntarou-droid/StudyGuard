// トップレベル: プラグインのバージョンだけをここで宣言する
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    // Kotlin 2.0 以降は Compose コンパイラが Kotlin プラグインに同梱され、このプラグインで有効化する
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
