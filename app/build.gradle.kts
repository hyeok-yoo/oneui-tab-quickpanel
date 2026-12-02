import java.util.Properties

plugins {
    id("com.android.application")
}

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}

fun signingProp(propKey: String, envKey: String): String? =
    keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envKey)?.takeIf { it.isNotBlank() }

android {
    namespace = "io.github.hyeokyoo.tabqp"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.hyeokyoo.tabqp"
        minSdk = 34
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
    }

    signingConfigs {
        create("release") {
            val path = signingProp("storeFile", "TABQP_KEYSTORE_PATH")
            if (path != null) {
                storeFile = file(path)
                storePassword = signingProp("storePassword", "TABQP_KEYSTORE_PASSWORD")
                keyAlias = signingProp("keyAlias", "TABQP_KEY_ALIAS")
                keyPassword = signingProp("keyPassword", "TABQP_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val rel = signingConfigs.getByName("release")
            if (rel.storeFile != null) {
                signingConfig = rel
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")
}
