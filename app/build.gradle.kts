plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.streammodular.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.streammodular.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // GeckoView sólo publica librerías para 64 bits: se empaqueta el motor para
        // arm64-v8a (todos los teléfonos actuales) y el resto de las librerías lo acompaña.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        release {
            // Se vuelve a R8 (build liviano): el recorte estaba apagado sólo por el
            // runtime de Python de yt-dlp, que ya no forma parte de la app.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Se firma con la clave de debug para poder instalarlo directamente.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    packaging {
        // GeckoView trae libxul (~60 MB): comprimida en el APK y extraída al instalar,
        // así el archivo queda por debajo del límite de 100 MB de GitHub.
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "META-INF/*.kotlin_module",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "DebugProbesKt.bin",
                "kotlin/**"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        // MoonGetter y Ktor se publican con un Kotlin más nuevo; esto permite leerlos igual.
        freeCompilerArgs += listOf("-Xskip-metadata-version-check")
    }

    buildFeatures {
        compose = true
    }

    // Las planillas viven en /planes (a la vista, fáciles de editar) y se copian a los
    // assets en cada build: una actualización de la app trae la planilla al día.
    sourceSets.getByName("main").assets.srcDir(
        layout.buildDirectory.dir("planillasAssets")
    )
}

val planillasCopiadas = layout.buildDirectory.dir("planillasAssets")
val copiarPlanillas = tasks.register<Copy>("copiarPlanillas") {
    from(rootProject.file("planes")) {
        include("*.json")
        exclude("PLANTILLA-GENERAL.json")
        exclude("*.min.json")
    }
    into(planillasCopiadas.map { it.dir("planillas") })
}
tasks.named("preBuild") { dependsOn(copiarPlanillas) }
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }
    .configureEach { dependsOn(copiarPlanillas) }

configurations.configureEach {
    // Alguna dependencia de MoonGetter arrastra OkHttp 5, que exige compileSdk 37.
    // La app y Coil usan OkHttp 4.12, así que se fija esa versión.
    exclude(group = "com.squareup.okhttp3", module = "okhttp-android")
    resolutionStrategy.force("com.squareup.okhttp3:okhttp:4.12.0")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    // Compose UI
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.5")

    // Motor de navegador GeckoView (Firefox): ejecuta el reproductor real de cada hosting
    // dentro de la app. Es lo que hace que Mixdrop, Filemoon, Streamwish y compañía
    // reproduzcan aunque no entreguen el enlace a una petición normal.
    implementation("org.mozilla.geckoview:geckoview-arm64-v8a:126.+")

    // Media3 (ExoPlayer) para HLS (.m3u8), DASH (.mpd) y MP4
    implementation("androidx.media3:media3-exoplayer:1.5.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.5.0")
    implementation("androidx.media3:media3-ui:1.5.0")

    // Red, HTML Parser & Serialización
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // MoonGetter: extractores de servidores (KMP con variante JVM usable en Android)
    val moonGetter = "2.0.0-beta02"
    implementation("io.github.darkryh.moongetter:moongetter-core:$moonGetter")
    implementation("io.github.darkryh.moongetter:moongetter-client-ktor:$moonGetter")
    implementation("io.github.darkryh.moongetter:moongetter-server-bundle:$moonGetter")
    implementation("io.github.darkryh.moongetter:moongetter-client-cookie-managment:$moonGetter")
    implementation("io.github.darkryh.moongetter:moongetter-client-trustmanager:$moonGetter")
    implementation("io.ktor:ktor-client-cio:3.6.0")

    // Carga de imágenes (posters/thumbnails)
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Tests
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
