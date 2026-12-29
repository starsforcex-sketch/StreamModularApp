plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.milocal.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.milocal.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        // 2.3: la copia de seguridad guarda y restaura todo (productos, historial y ventas).
        versionName = "2.3"
    }

    // Firma FIJA: si no hay clave, el servidor firma con la de debug y cada versión
    // quedaría como una app distinta (Android rechaza la actualización).
    val firma = rootProject.file("firma/milocal.p12")

    signingConfigs {
        if (firma.exists()) {
            create("fija") {
                storeFile = firma
                storeType = "PKCS12"
                storePassword = "milocal2026"
                keyAlias = "milocal"
                keyPassword = "milocal2026"
            }
        }
    }

    buildTypes {
        release {
            // Sin R8: la app es chica y así no hay sorpresas con la reflexión de Compose.
            isMinifyEnabled = false
            signingConfig = if (firma.exists()) {
                signingConfigs.getByName("fija")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    // Sólo los iconos del paquete básico: el extendido suma ~9 MB al APK.
    implementation("androidx.compose.material:material-icons-core")

    // Fotos de los productos (archivos locales).
    implementation("io.coil-kt:coil-compose:2.7.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
