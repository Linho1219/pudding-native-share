plugins {
    id("com.android.application")
}

android {
    namespace = "cc.linho.pudding.nativeshare"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    enableKotlin = false

    defaultConfig {
        applicationId = "cc.linho.pudding.nativeshare"
        minSdk = 28
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
    packaging.resources.merges += "META-INF/xposed/*"
}

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
}
