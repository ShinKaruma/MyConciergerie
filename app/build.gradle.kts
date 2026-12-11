import java.net.URI
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}
val localProperties = Properties().apply {
    val propertiesFile = rootProject.file("local.properties")
    if (propertiesFile.isFile) {
        propertiesFile.inputStream().use { load(it) }
    }
}

val debugApiUrl = localProperties.getProperty(
    "concierway.debug.api.url",
    "http://192.168.3.128:8080/api/"
)

val releaseSigning = listOf(
    "CONCIERWAY_KEYSTORE",
    "CONCIERWAY_STORE_PASSWORD",
    "CONCIERWAY_KEY_ALIAS",
    "CONCIERWAY_KEY_PASSWORD",
).associateWith { providers.environmentVariable(it).orNull }

val releaseApiUrl = providers.environmentVariable("CONCIERWAY_API_BASE_URL").orNull
val signedRelease = releaseSigning.values.any { it != null }

if (releaseApiUrl != null || signedRelease) {
    val endpoint = releaseApiUrl?.let { runCatching { URI(it) }.getOrNull() }
    require(endpoint?.scheme == "https" && endpoint.host != null && endpoint.rawPath.endsWith("/") &&
        endpoint.rawUserInfo == null && endpoint.rawQuery == null && endpoint.rawFragment == null) {
        "Set CONCIERWAY_API_BASE_URL to an HTTPS base URL ending in /."
    }
}

android {
    if (signedRelease) {
        val missing = releaseSigning.filterValues { it.isNullOrBlank() }.keys
        require(missing.isEmpty()) { "Missing signing settings: ${missing.joinToString()}" }
        val keystore = file(releaseSigning.getValue("CONCIERWAY_KEYSTORE")!!)
        require(keystore.isFile) { "CONCIERWAY_KEYSTORE must point to an existing keystore." }
        signingConfigs.create("distribution") {
            storeFile = keystore
            storePassword = releaseSigning.getValue("CONCIERWAY_STORE_PASSWORD")
            keyAlias = releaseSigning.getValue("CONCIERWAY_KEY_ALIAS")
            keyPassword = releaseSigning.getValue("CONCIERWAY_KEY_PASSWORD")
        }
    }

    namespace = "com.ShinKaruma.conciergerie"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.ShinKaruma.conciergerie"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        javaCompileOptions {
            annotationProcessorOptions {
                arguments += mapOf(
                    "room.schemaLocation" to "$projectDir/schemas"
                )
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField(
                "String",
                "API_BASE_URL",
                "\"$debugApiUrl\""
            )
            manifestPlaceholders["concierwayAllowCleartext"] = "true"
        }
        release {
            val endpoint = releaseApiUrl ?: "https://concierway.invalid/api/"
            buildConfigField("String", "API_BASE_URL", "\"$endpoint\"")
            manifestPlaceholders["concierwayAllowCleartext"] = "false"
            signingConfig = signingConfigs.findByName("distribution")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        buildConfig = true
        viewBinding = true
        compose = true
    }
}

dependencies {
    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("com.squareup.retrofit2:converter-gson:3.0.0")
    implementation("com.github.skydoves:colorpickerview:2.4.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("com.squareup.okhttp3:okhttp:4.11.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.11.0")
    implementation("com.google.android.material:material:1.11.0")
    implementation("com.facebook.shimmer:shimmer:0.5.0")
    implementation("com.kizitonwose.calendar:view:2.6.0")
    implementation(libs.ext.junit)
    implementation(libs.places)

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")

    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.annotation)
    implementation(libs.constraintlayout)
    implementation(libs.lifecycle.livedata.ktx)
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(libs.activity)
    implementation(libs.fragment)
    implementation(libs.navigation.fragment)
    implementation(libs.navigation.ui)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.ui)
    implementation(libs.ui.graphics)
    implementation(libs.ui.tooling.preview)
    implementation(libs.material3)
    implementation(libs.material3.adaptive.navigation.suite)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.ui.test.junit4)
    debugImplementation(libs.ui.tooling)
    debugImplementation(libs.ui.test.manifest)

    // Room and SQLCipher dependencies
    implementation(libs.room.runtime)
    annotationProcessor(libs.room.compiler)
    implementation(libs.sqlcipher)
}
