plugins {
    alias(libs.plugins.android.application)
}

val releaseKeystore = providers.environmentVariable("WATCHTOWER_TV_KEYSTORE").orNull
val debugKeystore = providers.gradleProperty("watchtower.tv.debugKeystore").orNull

android {
    namespace = "io.github.jovalle.watchtower.remote.bootstrap"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.jovalle.watchtower.remote.bootstrap"
        minSdk = 33
        targetSdk = 36
        versionCode = providers.gradleProperty("watchtower.tv.versionCode").orElse("1").get().toInt()
        versionName = providers.gradleProperty("watchtower.tv.versionName").orElse("1.0").get()
    }

    signingConfigs {
        if (debugKeystore != null) {
            getByName("debug").storeFile = file(debugKeystore)
        }
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = providers.environmentVariable("WATCHTOWER_TV_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("WATCHTOWER_TV_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("WATCHTOWER_TV_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            merges += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        }
    }
}

dependencies {
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.87")
    implementation("org.conscrypt:conscrypt-android:2.10.0")
    testImplementation(libs.junit)
}
