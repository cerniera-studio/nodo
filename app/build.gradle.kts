plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.cerniera.nodo"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.cerniera.nodo"
        // Android 12: the hinge angle sensor
        minSdk = 31
        targetSdk = 36  // Android 16: Google Play needs 36 from 31 Aug 2026
        // Each GitHub build gets a higher number so it installs as an update
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }

    // One fixed key for every build, so new APKs install over the old one (new key 23 Nov 2026).
    // The key file is encrypted; its password lives only in the cerniera-studio org secret
    // CERNIERA_SIGNING_PASSWORD, which the build workflow passes in. Without it (a local build)
    // Android's own debug key is used, and that APK will not install over the phone's copy.
    //
    // Play builds (release, the .aab for Google Play) are signed only from the environment, with the
    // upload key held in the repo's GitHub secrets (Cielo's names). No release key file is ever kept
    // in the repo, and signing/nodo-2026.p12 stays: it's the key Officina's builds install with.
    val signingPassword = System.getenv("CERNIERA_SIGNING_PASSWORD")
    val releaseStoreFile = System.getenv("RELEASE_STORE_FILE")
    val releaseStorePassword = System.getenv("RELEASE_STORE_PASSWORD")
    val releaseKeyAlias = System.getenv("RELEASE_KEY_ALIAS")
    val releaseKeyPassword = System.getenv("RELEASE_KEY_PASSWORD")
    val canSignRelease = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword).none { it.isNullOrBlank() }
    signingConfigs {
        if (!signingPassword.isNullOrBlank()) getByName("debug") {
            storeFile = rootProject.file("signing/nodo-2026.p12")
            storeType = "pkcs12"
            storePassword = signingPassword
            keyAlias = "nodo"
            keyPassword = signingPassword
        }
        if (canSignRelease) create("release") {
            storeFile = file(releaseStoreFile!!)
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
        }
    }

    buildFeatures {
        // BuildConfig.DEBUG keeps the emulator's hooks out of the Play build
        buildConfig = true
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (canSignRelease) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // The Play build's lint (lintVitalRelease) stops it on any error; the Officina build isn't linted
    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}

dependencies {
    implementation(project(":kit"))
}

// The date reader's tests run on the JVM: gradle :app:testDebugUnitTest
dependencies {
    testImplementation("junit:junit:4.13.2")
}
