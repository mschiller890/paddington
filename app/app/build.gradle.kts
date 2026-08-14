plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.mschiller890.paddington"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.mschiller890.paddington"
        minSdk = 28
        targetSdk = 36
        versionCode = (project.findProperty("versionCode") as String? ?: "1").toInt()
        versionName = project.findProperty("versionName") as String? ?: "1.0"
    }

    signingConfigs {
        create("paddington") {
            storeFile = rootProject.file("../paddington.keystore")
            storePassword = "paddington"
            keyAlias = "paddington"
            keyPassword = "paddington"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("paddington")
        }
        debug {
            signingConfig = signingConfigs.getByName("paddington")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        viewBinding = true
    }

    // The sesl* libraries re-package AOSP androidx modules, so exclude the
    // originals that some transitive dependencies still request.
    configurations.all {
        exclude(group = "androidx.core", module = "core")
        exclude(group = "androidx.core", module = "core-ktx")
        exclude(group = "androidx.customview", module = "customview")
        exclude(group = "androidx.coordinatorlayout", module = "coordinatorlayout")
        exclude(group = "androidx.drawerlayout", module = "drawerlayout")
        exclude(group = "androidx.viewpager2", module = "viewpager2")
        exclude(group = "androidx.viewpager", module = "viewpager")
        exclude(group = "androidx.appcompat", module = "appcompat")
        exclude(group = "androidx.fragment", module = "fragment")
        exclude(group = "androidx.preference", module = "preference")
        exclude(group = "androidx.recyclerview", module = "recyclerview")
        exclude(group = "androidx.slidingpanelayout", module = "slidingpanelayout")
        exclude(group = "androidx.swiperefreshlayout", module = "swiperefreshlayout")
        // Exclude official material components lib
        exclude(group = "com.google.android.material", module = "material")
    }
}

dependencies {
    implementation(libs.oneui.design)
    implementation(libs.oneui.icons)
    compileOnly(files("libs/api-82.jar"))
}
