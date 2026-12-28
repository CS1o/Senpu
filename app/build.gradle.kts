plugins {
    id("com.android.application")
}

android {
    namespace = "io.github.cs1o.senpu"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.cs1o.senpu"
        minSdk = 31
        targetSdk = 36
        versionCode = 10
        versionName = "1.9"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Kein Schlüssel im Projekt. Ohne eigenen gilt der Testschlüssel des Rechners,
    // für eine Veröffentlichung: Build > Generate Signed App Bundle or APK.
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Die App selbst hat keine Fremdbibliotheken, also auch keine versteckte Werbung und kein Tracking.
// Das hier steckt nur im Testprogramm und landet nie in der fertigen APK.
dependencies {
    androidTestImplementation("androidx.test:runner:1.5.2")
    androidTestImplementation("junit:junit:4.13.2")
}

// Der Testlauf installiert die App und entfernt sie danach samt Layout. Das darf nie ein echtes Handy treffen.
val adbTool = androidComponents.sdkComponents.adb
tasks.configureEach {
    if (name.startsWith("connected") && name.endsWith("AndroidTest")) {
        val tool = adbTool
        doFirst {
            // Steht der Emulator als Ziel fest, stört ein anderes angeschlossenes Gerät nicht
            if (System.getenv("ANDROID_SERIAL").orEmpty().startsWith("emulator-")) return@doFirst
            val process = ProcessBuilder(tool.get().asFile.path, "devices").redirectErrorStream(true).start()
            val phones = process.inputStream.bufferedReader().readLines()
                .filter { it.contains('\t') }
                .map { it.substringBefore('\t') }
                .filterNot { it.startsWith("emulator-") }
            check(phones.isEmpty()) { "Bitte erst das Handy abstecken ($phones). Der Testlauf gehört nur in den Emulator." }
        }
    }
}
